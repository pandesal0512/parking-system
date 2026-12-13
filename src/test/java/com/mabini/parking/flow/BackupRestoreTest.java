package com.mabini.parking.flow;

import com.mabini.parking.backup.BackupService;
import com.mabini.parking.common.enums.Role;
import com.mabini.parking.common.exception.ApiException;
import com.mabini.parking.user.User;
import com.mabini.parking.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A backup brings back exactly what was saved, a damaged file changes nothing, and a safety copy is kept. */
@SpringBootTest(properties = {
        "app.backup.dir=target/test-backups",
        "app.backup.nightly=false",
        "app.snapshots.dir=target/test-uploads/gate-photos",
        "app.cards.dir=target/test-uploads/registration-cards",
        "app.avatars.dir=target/test-uploads/avatars",
        "spring.datasource.url=jdbc:h2:mem:backup_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@ActiveProfiles("h2")
class BackupRestoreTest {

    @Autowired BackupService backups;
    @Autowired UserRepository users;

    private void addUser(String username) {
        User u = new User();
        u.setUsername(username);
        u.setFullName("Backup " + username);
        u.setPasswordHash("x");
        u.setRole(Role.PARKING_MANAGER);
        u.setActive(true);
        u.setMustChangePassword(false);
        u.setCreatedAt(LocalDateTime.now());
        users.save(u);
    }

    @Test
    void restoreBringsBackTheSavedStateAndKeepsASafetyCopy() throws Exception {
        addUser("kept_user");
        Path file = backups.createBackup();
        addUser("added_later");
        assertThat(users.findByUsername("added_later")).isPresent();

        backups.restore(file);

        assertThat(users.findByUsername("kept_user")).isPresent();
        assertThat(users.findByUsername("added_later")).isEmpty();
        assertThat(backups.list()).anyMatch(s -> s.name().startsWith("before-restore-"));
    }

    @Test
    void aFileThatIsNotABackupChangesNothing() throws Exception {
        addUser("still_here");
        Path bad = Files.createTempFile("not-a-backup", ".zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(bad))) {
            zip.putNextEntry(new ZipEntry("hello.txt"));
            zip.write("hi".getBytes());
            zip.closeEntry();
        }
        assertThatThrownBy(() -> backups.restore(bad)).isInstanceOf(ApiException.class);
        assertThat(users.findByUsername("still_here")).isPresent();
    }
}
