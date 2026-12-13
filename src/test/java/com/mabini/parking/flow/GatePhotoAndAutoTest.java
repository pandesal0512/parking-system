package com.mabini.parking.flow;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mabini.parking.common.enums.Role;
import com.mabini.parking.log.DeniedAttemptRepository;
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
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Gate photos (kept with each entry, exit and refusal, staff only) and the RFID reader's automatic in/out with its cooldown.
 */
@org.springframework.context.annotation.Import(TestClockConfig.class)
@SpringBootTest(properties = {
        "app.device.api-key=test-device-key-0123456789",
        "app.reservation.auto-approve=false",
        "spring.datasource.url=jdbc:h2:mem:gate_photo_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class GatePhotoAndAutoTest {

    private static final String KEY = "test-device-key-0123456789";
    private static final String PASSWORD = "correct-horse-1";
    /** The first bytes of a JPEG are enough for the check (FF D8 FF), the rest is just filler. */
    private static final String JPEG = Base64.getEncoder().encodeToString(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3, 4, 5, 6});

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired TestClock clock;
    @Autowired DeniedAttemptRepository denied;

    private ResultActions send(MockHttpServletRequestBuilder b, String bearer, String deviceKey, String json) throws Exception {
        if (bearer != null) b.header("Authorization", "Bearer " + bearer);
        if (deviceKey != null) b.header("X-Device-Key", deviceKey);
        if (json != null) b.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(b).andDo(r -> {   // TEMPORARY DEBUG: shows what the gate answered
            if (r.getRequest().getRequestURI().contains("/api/device/gate") && !r.getResponse().getContentAsString().contains("\"allowed\"")) {
                System.out.println("DEBUG-GATE " + r.getResponse().getStatus() + " " + r.getResponse().getContentAsString());
            }
        });
    }

    private String token(String username) throws Exception {
        String body = send(post("/api/auth/login"), null, null,
                "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, PASSWORD))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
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
        return token(username);
    }

    /** A student with an approved vehicle (plate + tag) and a reservation that is valid now. */
    private void carWithReservation(String username, String plate, String tag, String admin, String manager) throws Exception {
        send(post("/api/auth/register"), null, null, """
                {"username":"%s","fullName":"Auto %s","password":"%s","userType":"STUDENT","department":"CCS","schoolId":"SID-%s"}
                """.formatted(username, username, PASSWORD, username)).andExpect(status().isCreated());
        String user = token(username);
        String body = send(post("/api/vehicles/me"), user, null,
                "{\"vehicleType\":\"MOTORCYCLE\",\"identifier\":\"%s\"}".formatted(plate))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long vehicleId = objectMapper.readTree(body).get("id").asLong();
        send(post("/api/manager/vehicles/" + vehicleId + "/approve"), admin, null, null).andExpect(status().isOk());
        send(put("/api/manager/vehicles/" + vehicleId + "/rfid"), admin, null, "{\"rfidTag\":\"" + tag + "\"}").andExpect(status().isOk());
        LocalDateTime start = LocalDateTime.now(clock).plusMinutes(1);
        String created = send(post("/api/reservations"), user, null, """
                {"start":"%s","end":"%s","reason":"test"}
                """.formatted(start, start.plusHours(3))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long reservationId = objectMapper.readTree(created).get("id").asLong();
        send(post("/api/manager/reservations/" + reservationId + "/approve"), manager, null, null).andExpect(status().isOk());
    }

    private void advance(String admin, int minutes) throws Exception {
        clock.advance(minutes);
    }

    private static String body(String plate, String tag, String direction, String photo) {
        StringBuilder b = new StringBuilder("{\"deviceId\":\"gate-desk\"");
        if (direction != null) b.append(",\"direction\":\"").append(direction).append("\"");
        if (plate != null) b.append(",\"identifier\":\"").append(plate).append("\"");
        if (tag != null) b.append(",\"rfidTag\":\"").append(tag).append("\"");
        if (photo != null) b.append(",\"photo\":\"").append(photo).append("\"");
        return b.append("}").toString();
    }

    @Test
    void aPhotoIsKeptWithTheVisitAndOnlyStaffSeeIt() throws Exception {
        String admin = staff("gp.admin", Role.SUPER_ADMIN);
        String manager = staff("gp.manager", Role.PARKING_MANAGER);
        carWithReservation("gp.car1", "GP000001", "1111AAAA", admin, manager);

        // The entry with a photo, then the exit with another one.
        send(post("/api/device/gate"), null, KEY, body("GP000001", null, "IN", JPEG))
                .andExpect(jsonPath("$.allowed").value(true));
        String logs = send(get("/api/manager/logs"), manager, null, null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String photo = objectMapper.readTree(logs).get(0).get("entryPhoto").asText();
        assertThat(photo).matches("[0-9a-f]{32}\\.jpg");

        send(get("/api/manager/gate-photo/" + photo), manager, null, null)
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_JPEG));
        send(get("/api/manager/gate-photo/" + photo), null, null, null).andExpect(status().isUnauthorized());
        send(get("/api/manager/gate-photo/" + photo), token("gp.car1"), null, null).andExpect(status().isForbidden());
        send(get("/api/manager/gate-photo/not-a-photo.jpg"), manager, null, null).andExpect(status().isNotFound());
        send(get("/api/manager/gate-photo/..%2F..%2Fapplication.properties"), manager, null, null).andExpect(status().is4xxClientError());

        // Only the super admin can delete a photo. The visit stays, the picture is gone.
        send(delete("/api/admin/gate-photo/" + photo), manager, null, null).andExpect(status().isForbidden());
        send(delete("/api/admin/gate-photo/" + photo), admin, null, null).andExpect(status().isNoContent());
        send(get("/api/manager/gate-photo/" + photo), manager, null, null).andExpect(status().isNotFound());
        send(delete("/api/admin/gate-photo/" + photo), admin, null, null).andExpect(status().isNotFound());
        send(get("/api/manager/logs"), manager, null, null)
                .andExpect(jsonPath("$[0].entryPhoto").value(nullValue()))
                .andExpect(jsonPath("$[0].identifier").value("GP000001"));

        send(post("/api/device/gate"), null, KEY, body("GP000001", null, "OUT", JPEG))
                .andExpect(jsonPath("$.allowed").value(true));
        send(get("/api/manager/logs"), manager, null, null)
                .andExpect(jsonPath("$[0].exitPhoto").isNotEmpty());

        // A refused attempt keeps its photo too. A photo that is not a JPEG is ignored, and the gate still answers.
        send(post("/api/device/gate"), null, KEY, body("NOPE0000", null, "IN", JPEG))
                .andExpect(jsonPath("$.allowed").value(false));
        send(get("/api/manager/denied"), manager, null, null).andExpect(jsonPath("$[0].photo").isNotEmpty());
        String notJpeg = Base64.getEncoder().encodeToString("hello, not a picture".getBytes());
        send(post("/api/device/gate"), null, KEY, body("NOPE0001", null, "IN", notJpeg))
                .andExpect(status().isOk()).andExpect(jsonPath("$.allowed").value(false));
        send(get("/api/manager/denied"), manager, null, null).andExpect(jsonPath("$[0].photo").value(nullValue()));
    }

    @Test
    void theRfidReaderDecidesInOrOutAndIgnoresADoubleTap() throws Exception {
        String admin = staff("au.admin", Role.SUPER_ADMIN);
        String manager = staff("au.manager", Role.PARKING_MANAGER);
        carWithReservation("au.car1", "AU000001", "2222BBBB", admin, manager);
        long deniedBefore = denied.count();

        // No direction is sent: the card is outside, so this is an entry.
        send(post("/api/device/gate"), null, KEY, body(null, "2222BBBB", null, JPEG))
                .andExpect(jsonPath("$.allowed").value(true)).andExpect(jsonPath("$.direction").value("IN"))
                .andExpect(jsonPath("$.identifier").value("AU000001"));
        // A second tap right away is a double tap: ignored, and nothing is written to the refused list.
        send(post("/api/device/gate"), null, KEY, body(null, "2222BBBB", null, JPEG))
                .andExpect(jsonPath("$.allowed").value(false)).andExpect(jsonPath("$.reason").value("COOLDOWN"));
        assertThat(denied.count()).isEqualTo(deniedBefore);

        // Just before the cooldown ends it is still ignored, afterwards the card is inside, so this is the exit.
        advance(admin, 14);
        send(post("/api/device/gate"), null, KEY, body(null, "2222BBBB", null, null))
                .andExpect(jsonPath("$.reason").value("COOLDOWN"));
        advance(admin, 2);
        send(post("/api/device/gate"), null, KEY, body(null, "2222BBBB", null, JPEG))
                .andExpect(jsonPath("$.allowed").value(true)).andExpect(jsonPath("$.direction").value("OUT"));
        send(post("/api/device/gate"), null, KEY, body(null, "2222BBBB", null, null))
                .andExpect(jsonPath("$.reason").value("COOLDOWN"));

        // A card nobody owns is refused as usual, and a camera lane with a fixed direction ignores the cooldown.
        send(post("/api/device/gate"), null, KEY, body(null, "FFFF0000", null, null))
                .andExpect(jsonPath("$.reason").value("UNKNOWN_TAG"));
        send(post("/api/device/gate"), null, KEY, body("AU000001", null, "OUT", null))
                .andExpect(jsonPath("$.allowed").value(true));
    }

    @Test
    void theCooldownCanBeChangedInAdminSettingsWithinItsLimits() throws Exception {
        String admin = staff("cd.admin", Role.SUPER_ADMIN);
        String manager = staff("cd.manager", Role.PARKING_MANAGER);
        send(put("/api/admin/settings"), manager, null, "{\"values\":{\"gate.rfid-cooldown-minutes\":\"5\"}}").andExpect(status().isForbidden());
        send(put("/api/admin/settings"), admin, null, "{\"values\":{\"gate.rfid-cooldown-minutes\":\"0\"}}").andExpect(status().isBadRequest());
        send(put("/api/admin/settings"), admin, null, "{\"values\":{\"gate.rfid-cooldown-minutes\":\"61\"}}").andExpect(status().isBadRequest());
        send(put("/api/admin/settings"), admin, null, "{\"values\":{\"gate.rfid-cooldown-minutes\":\"2\"}}").andExpect(status().isOk());

        carWithReservation("cd.car1", "CD000001", "3333CCCC", admin, manager);
        send(post("/api/device/gate"), null, KEY, body(null, "3333CCCC", null, null)).andExpect(jsonPath("$.direction").value("IN"))
                .andExpect(jsonPath("$.allowed").value(true));
        advance(admin, 1);
        send(post("/api/device/gate"), null, KEY, body(null, "3333CCCC", null, null)).andExpect(jsonPath("$.reason").value("COOLDOWN"));
        advance(admin, 2);
        send(post("/api/device/gate"), null, KEY, body(null, "3333CCCC", null, null)).andExpect(jsonPath("$.direction").value("OUT"))
                .andExpect(jsonPath("$.allowed").value(true));
    }
}
