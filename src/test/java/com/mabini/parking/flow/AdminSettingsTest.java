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
import java.time.LocalDateTime;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Admin settings: only the super admin changes them, the change takes effect at once, and it is written to the audit log. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:admin_settings_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AdminSettingsTest {

    private static final String PASSWORD = "correct-horse-1";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired Clock clock;

    private ResultActions send(MockHttpServletRequestBuilder b, String bearer, String json) throws Exception {
        if (bearer != null) b.header("Authorization", "Bearer " + bearer);
        if (json != null) b.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(b);
    }

    private String staff(String username, Role role) throws Exception {
        if (users.findByUsername(username).isEmpty()) {
            User u = new User();
            u.setUsername(username);
            u.setFullName("Staff " + username);
            u.setPasswordHash(encoder.encode(PASSWORD));
            u.setRole(role);
            u.setActive(true);
            u.setMustChangePassword(false);
            u.setCreatedAt(LocalDateTime.now(clock));
            users.save(u);
        }
        String body = send(post("/api/auth/login"), null,
                "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, PASSWORD))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }

    @Test
    void onlyTheSuperAdminSeesAndChangesSettings() throws Exception {
        String manager = staff("set.manager", Role.PARKING_MANAGER);
        String admin = staff("set.admin", Role.SUPER_ADMIN);

        send(get("/api/admin/settings"), manager, null).andExpect(status().isForbidden());
        send(put("/api/admin/settings"), manager, "{\"values\":{\"reservation.max-hours\":\"4\"}}").andExpect(status().isForbidden());

        send(get("/api/admin/settings"), admin, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.key=='reservation.max-hours')].value").value(hasItem("10")))
                .andExpect(jsonPath("$[?(@.key=='reservation.max-hours')].changed").value(hasItem(false)));
    }

    @Test
    void aChangeIsValidatedSavedUsedAtOnceAndLogged() throws Exception {
        String admin = staff("set.admin", Role.SUPER_ADMIN);

        // Bad values save nothing, not even the good ones sent with them.
        send(put("/api/admin/settings"), admin, "{\"values\":{\"reservation.max-per-day\":\"2\",\"reservation.max-hours\":\"99\"}}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SETTING"));
        send(put("/api/admin/settings"), admin, "{\"values\":{\"nope.nothing\":\"1\"}}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("UNKNOWN_SETTING"));
        send(put("/api/admin/settings"), admin, "{\"values\":{\"reservation.block-holidays\":\"maybe\"}}").andExpect(status().isBadRequest());
        send(put("/api/admin/settings"), admin, "{\"values\":{}}").andExpect(status().isBadRequest());
        send(get("/api/admin/settings"), admin, null)
                .andExpect(jsonPath("$[?(@.key=='reservation.max-per-day')].changed").value(hasItem(false)));

        // The longest reservation becomes 1 hour: a 2-hour request is refused straight away.
        send(put("/api/admin/settings"), admin, "{\"values\":{\"reservation.max-hours\":\"1\"}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.key=='reservation.max-hours')].value").value(hasItem("1")))
                .andExpect(jsonPath("$[?(@.key=='reservation.max-hours')].changed").value(hasItem(true)));

        send(post("/api/auth/register"), null, """
                {"username":"set.user1","fullName":"Settings User","password":"%s","userType":"FACULTY","department":"CCS"}
                """.formatted(PASSWORD)).andExpect(status().isCreated());
        String user = send(post("/api/auth/login"), null, "{\"username\":\"set.user1\",\"password\":\"%s\"}".formatted(PASSWORD))
                .andReturn().getResponse().getContentAsString();
        String userToken = objectMapper.readTree(user).get("token").asText();
        long vehicleId = objectMapper.readTree(send(post("/api/vehicles/me"), userToken,
                "{\"vehicleType\":\"MOTORCYCLE\",\"identifier\":\"SET00001\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        send(post("/api/manager/vehicles/" + vehicleId + "/approve"), admin, null).andExpect(status().isOk());
        LocalDateTime start = LocalDateTime.now(clock).plusMinutes(5);
        send(post("/api/reservations"), userToken, """
                {"start":"%s","end":"%s"}
                """.formatted(start, start.plusHours(2))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TOO_LONG"));

        // Putting it back to the standard value removes the saved row, and the change is in the audit log.
        send(put("/api/admin/settings"), admin, "{\"values\":{\"reservation.max-hours\":\"10\"}}")
                .andExpect(jsonPath("$[?(@.key=='reservation.max-hours')].changed").value(hasItem(false)));
        send(get("/api/admin/audit"), admin, null)
                .andExpect(jsonPath("$[*].action").value(hasItem("SETTING_CHANGED")));
        send(post("/api/reservations"), userToken, """
                {"start":"%s","end":"%s"}
                """.formatted(start, start.plusHours(2))).andExpect(status().isCreated());
    }
}
