package com.mabini.parking.flow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mabini.parking.common.enums.Role;
import com.mabini.parking.user.User;
import com.mabini.parking.user.UserRepository;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.ByteArrayOutputStream;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Clock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A student uploads the registration card with the vehicle, the super admin approves it, and the student then reserves
 * their class days (choosing which ones). A manual reservation outside the schedule needs a reason.
 */
@SpringBootTest(properties = {
        "app.cards.required=true",
        "app.cards.dir=target/test-cards-schedule",
        "app.reservation.auto-approve=false",
        "app.reservation.max-per-day=1",
        "spring.datasource.url=jdbc:h2:mem:schedule_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class ScheduleFlowTest {

    private static final String PASSWORD = "correct-horse-1";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired Clock clock;

    /* ------------------------- helpers ------------------------- */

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

    private String register(String username, String userType, String schoolId) throws Exception {
        String body = "{\"username\":\"%s\",\"fullName\":\"Sched %s\",\"password\":\"%s\",\"userType\":\"%s\",\"department\":\"EDUC\",\"schoolId\":%s}"
                .formatted(username, username, PASSWORD, userType, schoolId == null ? "null" : "\"" + schoolId + "\"");
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        return login(username);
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
        return login(username);
    }

    /** A real PDF with the given lines as its text, like the PDF printed from the student portal. */
    private byte[] pdf(String... lines) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                content.setLeading(14f);
                content.newLineAtOffset(40, 750);
                for (String line : lines) {
                    content.showText(line);
                    content.newLine();
                }
                content.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    /** Classes: Mon and Wed 1:00 to 5:30 PM, Fri and Sat 11:30 AM to 1:00 PM. */
    private byte[] registrationCard() throws Exception {
        return pdf(
                "Registration Card",
                "Student Number : 241295 School Year / Term : 2026-2027 1st",
                "Name : Test, Student A. Course : Bachelor of Science in Computer Science",
                "Year / Grade : III Block : B",
                "Code Title Units / Hours Meeting",
                "CC 106 Application Development 3 01:00 PM - 02:30 PM | Mo.We CB 103a",
                "GEC 12 Entrepreneurial Mind 3 04:00 PM - 05:30 PM | Mo.We CB 103a",
                "AR 101 Architecture and Organization 3 11:30 AM - 01:00 PM | Fr.Sa ABb 106");
    }

    private ResultActions upload(String token, byte[] bytes, String name) throws Exception {
        return mvc.perform(multipart("/api/schedule/card")
                .file(new MockMultipartFile("file", name, "application/pdf", bytes))
                .header("Authorization", "Bearer " + token));
    }

    private JsonNode json(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private JsonNode planOf(String token) throws Exception {
        return json(send(get("/api/schedule/plan"), token, null).andExpect(status().isOk()));
    }

    /** The first class day after today that has space, other than the dates in "not". */
    private JsonNode availableDay(JsonNode plan, String... not) {
        LocalDate today = LocalDate.now(clock);
        outer:
        for (JsonNode day : plan) {
            if (!"AVAILABLE".equals(day.get("status").asText())) continue;
            if (!LocalDate.parse(day.get("date").asText()).isAfter(today)) continue;
            for (String skip : not) {
                if (day.get("date").asText().equals(skip)) continue outer;
            }
            return day;
        }
        return null;
    }

    /** The first day in the next 6 that has no class (Tuesday or Thursday). */
    private LocalDate dayWithoutClass() {
        LocalDate d = LocalDate.now(clock).plusDays(1);
        while (d.getDayOfWeek() != DayOfWeek.TUESDAY && d.getDayOfWeek() != DayOfWeek.THURSDAY) {
            d = d.plusDays(1);
        }
        return d;
    }

    /* ------------------------- tests ------------------------- */

    @Test
    void studentReservesClassDaysFromAnApprovedCard() throws Exception {
        String student = register("sched.student1", "STUDENT", "24-1295");
        String admin = staff("sched.admin", Role.SUPER_ADMIN);
        String manager = staff("sched.manager", Role.PARKING_MANAGER);
        String vehicleJson = "{\"vehicleType\":\"MOTORCYCLE\",\"identifier\":\"SCH 0001\",\"make\":\"Test\"}";

        // A student must upload the card before registering a vehicle.
        send(post("/api/vehicles/me"), student, vehicleJson)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CARD_REQUIRED"));

        // The upload is checked: it must be a PDF, and a registration card.
        upload(student, "not a pdf".getBytes(), "card.pdf")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NOT_A_PDF"));
        upload(student, pdf("Just some other document"), "other.pdf")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NOT_A_REGISTRATION_CARD"));
        upload(student, pdf("Registration Card", "Student Number : 1", "no subjects here"), "empty.pdf")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NO_SCHEDULE_FOUND"));

        // A good card is read, and waits for the super admin.
        JsonNode card = json(upload(student, registrationCard(), "card.pdf")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.studentNumber").value("241295"))
                .andExpect(jsonPath("$.studentNumberMatches").value(true))   // 24-1295 on the account = 241295 on the card
                .andExpect(jsonPath("$.meetings.length()").value(6)));
        long cardId = card.get("id").asLong();

        // Now the vehicle can be registered, and the super admin approves it.
        long vehicleId = json(send(post("/api/vehicles/me"), student, vehicleJson).andExpect(status().isCreated())).get("id").asLong();
        send(post("/api/manager/vehicles/" + vehicleId + "/approve"), admin, null).andExpect(status().isOk());

        // The class days cannot be reserved until the card is approved.
        send(get("/api/schedule/plan"), student, null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CARD_NOT_APPROVED"));

        // Only the super admin reviews cards.
        send(get("/api/admin/cards"), manager, null).andExpect(status().isForbidden());
        send(get("/api/admin/cards"), student, null).andExpect(status().isForbidden());
        send(post("/api/admin/cards/" + cardId + "/approve"), manager, null).andExpect(status().isForbidden());
        send(get("/api/admin/cards?status=PENDING"), admin, null).andExpect(status().isOk());
        send(post("/api/admin/cards/" + cardId + "/approve"), admin, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));

        // The plan lists the class days of the next week. Only class days, never Tuesday or Thursday.
        JsonNode plan = planOf(student);
        assertTrue(plan.size() > 0, "the next 7 days include class days");
        for (JsonNode day : plan) {
            DayOfWeek dow = LocalDate.parse(day.get("date").asText()).getDayOfWeek();
            assertTrue(dow == DayOfWeek.MONDAY || dow == DayOfWeek.WEDNESDAY || dow == DayOfWeek.FRIDAY || dow == DayOfWeek.SATURDAY,
                    "class day expected but got " + dow);
        }
        JsonNode dayA = availableDay(plan);
        JsonNode dayB = availableDay(plan, dayA.get("date").asText());
        assertNotNull(dayA);
        assertNotNull(dayB);
        String dateA = dayA.get("date").asText();
        String dateB = dayB.get("date").asText();

        // The student keeps day A and leaves day B out. Only day A is reserved, and it is approved at once.
        JsonNode results = json(send(post("/api/schedule/reserve"), student, "{\"dates\":[\"" + dateA + "\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].reserved").value(true)));
        assertEquals(dateA, results.get(0).get("date").asText());

        JsonNode mine = json(send(get("/api/reservations/me"), student, null).andExpect(status().isOk()));
        assertEquals(1, mine.size());
        assertEquals("SCHEDULE", mine.get(0).get("source").asText());
        assertEquals("ACTIVE", mine.get(0).get("status").asText());     // no manager approval for a schedule reservation

        // The same day again is refused, and the plan now shows it as already reserved.
        send(post("/api/schedule/reserve"), student, "{\"dates\":[\"" + dateA + "\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reserved").value(false))
                .andExpect(jsonPath("$[0].code").value("ALREADY_RESERVED"));
        boolean shownAsReserved = false;
        for (JsonNode day : planOf(student)) {
            if (day.get("date").asText().equals(dateA)) shownAsReserved = "ALREADY_RESERVED".equals(day.get("status").asText());
        }
        assertTrue(shownAsReserved);

        // A day with no class cannot be reserved this way, and the request cannot choose its own times.
        send(post("/api/schedule/reserve"), student, "{\"dates\":[\"" + dayWithoutClass() + "\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reserved").value(false))
                .andExpect(jsonPath("$[0].code").value("NOT_IN_SCHEDULE"));
        send(post("/api/schedule/reserve"), student, "{\"dates\":[]}").andExpect(status().isBadRequest());

        // A manual reservation outside the class schedule needs a reason, and still waits for the manager.
        LocalDate free = dayWithoutClass();
        String outside = "{\"start\":\"%s\",\"end\":\"%s\"%s}";
        String when = free + "T09:00:00";
        String until = free + "T10:00:00";
        send(post("/api/reservations"), student, outside.formatted(when, until, ""))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
        send(post("/api/reservations"), student, outside.formatted(when, until, ",\"reason\":\"   \""))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
        send(post("/api/reservations"), student, outside.formatted(when, until, ",\"reason\":\"Thesis meeting with my adviser\""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.source").value("MANUAL"))
                .andExpect(jsonPath("$.reason").value("Thesis meeting with my adviser"));

        // A manual reservation inside the class hours needs no reason.
        LocalDateTime startB = LocalDateTime.parse(dayB.get("start").asText());
        send(post("/api/reservations"), student,
                "{\"start\":\"%s\",\"end\":\"%s\"}".formatted(startB, startB.plusHours(1)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));

        // The parking manager sees what is waiting, where it came from, and the reason.
        send(get("/api/manager/reservations/pending"), manager, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.reason == 'Thesis meeting with my adviser')].source").value("MANUAL"));

        // Rejecting the card cancels the future reservations that were made from its schedule.
        send(post("/api/admin/cards/" + cardId + "/reject"), admin, "{\"note\":\"Wrong term\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        JsonNode after = json(send(get("/api/reservations/me"), student, null).andExpect(status().isOk()));
        boolean scheduleOneCancelled = false;
        for (JsonNode r : after) {
            if ("SCHEDULE".equals(r.get("source").asText())) scheduleOneCancelled = "CANCELLED".equals(r.get("status").asText());
        }
        assertTrue(scheduleOneCancelled, "the schedule reservation is cancelled when its card is rejected");
        send(get("/api/schedule/plan"), student, null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CARD_NOT_APPROVED"));
    }

    @Test
    void aNewUploadReplacesTheOldCardAndNeedsApprovalAgain() throws Exception {
        String student = register("sched.student2", "STUDENT", "99-0000");
        String admin = staff("sched.admin", Role.SUPER_ADMIN);

        long first = json(upload(student, registrationCard(), "card.pdf").andExpect(status().isCreated())).get("id").asLong();
        send(post("/api/admin/cards/" + first + "/approve"), admin, null).andExpect(status().isOk());

        // One card per student: uploading again replaces it and goes back to waiting.
        JsonNode second = json(upload(student, registrationCard(), "card-again.pdf").andExpect(status().isCreated()));
        assertEquals(first, second.get("id").asLong());
        assertEquals("PENDING", second.get("status").asText());
        assertEquals(6, second.get("meetings").size());                   // not 12: the old schedule was replaced
        assertFalse(second.get("studentNumberMatches") != null && second.get("studentNumberMatches").asBoolean());
        send(get("/api/schedule/card"), student, null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));

        // The super admin can download the PDF to check it.
        send(get("/api/admin/cards/" + first + "/file"), admin, null)
                .andExpect(status().isOk());
    }

    @Test
    void facultyAndPersonnelHaveNoCardAndNeedNoReason() throws Exception {
        String faculty = register("sched.faculty1", "FACULTY", null);

        upload(faculty, registrationCard(), "card.pdf")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CARD_NOT_REQUIRED"));
        send(get("/api/schedule/card"), faculty, null).andExpect(status().isNotFound());

        // A faculty member can register a vehicle without a card.
        send(post("/api/vehicles/me"), faculty, "{\"vehicleType\":\"MOTORCYCLE\",\"identifier\":\"SCH 0002\",\"make\":\"Test\"}")
                .andExpect(status().isCreated());
    }
}
