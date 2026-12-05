package com.mabini.parking.flow;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mabini.parking.common.enums.Role;
import com.mabini.parking.holiday.HolidayRepository;
import com.mabini.parking.user.User;
import com.mabini.parking.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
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
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.time.LocalDateTime;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** No classes on Sundays, so parking cannot be reserved on a Sunday. */
@SpringBootTest(properties = {
        "app.reservation.closed-on-sundays=true",
        "app.reservation.auto-approve=true",
        "app.reservation.max-per-day=100",
        "spring.datasource.url=jdbc:h2:mem:sunday_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class SundayTest {

    private static final String PASSWORD = "correct-horse-1";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired HolidayRepository holidays;
    @Autowired PasswordEncoder encoder;
    @Autowired Clock clock;

    /** Holidays are not what this test is about, so start from an empty list. */
    @BeforeEach
    void emptyList() {
        holidays.deleteAll();
    }

    private ResultActions send(MockHttpServletRequestBuilder builder, String token, String json) throws Exception {
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (json != null) builder.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(builder);
    }

    private String login(String username) throws Exception {
        String body = "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, PASSWORD);
        String response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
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

    /** Vehicles are approved by the super admin. This makes that account once and signs it in. */
    private String approver() throws Exception {
        return users.findByUsername("veh.approver").isEmpty()
                ? staff("veh.approver", Role.SUPER_ADMIN)
                : login("veh.approver");
    }

    private String userWithApprovedVehicle(String username, String plate, String manager) throws Exception {
        String reg = "{\"username\":\"%s\",\"fullName\":\"Hol %s\",\"password\":\"%s\",\"userType\":\"FACULTY\",\"department\":\"EDUC\"}"
                .formatted(username, username, PASSWORD);
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(reg))
                .andExpect(status().isCreated());
        String token = login(username);
        String body = "{\"vehicleType\":\"MOTORCYCLE\",\"identifier\":\"%s\",\"make\":\"Test\"}".formatted(plate);
        String response = send(post("/api/vehicles/me"), token, body)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(response).get("id").asLong();
        send(post("/api/manager/vehicles/" + id + "/approve"), approver(), null).andExpect(status().isOk());
        return token;
    }

    private String window(LocalDateTime start, int hours) {
        return "{\"start\":\"%s\",\"end\":\"%s\"}".formatted(start, start.plusHours(hours));
    }

    @Test
    void sundaysCannotBeReserved() throws Exception {
        String manager = staff("sun.manager1", Role.PARKING_MANAGER);
        String user = userWithApprovedVehicle("sun.user1", "sun 0001", manager);
        // Any 7-day window ahead holds a Sunday, so the next one is always in reach.
        LocalDate sunday = LocalDate.now(clock).with(TemporalAdjusters.next(DayOfWeek.SUNDAY));
        send(post("/api/reservations"), user, window(sunday.atTime(9, 0), 2))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SUNDAY"));
        send(get("/api/reservations/availability?vehicleType=MOTORCYCLE&start=" + sunday.atTime(9, 0)
                + "&end=" + sunday.atTime(11, 0)), user, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SUNDAY"));
    }
}
