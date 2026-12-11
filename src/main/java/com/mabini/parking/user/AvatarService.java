package com.mabini.parking.user;

import com.mabini.parking.common.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Profile pictures. A JPG or PNG up to 2 MB is accepted, cut to a centred square and saved again as a 256x256 JPEG.
 * Saving it again drops everything hidden in the original file (camera model, GPS location) and leaves only the picture.
 * Files have random names, are not served by the web server, and are only given to the owner and to staff.
 */
@Service
public class AvatarService {

    static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int SIZE = 256;
    private static final Pattern NAME = Pattern.compile("^[0-9a-f]{32}\\.jpg$");

    private final UserRepository users;
    private final Path dir;

    public AvatarService(UserRepository users, @Value("${app.avatars.dir:uploads/avatars}") String directory) {
        this.users = users;
        this.dir = Path.of(directory).toAbsolutePath().normalize();
    }

    @Transactional
    public void replace(Long userId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("NO_FILE", "Choose a picture first.");
        }
        if (file.getSize() > MAX_BYTES) {
            throw ApiException.badRequest("PICTURE_TOO_BIG", "The picture is bigger than 2 MB. Choose a smaller one.");
        }
        byte[] jpeg = toSquareJpeg(file);
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("USER_NOT_FOUND", "Account not found."));
        String old = user.getAvatar();
        String name = UUID.randomUUID().toString().replace("-", "") + ".jpg";
        try {
            Files.createDirectories(dir);
            Files.write(dir.resolve(name), jpeg);
        } catch (IOException e) {
            throw ApiException.badRequest("PICTURE_NOT_SAVED", "The picture could not be saved. Try again.");
        }
        user.setAvatar(name);
        delete(old);
    }

    @Transactional
    public void remove(Long userId) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("USER_NOT_FOUND", "Account not found."));
        String old = user.getAvatar();
        user.setAvatar(null);
        delete(old);
    }

    @Transactional(readOnly = true)
    public Optional<byte[]> read(Long userId) {
        return users.findById(userId).map(User::getAvatar).flatMap(this::readFile);
    }

    private Optional<byte[]> readFile(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            return Optional.empty();
        }
        try {
            Path path = dir.resolve(name).normalize();
            return path.startsWith(dir) && Files.isRegularFile(path) ? Optional.of(Files.readAllBytes(path)) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** Deletes a stored file. Called when the picture is replaced or removed, and for an account that is erased. */
    public void delete(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            return;
        }
        try {
            Files.deleteIfExists(dir.resolve(name).normalize());
        } catch (IOException | RuntimeException e) {
            // A leftover file is harmless.
        }
    }

    private static byte[] toSquareJpeg(MultipartFile file) {
        try {
            byte[] bytes = file.getBytes();
            boolean jpg = bytes.length > 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
            boolean png = bytes.length > 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G';
            if (!jpg && !png) {
                throw ApiException.badRequest("PICTURE_TYPE", "Only JPG or PNG pictures are accepted.");
            }
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(bytes));
            if (source == null || source.getWidth() < 32 || source.getHeight() < 32) {
                throw ApiException.badRequest("PICTURE_UNREADABLE", "That picture could not be read. Try another one.");
            }
            if ((long) source.getWidth() * source.getHeight() > 40_000_000L) {
                throw ApiException.badRequest("PICTURE_TOO_BIG", "That picture is too large. Choose a smaller one.");
            }
            int side = Math.min(source.getWidth(), source.getHeight());
            BufferedImage square = source.getSubimage((source.getWidth() - side) / 2, (source.getHeight() - side) / 2, side, side);
            BufferedImage out = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setColor(Color.WHITE);                       // a transparent PNG gets a white background
            g.fillRect(0, 0, SIZE, SIZE);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(square, 0, 0, SIZE, SIZE, null);
            g.dispose();

            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.85f);
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            try (MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(result)) {
                writer.setOutput(stream);
                writer.write(null, new IIOImage(out, null, null), param);     // no metadata is written
            } finally {
                writer.dispose();
            }
            return result.toByteArray();
        } catch (IOException | RuntimeException e) {
            if (e instanceof ApiException api) {
                throw api;
            }
            throw ApiException.badRequest("PICTURE_UNREADABLE", "That picture could not be read. Try another one.");
        }
    }
}
