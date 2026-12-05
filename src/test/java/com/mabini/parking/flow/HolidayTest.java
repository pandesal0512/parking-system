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
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Parking cannot be reserved on a holiday, and staff (manager or super admin) edit the holiday list. */
@SpringBootTest(properties = {
        "app.reservation.block-holidays=true",
        "app.reservation.auto-approve=true",
        "app.reservation.max-per-day=100",
        "spring.datasource.url=jdbc:h2:mem:holiday_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class HolidayTest {

    private static final String PASSWORD = "correct-horse-1";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired HolidayRepository holidays;
    @Autowired PasswordEncoder encoder;
    @Autowired Clock clock;

    /** The seeded list may include the days this test uses, so start from an empty list. */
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
    void holidayBlocksReservationsAndRemovingItReopensTheDay() throws Exception {
        String admin = staff("hol.manager0", Role.PARKING_MANAGER);   // a parking manager can close days
        String manager = staff("hol.manager1", Role.PARKING_MANAGER);
        String user = userWithApprovedVehicle("hol.user1", "hol 0001", manager);

        LocalDate holiday = LocalDate.now(clock).plusDays(3);
        send(post("/api/manager/holidays"), admin,
                "{\"date\":\"%s\",\"name\":\"Test Holiday\"}".formatted(holiday)).andExpect(status().isOk());

        send(get("/api/holidays"), user, null).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Test Holiday"));

        // On the holiday: refused, and the message names it.
        send(post("/api/reservations"), user, window(holiday.atTime(9, 0), 2))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("HOLIDAY"));
        send(get("/api/reservations/availability?vehicleType=MOTORCYCLE&start=" + holiday.atTime(9, 0)
                + "&end=" + holiday.atTime(11, 0)), user, null).andExpect(status().isBadRequest());

        // The day before is fine, but a window that runs past midnight into the holiday is not.
        LocalDate before = holiday.minusDays(1);
        send(post("/api/reservations"), user, window(before.atTime(21, 0), 5))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("HOLIDAY"));
        send(post("/api/reservations"), user, window(before.atTime(9, 0), 2)).andExpect(status().isCreated());

        // Remove the holiday and the day opens again.
        send(delete("/api/manager/holidays/" + holiday), admin, null).andExpect(status().isOk());
        send(post("/api/reservations"), user, window(holiday.atTime(9, 0), 2)).andExpect(status().isCreated());
    }

    @Test
    void closingADayCanCancelReservationsAlreadyMade() throws Exception {
        String manager = staff("hol.manager3", Role.PARKING_MANAGER);
        String user = userWithApprovedVehicle("hol.user3", "hol 0003", manager);
        LocalDate day = LocalDate.now(clock).plusDays(5);  // its own day: the other tests share this database and book days 2 and 3
        send(post("/api/reservations"), user, window(day.atTime(9, 0), 2)).andExpect(status().isCreated());

        // Closing without the option leaves the reservation alone.
        send(post("/api/manager/holidays"), manager,
                "{\"date\":\"%s\",\"name\":\"Flood\"}".formatted(day))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cancelledReservations").value(0));
        send(get("/api/reservations/me"), user, null).andExpect(jsonPath("$[0].status").value("ACTIVE"));

        // Closing again with the option cancels it and tells the owner why.
        send(post("/api/manager/holidays"), manager,
                "{\"date\":\"%s\",\"name\":\"Flood\",\"cancelReservations\":true}".formatted(day))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cancelledReservations").value(1));
        send(get("/api/reservations/me"), user, null)
                .andExpect(jsonPath("$[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$[0].reviewNote").value(org.hamcrest.Matchers.containsString("Flood")));
    }

    @Test
    void usersCannotEditTheListAndStaffCan() throws Exception {
        String manager = staff("hol.manager2", Role.PARKING_MANAGER);
        String user = userWithApprovedVehicle("hol.user2", "hol 0002", manager);
        String body = "{\"date\":\"%s\",\"name\":\"Nope\"}".formatted(LocalDate.now(clock).plusDays(2));
        send(post("/api/manager/holidays"), user, body).andExpect(status().isForbidden());
        send(post("/api/manager/holidays"), null, body).andExpect(status().isUnauthorized());
        send(delete("/api/manager/holidays/" + LocalDate.now(clock).plusDays(2)), user, null)
                .andExpect(status().isForbidden());
        send(post("/api/manager/holidays"), manager, body).andExpect(status().isOk());
    }
}
