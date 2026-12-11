package com.mabini.parking.gate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Keeps the photos the gate camera sends with each entry, exit and refused attempt, as small JPEG files.
 * A photo that is missing, too big or not a JPEG is ignored: it must never stop the gate from working.
 */
@Service
public class SnapshotService {

    private static final Logger log = LoggerFactory.getLogger(SnapshotService.class);
    private static final int MAX_BYTES = 400 * 1024;
    private static final Pattern NAME = Pattern.compile("^[0-9a-f]{32}\\.jpg$");

    private final Path dir;

    public SnapshotService(@Value("${app.snapshots.dir:uploads/gate-photos}") String directory) {
        this.dir = Path.of(directory).toAbsolutePath().normalize();
    }

    /** Saves a base64 JPEG and returns its file name, or null when there is no usable photo. */
    public String save(String base64) {
        if (base64 == null || base64.isBlank()) {
            return null;
        }
        try {
            String text = base64.contains(",") ? base64.substring(base64.indexOf(',') + 1) : base64;
            byte[] bytes = Base64.getMimeDecoder().decode(text.trim());
            boolean jpeg = bytes.length > 4 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
            if (!jpeg || bytes.length > MAX_BYTES) {
                log.warn("Gate photo ignored (not a JPEG, or bigger than {} KB).", MAX_BYTES / 1024);
                return null;
            }
            Files.createDirectories(dir);
            String name = UUID.randomUUID().toString().replace("-", "") + ".jpg";
            Files.write(dir.resolve(name), bytes);
            return name;
        } catch (IllegalArgumentException | IOException e) {
            log.warn("Gate photo ignored: {}", e.getMessage());
            return null;
        }
    }

    /** The photo bytes, or empty when the name is not one of ours or the file is gone. */
    public Optional<byte[]> read(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            return Optional.empty();
        }
        try {
            Path path = dir.resolve(name).normalize();
            return path.startsWith(dir) && Files.isRegularFile(path) ? Optional.of(Files.readAllBytes(path)) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    public void delete(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            return;
        }
        try {
            Files.deleteIfExists(dir.resolve(name).normalize());
        } catch (IOException | RuntimeException e) {
            // A leftover file is harmless.
        }
    }
}
