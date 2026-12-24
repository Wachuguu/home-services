package com.tasker.job;

import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

/** Photos on a request (BOOK-04, API.md section 8): private, and without the place where they were taken. */
class JobPhotoTest extends IntegrationTest {

    private String amina, dan, eve;
    private UUID danId, aminaId, job;

    @BeforeEach
    void aminaAskedDan() throws Exception {
        amina = people.verified("Amina Yusuf", "0711000001", "CLIENT");
        dan = people.verified("Dan Otieno", "0711000002", "PROVIDER");
        eve = people.verified("Eve Njeri", "0711000003", "PROVIDER");
        aminaId = UUID.fromString(read(people.get("me", amina), "$.id"));
        danId = UUID.fromString(read(people.get("me", dan), "$.id"));
        job = testJob("REQUESTED", aminaId, danId);
    }

    @Test
    void theProviderBeingAskedSeesThePhoto() throws Exception {
        String photo = read(add(amina, picture(60, 40)), "$.id");
        assertThat(read(people.get("jobs/" + job, dan), "$.photos[0]")).isEqualTo(photo);
        MockHttpServletResponse seen = people.get("jobs/" + job + "/photos/" + photo, dan);
        assertThat(seen.getStatus()).isEqualTo(200);
        assertThat(seen.getContentType()).isEqualTo("image/jpeg");
        assertThat(seen.getHeader("Cache-Control")).contains("no-store");
        assertThat(ImageIO.read(new ByteArrayInputStream(seen.getContentAsByteArray())).getWidth()).isEqualTo(60);
    }

    @Test
    void thePlaceHiddenInThePhotoIsRemovedAndItStandsUpright() throws Exception {
        byte[] sideways = withHiddenData(picture(60, 40), 6);
        assertThat(new String(sideways, StandardCharsets.ISO_8859_1)).contains("GPS-SECRET");
        String photo = read(add(amina, sideways), "$.id");
        byte[] seen = people.get("jobs/" + job + "/photos/" + photo, dan).getContentAsByteArray();
        assertThat(new String(seen, StandardCharsets.ISO_8859_1)).doesNotContain("GPS-SECRET", "Exif");
        BufferedImage upright = ImageIO.read(new ByteArrayInputStream(seen));
        assertThat(upright.getWidth()).isEqualTo(40);
        assertThat(upright.getHeight()).isEqualTo(60);
        assertThat(new Color(upright.getRGB(35, 5)).getRed()).as("the red corner was top left, and is now top right").isGreaterThan(180);
        assertThat(new Color(upright.getRGB(5, 55)).getRed()).isLessThan(80);
        byte[] stored = db.queryForObject("SELECT content FROM job_photos", byte[].class);
        assertThat(stored).as("not readable in the database").isNotEqualTo(seen);
    }

    @Test
    void onlyRealPhotosUpToFive() throws Exception {
        assertThat(add(amina, "<html>not a photo</html>".getBytes()).getStatus()).isEqualTo(400);
        byte[] broken = picture(60, 40);
        assertThat(add(amina, java.util.Arrays.copyOf(broken, 30)).getStatus()).isEqualTo(400);
        for (int i = 0; i < 5; i++) assertThat(add(amina, picture(20, 20)).getStatus()).isEqualTo(201);
        assertThat(add(amina, picture(20, 20)).getStatus()).isEqualTo(400);
        assertThat(count()).isEqualTo(5);
    }

    @Test
    void aTinyFileThatUnpacksIntoAHugePictureIsRefusedBeforeUnpacking() throws Exception {
        byte[] png = png(10, 10);
        ByteBuffer.wrap(png).putInt(16, 50_000).putInt(20, 50_000); // the size written in the file
        assertThat(add(amina, png).getStatus()).isEqualTo(400);
    }

