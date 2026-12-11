package com.mabini.parking.user;

import com.mabini.parking.auth.AuthUser;
import com.mabini.parking.common.Roles;
import com.mabini.parking.common.exception.ApiException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Profile pictures. The id of "my" picture comes from the token. Staff can see anyone's picture, nobody else can. */
@RestController
@RequestMapping("/api")
public class AvatarController {

    private final AvatarService avatars;

    public AvatarController(AvatarService avatars) {
        this.avatars = avatars;
    }

    @PutMapping("/users/me/avatar")
    public ResponseEntity<Void> upload(@AuthenticationPrincipal AuthUser current, @RequestParam("file") MultipartFile file) {
        avatars.replace(current.id(), file);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/users/me/avatar")
    public ResponseEntity<Void> remove(@AuthenticationPrincipal AuthUser current) {
        avatars.remove(current.id());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/users/me/avatar")
    public ResponseEntity<byte[]> mine(@AuthenticationPrincipal AuthUser current) {
        return picture(current.id());
    }

    @GetMapping("/manager/users/{id}/avatar")
    @PreAuthorize(Roles.STAFF)
    public ResponseEntity<byte[]> of(@PathVariable Long id) {
        return picture(id);
    }

    private ResponseEntity<byte[]> picture(Long userId) {
        byte[] bytes = avatars.read(userId).orElseThrow(() -> ApiException.notFound("NO_PICTURE", "No profile picture."));
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .header(HttpHeaders.CACHE_CONTROL, "private, no-cache")
                .body(bytes);
    }
}
