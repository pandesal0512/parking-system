package com.mabini.parking.flow;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mabini.parking.common.enums.Role;
import com.mabini.parking.user.User;
import com.mabini.parking.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Profile pictures: optional, JPG/PNG up to 2 MB, saved as a small square JPEG, visible to the owner and staff only. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:profile_picture_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class ProfilePictureTest {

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

    private String token(String username) throws Exception {
        String body = send(post("/api/auth/login"), null,
                "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, PASSWORD))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }

    private String manager() throws Exception {
        if (users.findByUsername("pp.manager").isEmpty()) {
            User u = new User();
            u.setUsername("pp.manager");
            u.setFullName("Manager");
            u.setPasswordHash(encoder.encode(PASSWORD));
            u.setRole(Role.PARKING_MANAGER);
            u.setActive(true);
            u.setMustChangePassword(false);
            u.setCreatedAt(LocalDateTime.now(clock));
            users.save(u);
        }
        return token("pp.manager");
    }

    private String student(String username) throws Exception {
        send(post("/api/auth/register"), null, """
                {"username":"%s","fullName":"Pic %s","password":"%s","userType":"STUDENT","department":"CCS","schoolId":"SID-%s"}
                """.formatted(username, username, PASSWORD, username)).andExpect(status().isCreated());
        return token(username);
    }

    private static byte[] image(String format, int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < w; x++) for (int y = 0; y < h; y++) img.setRGB(x, y, (x * 7) << 16 | (y * 3) << 8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, format, out);
        return out.toByteArray();
    }

    private ResultActions upload(String bearer, String name, String type, byte[] bytes) throws Exception {
        MockHttpServletRequestBuilder b = multipart(HttpMethod.PUT, "/api/users/me/avatar")
                .file(new MockMultipartFile("file", name, type, bytes));
        b.header("Authorization", "Bearer " + bearer);
        return mvc.perform(b);
    }

    @Test
    void aPictureIsOptionalAndIsSavedAsASmallSquare() throws Exception {
        String me = student("pp.one");
        String other = student("pp.two");
        send(get("/api/users/me"), me, null).andExpect(jsonPath("$.hasAvatar").value(false));
        send(get("/api/users/me/avatar"), me, null).andExpect(status().isNotFound());

        // A wide PNG is cut to a centred square of 256x256 and saved as a JPEG.
        upload(me, "me.png", "image/png", image("png", 600, 300)).andExpect(status().isNoContent());
        send(get("/api/users/me"), me, null).andExpect(jsonPath("$.hasAvatar").value(true));
        byte[] saved = send(get("/api/users/me/avatar"), me, null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        BufferedImage read = ImageIO.read(new ByteArrayInputStream(saved));
        assertThat(read.getWidth()).isEqualTo(256);
        assertThat(read.getHeight()).isEqualTo(256);
        assertThat(saved[0] & 0xFF).isEqualTo(0xFF);          // JPEG

        // Staff can see it, another student cannot, and nobody who is signed out can.
        String id = objectMapper.readTree(send(get("/api/users/me"), me, null).andReturn().getResponse().getContentAsString()).get("id").asText();
        send(get("/api/manager/users/" + id + "/avatar"), manager(), null).andExpect(status().isOk());
        send(get("/api/manager/users/" + id + "/avatar"), other, null).andExpect(status().isForbidden());
        send(get("/api/manager/users/" + id + "/avatar"), null, null).andExpect(status().isUnauthorized());

        // A new picture replaces the old one, and it can be removed any time.
        upload(me, "me.jpg", "image/jpeg", image("jpg", 400, 400)).andExpect(status().isNoContent());
        send(delete("/api/users/me/avatar"), me, null).andExpect(status().isNoContent());
        send(get("/api/users/me"), me, null).andExpect(jsonPath("$.hasAvatar").value(false));
        send(get("/api/users/me/avatar"), me, null).andExpect(status().isNotFound());
    }

    @Test
    void onlyRealPicturesUpTo2MbAreAccepted() throws Exception {
        String me = student("pp.three");
        upload(me, "notes.txt", "text/plain", "hello".getBytes()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PICTURE_TYPE"));
        // A file that says it is a PNG but is not one is refused as well.
        byte[] fake = new byte[200];
        fake[0] = (byte) 0x89; fake[1] = 'P'; fake[2] = 'N'; fake[3] = 'G';
        upload(me, "fake.png", "image/png", fake).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PICTURE_UNREADABLE"));
        upload(me, "big.jpg", "image/jpeg", new byte[2 * 1024 * 1024 + 1]).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PICTURE_TOO_BIG"));
        send(get("/api/users/me"), me, null).andExpect(jsonPath("$.hasAvatar").value(false));
    }
}