    @Test
    void onlyTheClientAddsAndRemovesAndOnlyBeforeSomeoneAccepts() throws Exception {
        assertThat(add(dan, picture(20, 20)).getStatus()).as("the provider").isEqualTo(403);
        assertThat(add(eve, picture(20, 20)).getStatus()).as("a stranger").isEqualTo(404);
        assertThat(add(null, picture(20, 20)).getStatus()).isEqualTo(401);
        String photo = read(add(amina, picture(20, 20)), "$.id");
        assertThat(people.call(HttpMethod.DELETE, "jobs/" + job + "/photos/" + photo, dan, null).getStatus()).isEqualTo(403);
        people.post("jobs/" + job + "/accept", dan, null);
        assertThat(add(amina, picture(20, 20)).getStatus()).isEqualTo(409);
        assertThat(people.call(HttpMethod.DELETE, "jobs/" + job + "/photos/" + photo, amina, null).getStatus()).isEqualTo(409);
        assertThat(count()).isEqualTo(1);
    }

    @Test
    void removedMeansGone() throws Exception {
        String photo = read(add(amina, picture(20, 20)), "$.id");
        assertThat(people.call(HttpMethod.DELETE, "jobs/" + job + "/photos/" + photo, amina, null).getStatus()).isEqualTo(204);
        assertThat(count()).isZero();
        assertThat(people.get("jobs/" + job + "/photos/" + photo, amina).getStatus()).isEqualTo(404);
    }

    @Test
    void aPhotoCannotBeOpenedThroughAnotherJobOrByAStranger() throws Exception {
        String photo = read(add(amina, picture(20, 20)), "$.id");
        UUID other = testJob("REQUESTED", aminaId, UUID.fromString(read(people.get("me", eve), "$.id")));
        assertThat(people.get("jobs/" + other + "/photos/" + photo, eve).getStatus()).isEqualTo(404);
        assertThat(people.get("jobs/" + job + "/photos/" + photo, eve).getStatus()).isEqualTo(404);
        assertThat(people.get("jobs/" + job + "/photos/" + photo, null).getStatus()).isEqualTo(401);
    }

    @Test
    void afterDecliningOrCancellingTheProviderSeesNoPhotos() throws Exception {
        String photo = read(add(amina, picture(20, 20)), "$.id");
        people.post("jobs/" + job + "/accept", dan, null);
        assertThat(people.get("jobs/" + job + "/photos/" + photo, dan).getStatus()).isEqualTo(200);
        people.post("jobs/" + job + "/cancel", amina, null);
        assertThat(people.get("jobs/" + job + "/photos/" + photo, dan).getStatus()).isEqualTo(404);
        assertThat(people.get("jobs/" + job + "/photos/" + photo, amina).getStatus()).isEqualTo(200);
    }

    private int count() {
        return db.queryForObject("SELECT count(*) FROM job_photos", Integer.class);
    }

    private MockHttpServletResponse add(String token, byte[] content) throws Exception {
        var call = multipart("/api/v1/jobs/" + job + "/photos").file(new MockMultipartFile("file", "x.jpg", "image/jpeg", content));
        if (token != null) call.header("Authorization", "Bearer " + token);
        return mvc.perform(call).andReturn().getResponse();
    }

    private static byte[] picture(int width, int height) throws Exception {
        return write(width, height, "jpeg");
    }

    private static byte[] png(int width, int height) throws Exception {
        return write(width, height, "png");
    }

    /** Black, with a red top left corner. */
    private static byte[] write(int width, int height, String format) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D pen = image.createGraphics();
        pen.setColor(Color.RED);
        pen.fillRect(0, 0, 16, 16);
        pen.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }

    /** Adds what a phone adds: which way it was held, and a secret in place of the GPS position. */
    private static byte[] withHiddenData(byte[] jpeg, int orientation) {
        byte[] secret = "GPS-SECRET".getBytes(StandardCharsets.US_ASCII);
        ByteBuffer exif = ByteBuffer.allocate(4 + 6 + 8 + 2 + 12 + 4 + secret.length);
        exif.putShort((short) 0xFFE1).putShort((short) (exif.capacity() - 2)).put("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        exif.put("MM".getBytes(StandardCharsets.US_ASCII)).putShort((short) 42).putInt(8);
        exif.putShort((short) 1).putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0);
        exif.putInt(0).put(secret);
        return ByteBuffer.allocate(jpeg.length + exif.capacity()).put(jpeg, 0, 2).put(exif.array()).put(jpeg, 2, jpeg.length - 2).array();
    }
}
