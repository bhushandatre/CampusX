package com.campusx.media;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Upload -> image worker (thumbnail, checks, perceptual hash) -> photo-based lost/found matching. */
class ImagePipelineTest extends IntegrationTest {

    private final HttpClient http = HttpClient.newHttpClient();

    /** A synthetic "photo": a gradient with a few shapes. Same seed = same scene. */
    static BufferedImage scene(int seed, int width, int height, int brightness) {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.scale(width / 400.0, height / 300.0);
        g.setPaint(new GradientPaint(0, 0, new Color(40 + brightness, 60 + brightness, 90 + brightness),
                400, 300, new Color(200 + brightness / 2, 180 + brightness / 2, 120 + brightness / 2)));
        g.fillRect(0, 0, 400, 300);
        java.util.Random r = new java.util.Random(seed);
        for (int i = 0; i < 6; i++) {
            g.setColor(new Color(r.nextInt(200), r.nextInt(200), r.nextInt(200)));
            if (r.nextBoolean()) {
                g.fillOval(r.nextInt(300), r.nextInt(200), 40 + r.nextInt(120), 40 + r.nextInt(120));
            } else {
                g.fillRect(r.nextInt(300), r.nextInt(200), 40 + r.nextInt(120), 40 + r.nextInt(120));
            }
        }
        g.dispose();
        return img;
    }

