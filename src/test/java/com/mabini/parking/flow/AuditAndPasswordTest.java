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

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Staff actions are recorded, only the super admin reads the trail, and weak passwords are refused. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:audit_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AuditAndPasswordTest {

    private static final String PASSWORD = "correct-horse-1";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired Clock clock;

    private ResultActions send(MockHttpServletRequestBuilder builder, String token, String json) throws Exception {
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (json != null) builder.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(builder);
    }

    private String login(String username) throws Exception {
        String response = send(post("/api/auth/login"), null,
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

    @Test
    void deactivationIsRecordedWithWhoDidIt() throws Exception {
        String admin = staff("aud.admin", Role.SUPER_ADMIN);
        send(post("/api/auth/register"), null,
                "{\"username\":\"aud.faculty1\",\"fullName\":\"Aud Faculty\",\"password\":\"" + PASSWORD
                        + "\",\"userType\":\"FACULTY\",\"department\":\"CCS\"}")
                .andExpect(status().isCreated());
        long id = users.findByUsername("aud.faculty1").orElseThrow().getId();

        send(post("/api/manager/users/" + id + "/deactivate"), admin, null).andExpect(status().isOk());

        send(get("/api/admin/audit"), admin, null)
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("USER_DEACTIVATED")))
                .andExpect(content().string(containsString("aud.admin")))
                .andExpect(content().string(containsString("aud.faculty1")));
    }

    @Test
    void onlyTheSuperAdminReadsTheTrail() throws Exception {
        String manager = staff("aud.manager", Role.PARKING_MANAGER);
        send(get("/api/admin/audit"), manager, null).andExpect(status().isForbidden());
    }

    @Test
    void weakPasswordsAreRefused() throws Exception {
        for (String weak : new String[] {"onlyletters", "abc12345", "password12", "1234567890"}) {
            send(post("/api/auth/register"), null,
                    "{\"username\":\"weak.user" + Math.abs(weak.hashCode()) + "\",\"fullName\":\"Weak\",\"password\":\""
                            + weak + "\",\"userType\":\"FACULTY\",\"department\":\"CCS\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
        }
    }
}
