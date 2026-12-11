package com.mabini.parking.flow;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mabini.parking.audit.AuditEntry;
import com.mabini.parking.audit.AuditEntryRepository;
import com.mabini.parking.common.enums.CardStatus;
import com.mabini.parking.common.enums.DenyReason;
import com.mabini.parking.common.enums.PenaltyType;
import com.mabini.parking.common.enums.Role;
import com.mabini.parking.config.AppProperties;
import com.mabini.parking.log.DeniedAttempt;
import com.mabini.parking.log.DeniedAttemptRepository;
import com.mabini.parking.penalty.Penalty;
import com.mabini.parking.penalty.PenaltyRepository;
import com.mabini.parking.retention.RetentionService;
import com.mabini.parking.schedule.RegistrationCard;
import com.mabini.parking.schedule.RegistrationCardRepository;
import com.mabini.parking.user.User;
import com.mabini.parking.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Data retention: old records are deleted by their own period, the super admin can change the periods, and it is warned first. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:retention_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class RetentionTest {

    private static final String PASSWORD = "correct-horse-1";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired Clock clock;
    @Autowired AppProperties props;
    @Autowired RetentionService retention;
    @Autowired AuditEntryRepository auditEntries;
    @Autowired DeniedAttemptRepository denied;
    @Autowired PenaltyRepository penalties;
    @Autowired RegistrationCardRepository cards;

    private ResultActions send(MockHttpServletRequestBuilder b, String bearer, String json) throws Exception {
        if (bearer != null) b.header("Authorization", "Bearer " + bearer);
        if (json != null) b.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(b);
    }

    private User user(String username, Role role) {
        return users.findByUsername(username).orElseGet(() -> {
            User u = new User();
            u.setUsername(username);
            u.setFullName("Person " + username);
            u.setPasswordHash(encoder.encode(PASSWORD));
            u.setRole(role);
            u.setActive(true);
            u.setMustChangePassword(false);
            u.setCreatedAt(LocalDateTime.now(clock));
            return users.save(u);
        });
    }

    private String signIn(String username, Role role) throws Exception {
        user(username, role);
        String body = send(post("/api/auth/login"), null,
                "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, PASSWORD))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }

    @Test
    void eachRecordIsDeletedByItsOwnPeriod() throws Exception {
        LocalDateTime now = LocalDateTime.now(clock);
        User student = user("ret.student", Role.USER);
        AppProperties.LogRetention p = props.logs();   // the defaults: 365 / 365 / 90 / 365

        // Audit trail: old and recent entries, and an old record of a retention change, which must survive.
        auditEntries.save(new AuditEntry(now.minusDays(p.auditDays() + 5), null, "someone", "VEHICLE_APPROVED", "VEHICLE", "1", "old"));
        auditEntries.save(new AuditEntry(now.minusDays(10), null, "someone", "VEHICLE_APPROVED", "VEHICLE", "2", "recent"));
        auditEntries.save(new AuditEntry(now.minusDays(p.auditDays() + 5), null, "admin", "SETTING_CHANGED", "SETTING", null,
                "retention.logs-days: 365 to 90"));

        // Refused attempts.
        DeniedAttempt oldAttempt = new DeniedAttempt();
        oldAttempt.setIdentifierRead("OLD 0001");
        oldAttempt.setReason(DenyReason.UNREGISTERED);
        oldAttempt.setAttemptedAt(now.minusDays(p.retentionDays() + 5));
        denied.save(oldAttempt);
        DeniedAttempt newAttempt = new DeniedAttempt();
        newAttempt.setIdentifierRead("NEW 0001");
        newAttempt.setReason(DenyReason.UNREGISTERED);
        newAttempt.setAttemptedAt(now.minusDays(2));
        denied.save(newAttempt);

        // Penalties.
        Penalty oldPenalty = new Penalty();
        oldPenalty.setUser(student);
        oldPenalty.setType(PenaltyType.NO_SHOW);
        oldPenalty.setDescription("old");
        oldPenalty.setCreatedAt(now.minusDays(p.penaltyDays() + 5));
        penalties.save(oldPenalty);
        Penalty newPenalty = new Penalty();
        newPenalty.setUser(student);
        newPenalty.setType(PenaltyType.OVERSTAY);
        newPenalty.setDescription("new");
        newPenalty.setCreatedAt(now.minusDays(3));
        penalties.save(newPenalty);

        // A card rejected long ago (with its file), one rejected recently, and an old but still pending one.
        Path dir = Path.of(props.cards().dir()).toAbsolutePath().normalize();
        Files.createDirectories(dir);
        Path oldFile = dir.resolve("ret-old.pdf");
        Files.writeString(oldFile, "x");
        User s2 = user("ret.student2", Role.USER);
        User s3 = user("ret.student3", Role.USER);
        User s4 = user("ret.student4", Role.USER);
        cards.save(card(s2, "ret-old.pdf", CardStatus.REJECTED, now.minusDays(p.rejectedCardDays() + 5)));
        cards.save(card(s3, "ret-new.pdf", CardStatus.REJECTED, now.minusDays(5)));
        cards.save(card(s4, "ret-pending.pdf", CardStatus.PENDING, null));

        RetentionService.Counts counts = retention.purge(now);

        assertThat(counts.audit()).isEqualTo(1);
        assertThat(counts.refused()).isEqualTo(1);
        assertThat(counts.penalties()).isEqualTo(1);
        assertThat(counts.rejectedCards()).isEqualTo(1);
        assertThat(Files.exists(oldFile)).isFalse();
        assertThat(cards.findByUserId(s2.getId())).isEmpty();
        assertThat(cards.findByUserId(s3.getId())).isPresent();
        assertThat(cards.findByUserId(s4.getId())).isPresent();
        assertThat(auditEntries.findAll()).extracting(AuditEntry::getDetails)
                .contains("recent", "retention.logs-days: 365 to 90")
                .doesNotContain("old");
        assertThat(auditEntries.findAll()).extracting(AuditEntry::getAction).contains("RETENTION_CLEANUP");

        // Nothing left to delete the second time.
        assertThat(retention.purge(now).total()).isZero();
    }

    private static RegistrationCard card(User owner, String file, CardStatus status, LocalDateTime reviewedAt) {
        RegistrationCard c = new RegistrationCard();
        c.setUser(owner);
        c.setFileName(file);
        c.setStatus(status);
        c.setUploadedAt(LocalDateTime.now().minusDays(400));
        c.setReviewedAt(reviewedAt);
        return c;
    }

    @Test
    void thePeriodsCanBeChangedWithinTheLimitsAndAreWarnedAbout() throws Exception {
        String manager = signIn("ret.manager", Role.PARKING_MANAGER);
        String admin = signIn("ret.admin", Role.SUPER_ADMIN);

        // Only the super admin.
        send(put("/api/admin/settings"), manager, "{\"values\":{\"retention.logs-days\":\"90\"}}").andExpect(status().isForbidden());
        send(post("/api/admin/settings/retention-preview"), manager, "{\"values\":{\"retention.logs-days\":\"90\"}}").andExpect(status().isForbidden());

        // Limits: the audit trail cannot go under 90 days, and nothing under 30 or over 10 years.
        send(put("/api/admin/settings"), admin, "{\"values\":{\"retention.audit-days\":\"30\"}}").andExpect(status().isBadRequest());
        send(put("/api/admin/settings"), admin, "{\"values\":{\"retention.logs-days\":\"5\"}}").andExpect(status().isBadRequest());
        send(put("/api/admin/settings"), admin, "{\"values\":{\"retention.penalties-days\":\"99999\"}}").andExpect(status().isBadRequest());

        // The preview counts what a shorter period would delete, and changes nothing.
        LocalDateTime now = LocalDateTime.now(clock);
        auditEntries.save(new AuditEntry(now.minusDays(200), null, "someone", "VEHICLE_APPROVED", "VEHICLE", "9", "half a year old"));
        send(post("/api/admin/settings/retention-preview"), admin, "{\"values\":{\"retention.audit-days\":\"90\"}}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.audit").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
        send(post("/api/admin/settings/retention-preview"), admin, "{\"values\":{\"retention.audit-days\":\"20\"}}").andExpect(status().isBadRequest());

        // A valid change is saved, takes effect at once and is kept in the audit trail.
        send(put("/api/admin/settings"), admin, "{\"values\":{\"retention.audit-days\":\"90\"}}").andExpect(status().isOk());
        assertThat(auditEntries.findAll()).extracting(AuditEntry::getDetails)
                .anyMatch(d -> d != null && d.startsWith("retention.audit-days: 365 to 90"));
        send(get("/api/admin/settings"), admin, null)
                .andExpect(jsonPath("$[?(@.key=='retention.audit-days')].value").value("90"));
        retention.purge(now);
        assertThat(auditEntries.findAll()).extracting(AuditEntry::getDetails).doesNotContain("half a year old");
        assertThat(auditEntries.findAll()).extracting(AuditEntry::getDetails)
                .anyMatch(d -> d != null && d.startsWith("retention.audit-days: 365 to 90"));
    }

    @Test
    void failedAndStaffSignInsAreRecordedButPasswordsNever() throws Exception {
        signIn("ret.staff", Role.PARKING_MANAGER);
        send(post("/api/auth/login"), null, "{\"username\":\"ret.staff\",\"password\":\"wrong-pass-9\"}").andExpect(status().isUnauthorized());
        send(post("/api/auth/login"), null, "{\"username\":\"nobody.here\",\"password\":\"wrong-pass-9\"}").andExpect(status().isUnauthorized());
        // An ordinary user's successful sign-in is not recorded.
        signIn("ret.plain", Role.USER);

        assertThat(auditEntries.findAll()).anyMatch(a -> a.getAction().equals("LOGIN") && a.getActorUsername().equals("ret.staff"));
        assertThat(auditEntries.findAll()).anyMatch(a -> a.getAction().equals("LOGIN_FAILED") && a.getActorUsername().equals("ret.staff")
                && "Wrong password".equals(a.getDetails()));
        assertThat(auditEntries.findAll()).anyMatch(a -> a.getAction().equals("LOGIN_FAILED") && a.getActorUsername().equals("nobody.here"));
        assertThat(auditEntries.findAll()).noneMatch(a -> a.getAction().equals("LOGIN") && a.getActorUsername().equals("ret.plain"));
        assertThat(auditEntries.findAll()).noneMatch(a -> a.getDetails() != null && a.getDetails().contains("wrong-pass-9"));
    }
}