    static byte[] encode(BufferedImage img, String format) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, format, out);
        return out.toByteArray();
    }

    /** Full client flow: ask for a URL, PUT the bytes to S3, tell the API it is uploaded. Returns the position. */
    private int upload(String token, long listingId, byte[] bytes, String contentType) throws Exception {
        JsonNode u = read(mockMvc.perform(post("/api/v1/listings/" + listingId + "/images/upload-url")
                        .header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("contentType", contentType, "contentLength", bytes.length))))
                .andExpect(status().isOk()).andReturn());
        HttpResponse<String> put = http.send(HttpRequest.newBuilder(URI.create(u.get("uploadUrl").asString()))
                .header("Content-Type", contentType).PUT(HttpRequest.BodyPublishers.ofByteArray(bytes)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(put.statusCode()).isEqualTo(200);
        int position = u.get("position").asInt();
        mockMvc.perform(post("/api/v1/listings/" + listingId + "/images/" + position + "/uploaded")
                .header("Authorization", token)).andExpect(status().isAccepted());
        return position;
    }

    private String imageStatus(long listingId, int position) {
        var rows = jdbc.queryForList("SELECT status FROM listing_images WHERE listing_id = ? AND position = ?",
                String.class, listingId, position);
        return rows.isEmpty() ? "DELETED" : rows.getFirst();
    }

    @Test
    void goodPhotoGetsAThumbnailAndBadOnesAreRemoved() throws Exception {
        String owner = tokenOfNewUser();
        long id = createSale(owner, "Bookshelf", 1200);

        int good = upload(owner, id, encode(scene(7, 1600, 1200, 0), "jpg"), "image/jpeg");
        await().atMost(Duration.ofSeconds(15)).until(() -> imageStatus(id, good).equals("READY"));
        String thumbKey = jdbc.queryForObject("SELECT thumb_key FROM listing_images WHERE listing_id = ? AND position = ?",
                String.class, id, good);
        assertThat(thumbKey).contains("/thumbs/").endsWith(".jpg");

        // Feed cards now use the small thumbnail
        JsonNode feed = read(mockMvc.perform(get("/api/v1/listings").param("ownerId", String.valueOf(userId(owner)))
                .header("Authorization", owner)).andReturn());
        String cover = feed.get("content").get(0).get("imageUrls").get(0).asString();
        assertThat(cover).contains("/thumbs/");
        HttpResponse<byte[]> thumb = http.send(HttpRequest.newBuilder(URI.create(cover)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        BufferedImage t = ImageIO.read(new java.io.ByteArrayInputStream(thumb.body()));
        assertThat(Math.max(t.getWidth(), t.getHeight())).isEqualTo(400);

        // A blank photo and a file that is not an image are rejected, deleted and the owner is told why
        BufferedImage blank = new BufferedImage(300, 300, BufferedImage.TYPE_INT_RGB);
        int blankPos = upload(owner, id, encode(blank, "png"), "image/png");
        int junkPos = upload(owner, id, "%PDF-1.7 not a photo".getBytes(), "image/png");
        await().atMost(Duration.ofSeconds(15)).until(() ->
                imageStatus(id, blankPos).equals("DELETED") && imageStatus(id, junkPos).equals("DELETED"));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(textsOfType(notifications(owner), "IMAGE_REJECTED"))
                        .anyMatch(s -> s.contains("blank")).anyMatch(s -> s.contains("not a readable")));

        // Rejected photos free their slots; the next upload goes after the last photo that is left
        JsonNode next = read(mockMvc.perform(post("/api/v1/listings/" + id + "/images/upload-url")
                .header("Authorization", owner).contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("contentType", "image/jpeg", "contentLength", 1000)))).andReturn());
        assertThat(next.get("position").asInt()).isEqualTo(good + 1);
    }

    @Test
    void lostAndFoundPostsWithTheSamePhotoMatchEvenWithDifferentWords() throws Exception {
        String loser = tokenOfNewUser();
        String finder = tokenOfNewUser();
        String place = "Hall" + System.nanoTime();
        // No shared words at all: text matching alone would never pair these
        long lost = createListing(loser, Map.of("type", "LOST_FOUND", "kind", "LOST", "title", "Lost my specs",
                "description", "Thin frame", "categoryId", 6, "locationText", place));
        long found = createListing(finder, Map.of("type", "LOST_FOUND", "kind", "FOUND", "title", "Found eyewear",
                "description", "On a desk", "categoryId", 6, "locationText", place));
        long unrelated = createListing(finder, Map.of("type", "LOST_FOUND", "kind", "FOUND", "title", "Found bottle",
                "description", "Steel", "categoryId", 6, "locationText", place));

        // Fixed scenes: these synthetic pictures are simple (6 shapes on a gradient), so with random seeds about
        // 3% of "same object" pairs drift past 8 bits and about 8% of unrelated pairs come within 12 bits.
        // 1019 vs its brighter, bigger JPEG copy: 0 bits apart; 5006 is 32 bits away from both.
        int seed = 1019;
        int otherSeed = 5006;
        // Same object, different phone: other size, brighter, JPEG vs PNG
        upload(loser, lost, encode(scene(seed, 800, 600, 0), "png"), "image/png");
        upload(finder, found, encode(scene(seed, 1280, 960, 20), "jpg"), "image/jpeg");
        upload(finder, unrelated, encode(scene(otherSeed, 800, 600, 0), "jpg"), "image/jpeg");

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            JsonNode matches = read(mockMvc.perform(get("/api/v1/listings/" + lost + "/matches")
                    .header("Authorization", loser)).andReturn());
            JsonNode ours = null;
            for (JsonNode m : matches) {
                assertThat(m.get("listing").get("id").asLong()).isNotEqualTo(unrelated);
                if (m.get("listing").get("id").asLong() == found) {
                    ours = m;
                }
            }
            assertThat(ours).isNotNull();
            assertThat(ours.get("reasons").toString()).contains("Photos look almost the same");
        });
    }

    @Test
    void perceptualHashIgnoresSizeAndBrightnessButNotContent() throws Exception {
        long a = PerceptualHash.dHash(scene(42, 800, 600, 0));
        long sameBigger = PerceptualHash.dHash(ImageIO.read(new java.io.ByteArrayInputStream(
                encode(scene(42, 1600, 1200, 25), "jpg"))));
        long other = PerceptualHash.dHash(scene(43, 800, 600, 0));
        assertThat(PerceptualHash.distance(a, sameBigger)).isLessThanOrEqualTo(6);
        assertThat(PerceptualHash.distance(a, other)).isGreaterThan(12);
        assertThat(ImageProcessor.thumbKeyFor("listings/5/abc.png")).isEqualTo("listings/5/thumbs/abc.jpg");
    }
}
