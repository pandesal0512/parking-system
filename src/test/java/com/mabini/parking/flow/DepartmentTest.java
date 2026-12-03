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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Students and faculty ask to change their course or department. Only the super admin approves. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:department_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class DepartmentTest {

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

    /** Registers a student, faculty member, or personnel account and returns its login token. */
    private String register(String username, String userType, String department) throws Exception {
        String dept = (department == null ? "" : ",\"department\":\"" + department + "\"")
                + ",\"schoolId\":\"SID-" + username + "\"";
        String body = "{\"username\":\"%s\",\"fullName\":\"Dept %s\",\"password\":\"%s\",\"userType\":\"%s\"%s}"
                .formatted(username, username, PASSWORD, userType, dept);
        send(post("/api/auth/register"), null, body).andExpect(status().isCreated());
        return login(username);
    }

    /** Creates a staff account directly (registration is only for the public) and returns its token. */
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

    private long requestId(ResultActions result) throws Exception {
        String json = result.andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("id").asLong();
    }

    @Test
    void changeWaitsForTheSuperAdminThenTakesEffect() throws Exception {
        String student = register("dept.student1", "STUDENT", "CCS");
        String admin = staff("dept.admin1", Role.SUPER_ADMIN);

        long id = requestId(send(post("/api/users/me/department-requests"), student, "{\"department\":\"CBAA\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING")));

        // Asking does not change the course yet.
        send(get("/api/users/me"), student, null).andExpect(jsonPath("$.department").value("CCS"));

        send(post("/api/admin/department-requests/" + id + "/approve"), admin, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        send(get("/api/users/me"), student, null).andExpect(jsonPath("$.department").value("CBAA"));
    }

    @Test
    void rejectionKeepsTheCurrentDepartmentAndShowsTheReason() throws Exception {
        String faculty = register("dept.faculty1", "FACULTY", "EDUC");
        String admin = staff("dept.admin2", Role.SUPER_ADMIN);

        long id = requestId(send(post("/api/users/me/department-requests"), faculty, "{\"department\":\"HS\"}")
                .andExpect(status().isCreated()));

        send(post("/api/admin/department-requests/" + id + "/reject"), admin, "{\"note\":\"Please send a copy of the new assignment.\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.reviewNote").value("Please send a copy of the new assignment."));

        send(get("/api/users/me"), faculty, null).andExpect(jsonPath("$.department").value("EDUC"));
    }

    @Test
    void parkingManagersCannotDecide() throws Exception {
        String student = register("dept.student2", "STUDENT", "CCS");
        String manager = staff("dept.manager2", Role.PARKING_MANAGER);

        long id = requestId(send(post("/api/users/me/department-requests"), student, "{\"department\":\"CCJE\"}")
                .andExpect(status().isCreated()));

        send(post("/api/admin/department-requests/" + id + "/approve"), manager, null)
                .andExpect(status().isForbidden());
    }

    @Test
    void onlyOnePendingChangeAtATime() throws Exception {
        String student = register("dept.student3", "STUDENT", "CCS");

        send(post("/api/users/me/department-requests"), student, "{\"department\":\"HS\"}")
                .andExpect(status().isCreated());
        send(post("/api/users/me/department-requests"), student, "{\"department\":\"CBAA\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_PENDING"));
    }

    @Test
    void personnelHaveNoDepartmentToRequest() throws Exception {
        String personnel = register("dept.personnel1", "PERSONNEL", null);

        send(post("/api/users/me/department-requests"), personnel, "{\"department\":\"CCS\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("NO_DEPARTMENT"));
    }
}
