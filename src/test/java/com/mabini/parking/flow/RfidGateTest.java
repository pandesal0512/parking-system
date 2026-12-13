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

/** The gate reads the plate first. The RFID tag is the backup. Either one is enough, but a plate and tag of different vehicles are refused. */
@SpringBootTest(properties = {
        "app.device.api-key=test-device-key-0123456789",
        "app.reservation.auto-approve=false",
        "spring.datasource.url=jdbc:h2:mem:rfid_gate_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class RfidGateTest {

    private static final String KEY = "test-device-key-0123456789";
    private static final String PASSWORD = "correct-horse-1";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired Clock clock;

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

    /** Registers a student with a vehicle, approved by the super admin. Returns {userToken, vehicleId}. */
    private Object[] approvedVehicle(String username, String plate, String admin) throws Exception {
        send(post("/api/auth/register"), null, null, """
                {"username":"%s","fullName":"Rfid %s","password":"%s","userType":"STUDENT","department":"CCS","schoolId":"SID-%s"}
                """.formatted(username, username, PASSWORD, username)).andExpect(status().isCreated());
        String user = token(username);
        String body = send(post("/api/vehicles/me"), user, null,
                "{\"vehicleType\":\"MOTORCYCLE\",\"identifier\":\"%s\"}".formatted(plate))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(body).get("id").asLong();
        send(post("/api/manager/vehicles/" + id + "/approve"), admin, null, null).andExpect(status().isOk());
        return new Object[]{user, id};
    }

    private static String gate(String plate, String tag, String direction) {
        StringBuilder b = new StringBuilder("{\"deviceId\":\"gate-entry\",\"direction\":\"" + direction + "\"");
        if (plate != null) b.append(",\"identifier\":\"").append(plate).append("\"");
        if (tag != null) b.append(",\"rfidTag\":\"").append(tag).append("\"");
        return b.append("}").toString();
    }

    @Test
    void onlyTheSuperAdminAssignsTagsAndEachTagBelongsToOneVehicle() throws Exception {
        String admin = staff("rfid.admin", Role.SUPER_ADMIN);
        String manager = staff("rfid.manager", Role.PARKING_MANAGER);
        long v1 = (Long) approvedVehicle("rfid.own1", "RF000011", admin)[1];
        long v2 = (Long) approvedVehicle("rfid.own2", "RF000012", admin)[1];

        send(put("/api/manager/vehicles/" + v1 + "/rfid"), manager, null, "{\"rfidTag\":\"04A3B2C1\"}").andExpect(status().isForbidden());
        send(put("/api/manager/vehicles/" + v1 + "/rfid"), admin, null, "{\"rfidTag\":\"04:a3:b2:c1\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.rfidTag").value("04A3B2C1"));
        send(put("/api/manager/vehicles/" + v2 + "/rfid"), admin, null, "{\"rfidTag\":\"04a3b2c1\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RFID_IN_USE"));
        send(put("/api/manager/vehicles/" + v2 + "/rfid"), admin, null, "{\"rfidTag\":\"hello!\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RFID_TAG"));

        // The same vehicle can be given the same tag again, and the tag can be removed.
        send(put("/api/manager/vehicles/" + v1 + "/rfid"), admin, null, "{\"rfidTag\":\"04A3B2C1\"}").andExpect(status().isOk());
        send(put("/api/manager/vehicles/" + v1 + "/rfid"), admin, null, "{\"rfidTag\":\"\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.rfidTag").doesNotExist());
    }

    /** A vehicle with an approved reservation that is valid right now. */
    private void reserveNow(Object[] vehicle, String manager) throws Exception {
        LocalDateTime start = LocalDateTime.now(clock).plusMinutes(1);
        String created = send(post("/api/reservations"), (String) vehicle[0], null, """
                {"start":"%s","end":"%s","reason":"test"}
                """.formatted(start, start.plusHours(2))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        // This test runs with reservations waiting for approval, so the parking manager approves it first.
        long reservationId = objectMapper.readTree(created).get("id").asLong();
        send(post("/api/manager/reservations/" + reservationId + "/approve"), manager, null, null).andExpect(status().isOk());
    }

    @Test
    void thePlateIsUsedFirstAndTheTagIsTheBackup() throws Exception {
        String admin = staff("rfid.admin", Role.SUPER_ADMIN);
        String manager = staff("rfid.manager", Role.PARKING_MANAGER);
        Object[] a = approvedVehicle("rfid.car1", "RF000021", admin);
        Object[] b = approvedVehicle("rfid.car2", "RF000022", admin);
        Object[] c = approvedVehicle("rfid.car3", "RF000023", admin);
        Object[] d = approvedVehicle("rfid.car4", "RF000024", admin);
        send(put("/api/manager/vehicles/" + a[1] + "/rfid"), admin, null, "{\"rfidTag\":\"AAAA0001\"}").andExpect(status().isOk());
        send(put("/api/manager/vehicles/" + b[1] + "/rfid"), admin, null, "{\"rfidTag\":\"BBBB0002\"}").andExpect(status().isOk());
        send(put("/api/manager/vehicles/" + c[1] + "/rfid"), admin, null, "{\"rfidTag\":\"CCCC0003\"}").andExpect(status().isOk());
        reserveNow(a, manager);   // b has no reservation on purpose
        reserveNow(c, manager);
        reserveNow(d, manager);

        // Nothing sent.
        send(post("/api/device/gate"), null, KEY, gate(null, null, "IN"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NOTHING_READ"));
        // A tag nobody owns, and a plate that is not registered.
        send(post("/api/device/gate"), null, KEY, gate(null, "FFFF9999", "IN"))
                .andExpect(jsonPath("$.allowed").value(false)).andExpect(jsonPath("$.reason").value("UNKNOWN_TAG"));
        send(post("/api/device/gate"), null, KEY, gate("NOPE 0000", null, "IN"))
                .andExpect(jsonPath("$.allowed").value(false)).andExpect(jsonPath("$.reason").value("UNREGISTERED"));
        // The tag of one vehicle with the plate of ANOTHER is refused, even though either one alone would do.
        send(post("/api/device/gate"), null, KEY, gate("RF000022", "AAAA0001", "IN"))
                .andExpect(jsonPath("$.allowed").value(false)).andExpect(jsonPath("$.reason").value("TAG_MISMATCH"));
        // The usual rules still apply after the vehicle is found: b has no reservation, by plate or by tag.
        send(post("/api/device/gate"), null, KEY, gate("rf-000022", null, "IN"))
                .andExpect(jsonPath("$.allowed").value(false)).andExpect(jsonPath("$.reason").value("NO_RESERVATION"));
        send(post("/api/device/gate"), null, KEY, gate(null, "bb:bb:00:02", "IN"))
                .andExpect(jsonPath("$.allowed").value(false)).andExpect(jsonPath("$.reason").value("NO_RESERVATION"));

        // The plate alone opens the gate (the camera mode).
        send(post("/api/device/gate"), null, KEY, gate("rf-000024", null, "IN"))
                .andExpect(jsonPath("$.allowed").value(true)).andExpect(jsonPath("$.identifier").value("RF000024"));
        // The tag alone opens it too (the plate could not be read), and so does a good tag with an unreadable plate.
        send(post("/api/device/gate"), null, KEY, gate(null, "aa:aa:00:01", "IN"))
                .andExpect(jsonPath("$.allowed").value(true)).andExpect(jsonPath("$.identifier").value("RF000021"));
        send(post("/api/device/gate"), null, KEY, gate("NOPE 0000", "CCCC0003", "IN"))
                .andExpect(jsonPath("$.allowed").value(true)).andExpect(jsonPath("$.identifier").value("RF000023"));
        send(get("/api/manager/gate/inside"), manager, null, null)
                .andExpect(jsonPath("$[*].identifier").value(hasItem("RF000021")));

        // Leaving needs only one of them: here just the tag, or just the plate.
        send(post("/api/device/gate"), null, KEY, gate(null, "AAAA0001", "OUT"))
                .andExpect(jsonPath("$.allowed").value(true)).andExpect(jsonPath("$.reason").doesNotExist());
        send(post("/api/device/gate"), null, KEY, gate("RF000024", null, "OUT"))
                .andExpect(jsonPath("$.allowed").value(true)).andExpect(jsonPath("$.reason").doesNotExist());
        send(get("/api/manager/gate/inside"), manager, null, null)
                .andExpect(jsonPath("$[?(@.identifier=='RF000021')]").isEmpty());
    }
}
