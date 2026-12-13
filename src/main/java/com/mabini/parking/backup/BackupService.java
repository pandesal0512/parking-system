package com.mabini.parking.backup;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mabini.parking.common.exception.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Backup and restore of the whole system: every database table plus the uploaded photos and cards, in one zip.
 *
 * A backup is a snapshot taken in one read-only transaction. A restore replaces everything (never merges), runs as one
 * all-or-nothing transaction, and first saves a safety backup of what is there now.
 */
@Service
public class BackupService {

    private static final Logger log = LoggerFactory.getLogger(BackupService.class);
    static final int FORMAT = 1;
    private static final String HISTORY = "flyway_schema_history";
    private static final Pattern SAFE_NAME = Pattern.compile("^[A-Za-z0-9_]+$");
    public static final Pattern FILE_NAME = Pattern.compile("^(parking-backup|before-restore)-[0-9]{8}-[0-9]{6}(-[0-9]+)?\\.zip$");
    private static final String AUTO = "parking-backup-";
    private static final String SAFETY = "before-restore-";
    private static final int KEEP_AUTO = 7;
    private static final int BATCH = 500;

    public record Saved(String name, long bytes, LocalDateTime created) {
    }

    /** What a backup file holds next to what the system holds now, so the admin sees what a restore replaces. */
    public record Inspection(boolean ok, String problem, String created, Map<String, Integer> backup, Map<String, Integer> current) {
    }

    private final DataSource dataSource;
    private final TransactionTemplate readTx;
    private final TransactionTemplate writeTx;
    private final Clock clock;
    private final ObjectMapper mapper;
    private final Path backupDir;
    private final Map<String, Path> photoDirs = new LinkedHashMap<>();
    private final boolean nightly;

    public BackupService(DataSource dataSource, PlatformTransactionManager transactions, Clock clock, ObjectMapper mapper,
                         @Value("${app.backup.dir:backups}") String backupDir,
                         @Value("${app.backup.nightly:true}") boolean nightly,
                         @Value("${app.snapshots.dir:uploads/gate-photos}") String snapshots,
                         @Value("${app.cards.dir:uploads/registration-cards}") String cards,
                         @Value("${app.avatars.dir:uploads/avatars}") String avatars) {
        this.dataSource = dataSource;
        this.readTx = new TransactionTemplate(transactions);
        this.readTx.setReadOnly(true);
        this.readTx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.writeTx = new TransactionTemplate(transactions);
        this.clock = clock;
        this.mapper = mapper;
        this.backupDir = Path.of(backupDir).toAbsolutePath().normalize();
        this.nightly = nightly;
        photoDirs.put("gate-photos", Path.of(snapshots).toAbsolutePath().normalize());
        photoDirs.put("registration-cards", Path.of(cards).toAbsolutePath().normalize());
        photoDirs.put("avatars", Path.of(avatars).toAbsolutePath().normalize());
    }

    // ------------------------------------------------------------------ backup

    /** Every night at 3:30 a copy is saved on the server (the last 7 are kept). */
    @Scheduled(cron = "${app.backup.cron:0 30 3 * * *}")
    public void nightlyBackup() {
        if (!nightly) {
            return;
        }
        try {
            createBackup();
        } catch (RuntimeException | IOException e) {
            log.warn("Nightly backup failed: {}", e.getMessage());
        }
    }

    public Path createBackup() throws IOException {
        return write(AUTO);
    }

