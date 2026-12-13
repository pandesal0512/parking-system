package com.mabini.parking.gate;

import com.mabini.parking.common.enums.Direction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

/** A card-tap photo holds IN | OUT side by side; the server keeps only the lane it chose. */
class SnapshotCropTest {

    private static String composite() throws Exception {
        BufferedImage image = new BufferedImage(200, 60, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.RED);
        g.fillRect(0, 0, 100, 60);      // IN lane
        g.setColor(Color.BLUE);
        g.fillRect(100, 0, 100, 60);    // OUT lane
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private static BufferedImage read(SnapshotService service, String name) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(service.read(name).orElseThrow()));
    }

    @Test
    void keepsTheLeftHalfForInAndTheRightHalfForOut(@TempDir Path dir) throws Exception {
        SnapshotService service = new SnapshotService(dir.toString());
        String in = service.save(composite());
        service.keepLane(in, Direction.IN);
        BufferedImage left = read(service, in);
        assertThat(left.getWidth()).isEqualTo(100);
        assertThat(new Color(left.getRGB(50, 30)).getRed()).isGreaterThan(150);

        String out = service.save(composite());
        service.keepLane(out, Direction.OUT);
        BufferedImage right = read(service, out);
        assertThat(right.getWidth()).isEqualTo(100);
        assertThat(new Color(right.getRGB(50, 30)).getBlue()).isGreaterThan(150);
    }

    @Test
    void noDirectionKeepsBothLanes(@TempDir Path dir) throws Exception {
        SnapshotService service = new SnapshotService(dir.toString());
        String name = service.save(composite());
        service.keepLane(name, null);
        assertThat(read(service, name).getWidth()).isEqualTo(200);
    }
}
