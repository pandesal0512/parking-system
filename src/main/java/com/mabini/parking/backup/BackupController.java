package com.mabini.parking.backup;

import com.mabini.parking.audit.AuditService;
import com.mabini.parking.common.Roles;
import com.mabini.parking.common.exception.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;

/** Admin settings > Backup and restore. Super admin only: a backup holds everyone's personal data. */
@RestController
@RequestMapping("/api/admin/backup")
@PreAuthorize(Roles.SUPER_ADMIN_ONLY)
public class BackupController {

    private final BackupService backups;
    private final AuditService audit;

    public BackupController(BackupService backups, AuditService audit) {
        this.backups = backups;
        this.audit = audit;
    }

    /** The backups kept on the server (nightly ones and the safety copies made before a restore). */
    @GetMapping
    public List<BackupService.Saved> list() {
        return backups.list();
    }

    /** Makes a backup now and sends it. */
    @GetMapping("/download")
    public ResponseEntity<Resource> download() throws IOException {
        Path file = backups.createBackup();
        audit.record("BACKUP_CREATED", "BACKUP", null, file.getFileName().toString());
        return zip(file);
    }

    /** A backup that is already saved on the server. */
    @GetMapping("/files/{name}")
    public ResponseEntity<Resource> saved(@PathVariable String name) {
        Path file = backups.find(name);
        if (file == null) {
            throw ApiException.notFound("BACKUP_NOT_FOUND", "That backup no longer exists.");
        }
        return zip(file);
    }

    /** Reads a backup file (the request body) and says what it holds, without restoring it. */
    @PostMapping("/inspect")
    public BackupService.Inspection inspect(HttpServletRequest request) throws IOException {
        Path upload = Files.createTempFile("parking-inspect-", ".zip");
        try {
            try (InputStream in = request.getInputStream()) {
                Files.copy(in, upload, StandardCopyOption.REPLACE_EXISTING);
            }
            return backups.inspect(upload);
        } finally {
            Files.deleteIfExists(upload);
        }
    }

    /**
     * Replaces everything with the backup sent as the request body (a zip). The caller must pass confirm=RESTORE.
     * The body is read as a stream, so a large backup does not need the upload size limit to be raised.
     */
    @PostMapping("/restore")
    public Map<String, Object> restore(@RequestParam(required = false) String confirm, HttpServletRequest request) throws IOException {
        if (!"RESTORE".equals(confirm)) {
            throw ApiException.badRequest("CONFIRM_REQUIRED", "Type RESTORE to confirm.");
        }
        Path upload = Files.createTempFile("parking-restore-", ".zip");
        try {
            try (InputStream in = request.getInputStream()) {
                Files.copy(in, upload, StandardCopyOption.REPLACE_EXISTING);
            }
            if (Files.size(upload) == 0) {
                throw ApiException.badRequest("NO_FILE", "Choose a backup file first.");
            }
            Map<String, Integer> restored = backups.restore(upload);
            // Written after the restore, so it stays in the audit log of the restored data.
            audit.record("BACKUP_RESTORED", "BACKUP", null, restored.size() + " tables");
            return Map.of("restored", restored);
        } finally {
            Files.deleteIfExists(upload);
        }
    }

    private static ResponseEntity<Resource> zip(Path file) {
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=\"" + file.getFileName() + "\"")
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(new FileSystemResource(file));
    }
}