    private Path write(String prefix) throws IOException {
        Files.createDirectories(backupDir);
        String stamp = LocalDateTime.now(clock).format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path target = backupDir.resolve(prefix + stamp + ".zip");
        for (int n = 2; Files.exists(target); n++) {
            target = backupDir.resolve(prefix + stamp + "-" + n + ".zip");
        }
        Path partial = backupDir.resolve("." + target.getFileName() + ".part");
        try {
            writeZip(partial);
            Files.move(partial, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(partial);   // a failed run leaves no half-made backup behind
            throw e;
        }
        if (AUTO.equals(prefix)) {
            prune();
        }
        return target;
    }

    private void writeZip(Path target) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(target))) {
            Map<String, Integer> counts = new TreeMap<>();
            String[] version = new String[1];
            readTx.executeWithoutResult(status -> {
                Connection con = DataSourceUtils.getConnection(dataSource);
                try {
                    version[0] = schemaVersion(con);
                    for (String table : orderedTables(con)) {
                        counts.put(table, dumpTable(con, table, zip));
                    }
                } catch (SQLException e) {
                    throw new IllegalStateException("Could not read the database: " + e.getMessage(), e);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                } finally {
                    DataSourceUtils.releaseConnection(con, dataSource);
                }
            });
            int files = 0;
            for (Map.Entry<String, Path> dir : photoDirs.entrySet()) {
                if (!Files.isDirectory(dir.getValue())) {
                    continue;
                }
                try (Stream<Path> walk = Files.walk(dir.getValue())) {
                    for (Path file : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                        String rel = dir.getValue().relativize(file).toString().replace('\\', '/');
                        zip.putNextEntry(new ZipEntry("photos/" + dir.getKey() + "/" + rel));
                        Files.copy(file, zip);
                        zip.closeEntry();
                        files++;
                    }
                }
            }
            ObjectNode manifest = mapper.createObjectNode();
            manifest.put("format", FORMAT);
            manifest.put("created", LocalDateTime.now(clock).toString());
            manifest.put("schemaVersion", version[0]);
            manifest.put("files", files);
            ObjectNode tables = manifest.putObject("tables");
            counts.forEach(tables::put);
            zip.putNextEntry(new ZipEntry("manifest.json"));
            zip.write(mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(manifest));
            zip.closeEntry();
        }
    }

    private int dumpTable(Connection con, String table, ZipOutputStream zip) throws SQLException, IOException {
        zip.putNextEntry(new ZipEntry("data/" + table + ".jsonl"));
        int rows = 0;
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("select * from " + quote(con, table))) {
            ResultSetMetaData md = rs.getMetaData();
            int n = md.getColumnCount();
            int[] types = new int[n];
            List<String> names = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                types[i] = md.getColumnType(i + 1);
                names.add(md.getColumnLabel(i + 1));
            }
            writeLine(zip, names);
            while (rs.next()) {
                List<Object> row = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    row.add(read(rs, i + 1, types[i]));
                }
                writeLine(zip, row);
                rows++;
            }
        }
        zip.closeEntry();
        return rows;
    }

    private void writeLine(ZipOutputStream zip, List<?> values) throws IOException {
        zip.write(mapper.writeValueAsBytes(values));
        zip.write('\n');
    }

    private static Object read(ResultSet rs, int i, int type) throws SQLException {
        switch (type) {
            case Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE -> {
                Timestamp v = rs.getTimestamp(i);
                return v == null ? null : v.toLocalDateTime().toString();
            }
            case Types.DATE -> {
                java.sql.Date v = rs.getDate(i);
                return v == null ? null : v.toLocalDate().toString();
            }
            case Types.TIME -> {
                java.sql.Time v = rs.getTime(i);
                return v == null ? null : v.toLocalTime().toString();
            }
            case Types.BOOLEAN, Types.BIT -> {
                Object v = rs.getObject(i);
                return v == null ? null : v instanceof Boolean ? v : (Object) (((Number) v).intValue() != 0);
            }
            case Types.BIGINT, Types.INTEGER, Types.SMALLINT, Types.TINYINT -> {
                long v = rs.getLong(i);
                return rs.wasNull() ? null : (Object) v;
            }
            case Types.FLOAT, Types.REAL, Types.DOUBLE -> {
                double v = rs.getDouble(i);
                return rs.wasNull() ? null : (Object) v;
            }
            case Types.DECIMAL, Types.NUMERIC -> {
                BigDecimal v = rs.getBigDecimal(i);
                return v == null ? null : v.toPlainString();
            }
            case Types.BINARY, Types.VARBINARY, Types.LONGVARBINARY, Types.BLOB -> {
                byte[] v = rs.getBytes(i);
                return v == null ? null : Base64.getEncoder().encodeToString(v);
            }
            default -> {
                return rs.getString(i);
            }
        }
    }

    private void prune() {
        List<Saved> all = list().stream().filter(s -> s.name().startsWith(AUTO)).toList();
        for (int i = KEEP_AUTO; i < all.size(); i++) {
            try {
                Files.deleteIfExists(backupDir.resolve(all.get(i).name()));
            } catch (IOException e) {
                log.warn("Could not delete old backup {}: {}", all.get(i).name(), e.getMessage());
            }
        }
    }

    /** The backups kept on the server, newest first. */
    public List<Saved> list() {
        if (!Files.isDirectory(backupDir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(backupDir)) {
            return files.filter(p -> FILE_NAME.matcher(p.getFileName().toString()).matches())
                    .map(p -> {
                        try {
                            return new Saved(p.getFileName().toString(), Files.size(p),
                                    LocalDateTime.ofInstant(Files.getLastModifiedTime(p).toInstant(), clock.getZone()));
                        } catch (IOException e) {
                            return null;
                        }
                    })
                    .filter(s -> s != null)
                    .sorted(Comparator.comparing(Saved::created).reversed())
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    /** A saved backup by name, or null when the name is not one of ours. */
    public Path find(String name) {
        if (name == null || !FILE_NAME.matcher(name).matches()) {
            return null;
        }
        Path path = backupDir.resolve(name).normalize();
        return path.startsWith(backupDir) && Files.isRegularFile(path) ? path : null;
    }

    // ----------------------------------------------------------------- restore

    /** Looks inside a backup file without changing anything. */
    public Inspection inspect(Path file) {
        Map<String, Integer> current = currentCounts();
        try (ZipFile zip = new ZipFile(file.toFile())) {
            check(zip);
            JsonNode manifest;
            try (InputStream in = zip.getInputStream(zip.getEntry("manifest.json"))) {
                manifest = mapper.readTree(in);
            }
            Map<String, Integer> backup = new TreeMap<>();
            manifest.path("tables").fields().forEachRemaining(e -> backup.put(e.getKey(), e.getValue().asInt()));
            return new Inspection(true, null, manifest.path("created").asText(""), backup, current);
        } catch (ApiException e) {
            return new Inspection(false, e.getMessage(), null, Map.of(), current);
        } catch (IOException | RuntimeException e) {
            return new Inspection(false, "This is not a backup file made by this system.", null, Map.of(), current);
        }
    }

    private Map<String, Integer> currentCounts() {
        Map<String, Integer> counts = new TreeMap<>();
        readTx.executeWithoutResult(status -> {
            Connection con = DataSourceUtils.getConnection(dataSource);
            try {
                for (String table : orderedTables(con)) {
                    try (Statement st = con.createStatement();
                         ResultSet rs = st.executeQuery("select count(*) from " + quote(con, table))) {
                        rs.next();
                        counts.put(table, rs.getInt(1));
                    }
                }
            } catch (SQLException e) {
                throw new IllegalStateException(e.getMessage(), e);
            } finally {
                DataSourceUtils.releaseConnection(con, dataSource);
            }
        });
        return counts;
    }

    /**
     * Replaces the whole database and all photos with the content of a backup file. Nothing is changed unless the
     * file is checked first and a safety backup of the current data is saved. The database part is all-or-nothing.
     */
    public Map<String, Integer> restore(Path file) {
        Map<String, Integer> restored = new TreeMap<>();
        try (ZipFile zip = new ZipFile(file.toFile())) {
            Set<String> expected = check(zip);
            write(SAFETY);
            Map<String, Path> staging = stagePhotos(zip);
            try {
                writeTx.executeWithoutResult(status -> {
                    Connection con = DataSourceUtils.getConnection(dataSource);
                    try {
                        List<String> order = orderedTables(con);
                        if (!new HashSet<>(order).equals(expected)) {
                            throw ApiException.badRequest("BACKUP_TABLES", "This backup does not match this version of the system.");
                        }
                        for (int i = order.size() - 1; i >= 0; i--) {
                            try (Statement st = con.createStatement()) {
                                st.executeUpdate("delete from " + quote(con, order.get(i)));
                            }
                        }
                        for (String table : order) {
                            restored.put(table, load(con, zip, table));
                        }
                    } catch (SQLException e) {
                        throw new IllegalStateException(e.getMessage(), e);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    } finally {
                        DataSourceUtils.releaseConnection(con, dataSource);
                    }
                });
            } catch (RuntimeException e) {
                staging.values().forEach(BackupService::deleteTree);
                throw e;
            }
            swapPhotos(staging);
            return restored;
        } catch (ApiException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            log.warn("Restore failed: {}", e.getMessage(), e);
            throw ApiException.conflict("RESTORE_FAILED",
                    "The restore failed, so the database was not changed. (" + e.getMessage() + ")");
        }
    }

    /** Checks the file before anything is touched. Returns the table names the backup holds. */
    private Set<String> check(ZipFile zip) throws IOException {
        for (var entries = zip.entries(); entries.hasMoreElements(); ) {
            String name = entries.nextElement().getName();
            boolean safe = !name.startsWith("/") && !name.contains("\\") && !List.of(name.split("/")).contains("..")
                    && (name.equals("manifest.json") || name.startsWith("data/") || name.startsWith("photos/"));
            if (!safe) {
                throw ApiException.badRequest("BACKUP_INVALID", "This is not a backup file made by this system.");
            }
        }
        ZipEntry entry = zip.getEntry("manifest.json");
        if (entry == null) {
            throw ApiException.badRequest("BACKUP_INVALID", "This is not a backup file made by this system.");
        }
        JsonNode manifest;
        try (InputStream in = zip.getInputStream(entry)) {
            manifest = mapper.readTree(in);
        }
        if (manifest.path("format").asInt(-1) != FORMAT) {
            throw ApiException.badRequest("BACKUP_FORMAT", "This backup file has a format this version cannot read.");
        }
        String current = readTx.execute(status -> {
            Connection con = DataSourceUtils.getConnection(dataSource);
            try {
                return schemaVersion(con);
            } catch (SQLException e) {
                throw new IllegalStateException(e.getMessage(), e);
            } finally {
                DataSourceUtils.releaseConnection(con, dataSource);
            }
        });
        String made = manifest.path("schemaVersion").asText("");
        if (!made.equals(current)) {
            throw ApiException.badRequest("BACKUP_VERSION", "This backup was made by a different version of the system (database version "
                    + made + ", this system is on " + current + "). Update or downgrade the system first.");
        }
        Set<String> tables = new LinkedHashSet<>();
        manifest.path("tables").fieldNames().forEachRemaining(t -> {
            if (SAFE_NAME.matcher(t).matches() && zip.getEntry("data/" + t + ".jsonl") != null) {
                tables.add(t);
            }
        });
        if (tables.size() != manifest.path("tables").size()) {
            throw ApiException.badRequest("BACKUP_INVALID", "This backup file is incomplete or damaged.");
        }
        return tables;
    }

    private int load(Connection con, ZipFile zip, String table) throws SQLException, IOException {
        Map<String, Integer> targetTypes = new HashMap<>();
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("select * from " + quote(con, table) + " where 1 = 0")) {
            ResultSetMetaData md = rs.getMetaData();
            for (int i = 1; i <= md.getColumnCount(); i++) {
                targetTypes.put(md.getColumnLabel(i).toLowerCase(), md.getColumnType(i));
            }
        }
        int rows = 0;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                zip.getInputStream(zip.getEntry("data/" + table + ".jsonl")), StandardCharsets.UTF_8))) {
            String header = in.readLine();
            if (header == null) {
                throw ApiException.badRequest("BACKUP_INVALID", "The table " + table + " is empty in the backup file.");
            }
            ArrayNode columns = (ArrayNode) mapper.readTree(header);
            int n = columns.size();
            int[] types = new int[n];
            StringBuilder names = new StringBuilder();
            StringBuilder marks = new StringBuilder();
            for (int i = 0; i < n; i++) {
                String column = columns.get(i).asText();
                Integer type = targetTypes.get(column.toLowerCase());
                if (type == null || !SAFE_NAME.matcher(column).matches()) {
                    throw ApiException.badRequest("BACKUP_COLUMNS", "The backup does not match this version of the system (table " + table + ").");
                }
                types[i] = type;
                names.append(i == 0 ? "" : ", ").append(quote(con, column));
                marks.append(i == 0 ? "?" : ", ?");
            }
            if (n != targetTypes.size()) {
                throw ApiException.badRequest("BACKUP_COLUMNS", "The backup does not match this version of the system (table " + table + ").");
            }
            String sql = "insert into " + quote(con, table) + " (" + names + ") values (" + marks + ")";
            try (PreparedStatement ps = con.prepareStatement(sql)) {
                int pending = 0;
                String line;
                while ((line = in.readLine()) != null) {
                    if (line.isBlank()) {
                        continue;
                    }
                    JsonNode row = mapper.readTree(line);
                    for (int i = 0; i < n; i++) {
                        bind(ps, i + 1, types[i], row.get(i));
                    }
                    ps.addBatch();
                    rows++;
                    if (++pending == BATCH) {
                        ps.executeBatch();
                        pending = 0;
                    }
                }
                if (pending > 0) {
                    ps.executeBatch();
                }
            }
        }
        return rows;
    }

    private static void bind(PreparedStatement ps, int i, int type, JsonNode v) throws SQLException {
        if (v == null || v.isNull()) {
            ps.setNull(i, type);
            return;
        }
        switch (type) {
            case Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE -> ps.setTimestamp(i, Timestamp.valueOf(LocalDateTime.parse(v.asText())));
            case Types.DATE -> ps.setDate(i, java.sql.Date.valueOf(LocalDate.parse(v.asText())));
            case Types.TIME -> ps.setTime(i, java.sql.Time.valueOf(LocalTime.parse(v.asText())));
            case Types.BOOLEAN, Types.BIT -> ps.setBoolean(i, v.isBoolean() ? v.asBoolean() : v.asInt() != 0);
            case Types.BIGINT, Types.INTEGER, Types.SMALLINT, Types.TINYINT -> ps.setLong(i, v.asLong());
            case Types.FLOAT, Types.REAL, Types.DOUBLE -> ps.setDouble(i, v.asDouble());
            case Types.DECIMAL, Types.NUMERIC -> ps.setBigDecimal(i, new BigDecimal(v.asText()));
            case Types.BINARY, Types.VARBINARY, Types.LONGVARBINARY, Types.BLOB -> ps.setBytes(i, Base64.getDecoder().decode(v.asText()));
            default -> ps.setString(i, v.asText());
        }
    }

    /** Photos go to a new folder first, so a problem here is found before the database is touched. */
    private Map<String, Path> stagePhotos(ZipFile zip) throws IOException {
        Map<String, Path> staging = new LinkedHashMap<>();
        try {
            for (Map.Entry<String, Path> dir : photoDirs.entrySet()) {
                Path stage = dir.getValue().resolveSibling(dir.getValue().getFileName() + ".restoring");
                deleteTree(stage);
                Files.createDirectories(stage);
                staging.put(dir.getKey(), stage);
            }
            for (var entries = zip.entries(); entries.hasMoreElements(); ) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || !name.startsWith("photos/")) {
                    continue;
                }
                String[] parts = name.split("/", 3);
                Path stage = parts.length == 3 ? staging.get(parts[1]) : null;
                if (stage == null) {
                    continue;
                }
                Path target = stage.resolve(parts[2]).normalize();
                if (!target.startsWith(stage)) {
                    throw ApiException.badRequest("BACKUP_INVALID", "This is not a backup file made by this system.");
                }
                Files.createDirectories(target.getParent());
                try (InputStream in = zip.getInputStream(entry)) {
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (IOException | RuntimeException e) {
            staging.values().forEach(BackupService::deleteTree);
            throw e;
        }
        return staging;
    }

    private void swapPhotos(Map<String, Path> staging) {
        String stamp = LocalDateTime.now(clock).format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        for (Map.Entry<String, Path> dir : photoDirs.entrySet()) {
            Path live = dir.getValue();
            Path old = live.resolveSibling(live.getFileName() + ".old-" + stamp);
            try {
                if (Files.exists(live)) {
                    Files.move(live, old);
                }
                Files.move(staging.get(dir.getKey()), live);
                deleteTree(old);   // the safety backup still holds the old photos
            } catch (IOException e) {
                log.warn("Photos of {} were not swapped: {}", dir.getKey(), e.getMessage());
            }
        }
    }

    // ----------------------------------------------------------------- helpers

    /** The tables, parents before the tables that point at them (so rows can be inserted in this order). */
    private List<String> orderedTables(Connection con) throws SQLException {
        DatabaseMetaData md = con.getMetaData();
        List<String> tables = new ArrayList<>();
        try (ResultSet rs = md.getTables(con.getCatalog(), con.getSchema(), "%", new String[]{"TABLE"})) {
            while (rs.next()) {
                String name = rs.getString("TABLE_NAME");
                if (!HISTORY.equalsIgnoreCase(name) && SAFE_NAME.matcher(name).matches()) {
                    tables.add(name);
                }
            }
        }
        tables.sort(String::compareTo);
        Map<String, Set<String>> parents = new HashMap<>();
        for (String table : tables) {
            Set<String> set = new HashSet<>();
            try (ResultSet rs = md.getImportedKeys(con.getCatalog(), con.getSchema(), table)) {
                while (rs.next()) {
                    String parent = rs.getString("PKTABLE_NAME");
                    if (parent != null && !parent.equalsIgnoreCase(table) && tables.contains(parent)) {
                        set.add(parent);
                    }
                }
            }
            parents.put(table, set);
        }
        List<String> ordered = new ArrayList<>();
        Set<String> done = new HashSet<>();
        while (ordered.size() < tables.size()) {
            boolean moved = false;
            for (String table : tables) {
                if (!done.contains(table) && done.containsAll(parents.get(table))) {
                    ordered.add(table);
                    done.add(table);
                    moved = true;
                }
            }
            if (!moved) {   // a loop of references: keep the rest in name order
                tables.stream().filter(t -> !done.contains(t)).forEach(t -> {
                    ordered.add(t);
                    done.add(t);
                });
            }
        }
        return ordered;
    }

    /** The highest migration that was applied, for example "21". */
    private String schemaVersion(Connection con) throws SQLException {
        int best = 0;
        try (Statement st = con.createStatement();
             ResultSet rs = st.executeQuery("select version, success from " + HISTORY)) {
            while (rs.next()) {
                String v = rs.getString(1);
                if (v != null && rs.getBoolean(2) && v.matches("[0-9]+")) {
                    best = Math.max(best, Integer.parseInt(v));
                }
            }
        }
        return String.valueOf(best);
    }

    private static String quote(Connection con, String name) throws SQLException {
        String q = con.getMetaData().getIdentifierQuoteString();
        q = q == null || q.isBlank() ? "" : q.trim();
        return q + name + q;
    }

    static void deleteTree(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException e) {
                    // a leftover file is harmless
                }
            });
        } catch (IOException e) {
            // ignore
        }
    }
}
