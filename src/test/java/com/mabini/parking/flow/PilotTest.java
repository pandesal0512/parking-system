package com.mabini.parking.flow;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mabini.parking.common.enums.Role;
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

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The pilot test: while on, the gate lets everything through and records it; only the super admin runs it. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:pilot_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
        "app.device.api-key=test-device-key-0123456789"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class PilotTest {

    private static final String PASSWORD = "correct-horse-1";
    private static final String DEVICE_KEY = "test-device-key-0123456789";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired Clock clock;

    private ResultActions call(MockHttpServletRequestBuilder builder, String token, String json) throws Exception {
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (json != null) builder.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(builder);
    }

    private String login(String username) throws Exception {
        String response = call(post("/api/auth/login"), null,
                "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, PASSWORD))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("token").asText();
    }

    private String staff(String username, Role role) throws Exception {
        User u = new User();
        u.setUsername(username);
        u.setFullName("Staff " + username);
        u.setPasswordHash(encoder.encode(PASSWORD));
        u.setRole(role);
        u.setActive(true);
        u.setMustChangePassword(false);
        u.setCreatedAt(LocalDateTime.now(clock));
        users.save(u);
        return login(username);
    }

    /** A plate read at the gate, as the gate program sends it. */
    private ResultActions gate(String plate) throws Exception {
        return call(post("/api/device/gate").header("X-Device-Key", DEVICE_KEY), null,
                "{\"deviceId\":\"gate-entry\",\"direction\":\"IN\",\"identifier\":\"" + plate + "\"}");
    }

    @Test
    void pilotLetsEverythingThroughAndRecordsIt() throws Exception {
        String admin = staff("pil.admin", Role.SUPER_ADMIN);

        call(post("/api/pilot/start"), admin, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.on").value(true));

        gate("PIL0001").andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true))
                .andExpect(jsonPath("$.reason").value("PILOT"));

        call(get("/api/pilot/summary"), admin, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scans").value(1))
                .andExpect(jsonPath("$.notRegistered").value(1));

        call(post("/api/pilot/stop"), admin, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.on").value(false));

        // Back to normal: an unregistered plate is refused again.
        gate("PIL0002").andExpect(jsonPath("$.allowed").value(false))
                .andExpect(jsonPath("$.reason").value("UNREGISTERED"));
    }

    @Test
    void onlyTheSuperAdminRunsThePilot() throws Exception {
        String manager = staff("pil.manager", Role.PARKING_MANAGER);
        call(post("/api/pilot/start"), manager, null).andExpect(status().isForbidden());
    }

    @Test
    void managersMayReadTheFieldTestButNotChangeIt() throws Exception {
        String manager = staff("pil.manager2", Role.PARKING_MANAGER);
        call(get("/api/pilot/status"), manager, null).andExpect(status().isOk());
        call(get("/api/pilot/summary"), manager, null).andExpect(status().isOk());
        call(get("/api/pilot/scans"), manager, null).andExpect(status().isOk());
        call(get("/api/pilot/export.csv"), manager, null).andExpect(status().isOk());
        call(post("/api/pilot/stop"), manager, null).andExpect(status().isForbidden());
        call(put("/api/pilot/scans/1"), manager, "{\"identifier\":\"ABC1234\"}").andExpect(status().isForbidden());
        call(delete("/api/pilot/scans"), manager, null).andExpect(status().isForbidden());
        // Not logged in: nothing.
        call(get("/api/pilot/status"), null, null).andExpect(status().isUnauthorized());
    }

    @Test
    void theGateComputerCanAskIfTheFieldTestIsOn() throws Exception {
        String admin = staff("pil.admin3", Role.SUPER_ADMIN);
        call(get("/api/device/field-test").header("X-Device-Key", DEVICE_KEY), null, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.on").value(false));
        call(post("/api/pilot/start"), admin, null).andExpect(status().isOk());
        try {
            call(get("/api/device/field-test").header("X-Device-Key", DEVICE_KEY), null, null)
                    .andExpect(jsonPath("$.on").value(true));
        } finally {
            call(post("/api/pilot/stop"), admin, null);
        }
    }

    @Test
    void aQueuedScanKeepsItsTimeAndIsNeverRecordedTwice() throws Exception {
        String admin = staff("pil.admin4", Role.SUPER_ADMIN);
        LocalDateTime when = LocalDateTime.now(clock).minusDays(3).withHour(9).withMinute(30).withSecond(0).withNano(0);
        LocalDate day = when.toLocalDate();
        String body = "{\"deviceId\":\"gate-desk\",\"direction\":\"IN\",\"identifier\":\"QUE0001\","
                + "\"scannedAt\":\"" + when + "\",\"clientScanId\":\"desk-q-0001\"}";

        // Field test off: a queued scan is dropped, not decided.
        call(post("/api/device/gate").header("X-Device-Key", DEVICE_KEY), null, body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(false))
                .andExpect(jsonPath("$.reason").value("FIELD_TEST_OFF"));

        call(post("/api/pilot/start"), admin, null).andExpect(status().isOk());
        try {
            for (int i = 0; i < 2; i++) {   // the second upload is a retry of the same scan
                call(post("/api/device/gate").header("X-Device-Key", DEVICE_KEY), null, body)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.allowed").value(true))
                        .andExpect(jsonPath("$.reason").value("PILOT"));
            }
            call(get("/api/pilot/summary?from=" + day + "&to=" + day), admin, null)
                    .andExpect(jsonPath("$.scans").value(1));
            call(get("/api/pilot/scans?from=" + day + "&to=" + day), admin, null)
                    .andExpect(jsonPath("$[0].identifier").value("QUE0001"))
                    .andExpect(jsonPath("$[0].when").value(org.hamcrest.Matchers.startsWith(day + "T09:30")));
        } finally {
            call(post("/api/pilot/stop"), admin, null);
        }
    }

}
