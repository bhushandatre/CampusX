package com.campusx.media;

import com.campusx.config.AwsProperties;
import com.campusx.events.ImageUploadedEvent;
import com.campusx.events.Topics;
import com.campusx.listing.Listing;
import com.campusx.listing.ListingCache;
import com.campusx.listing.ListingRepository;
import com.campusx.matching.MatchingService;
import com.campusx.notification.NotificationService;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;

/**
 * The image worker (Kafka group campusx-images). For each uploaded photo:
 *  1. download it from S3 and decode it (a renamed PDF or a broken file is rejected here);
 *  2. run the content check (ImageModerator);
 *  3. write a 400 px JPEG thumbnail next to it in S3, used for feed cards (about 30 KB instead of up to 2 MB);
 *  4. store a perceptual hash and re-run lost/found matching with photo similarity.
 *
 * Slow I/O (S3, decoding) happens outside any DB transaction; only the final row update is transactional.
 * Idempotent: a replayed event finds the image no longer PENDING and does nothing.
 */
@Component
public class ImageProcessor {

    private static final Logger log = LoggerFactory.getLogger(ImageProcessor.class);
    static final int THUMB_SIDE = 400;

    private final ListingImageRepository images;
    private final ListingRepository listings;
    private final S3Client s3;
    private final AwsProperties aws;
    private final ImageModerator moderator;
    private final MatchingService matching;
    private final NotificationService notifications;
    private final ListingCache cache;
    private final TransactionTemplate tx;
    private final JsonMapper jsonMapper;
    private final MeterRegistry meters;
    private final Clock clock;

    public ImageProcessor(ListingImageRepository images, ListingRepository listings, S3Client s3, AwsProperties aws,
                          ImageModerator moderator, MatchingService matching, NotificationService notifications,
                          ListingCache cache, TransactionTemplate tx, JsonMapper jsonMapper, MeterRegistry meters,
                          Clock clock) {
        this.images = images;
        this.listings = listings;
        this.s3 = s3;
        this.aws = aws;
        this.moderator = moderator;
        this.matching = matching;
        this.notifications = notifications;
        this.cache = cache;
        this.tx = tx;
        this.jsonMapper = jsonMapper;
        this.meters = meters;
        this.clock = clock;
    }

    @KafkaListener(topics = Topics.IMAGE_UPLOADED, groupId = "campusx-images")
    public void onImageUploaded(ConsumerRecord<String, String> record) {
        process(jsonMapper.readValue(record.value(), ImageUploadedEvent.class));
    }

    public void process(ImageUploadedEvent event) {
        ListingImage image = images.findById(event.imageId()).orElse(null);
        if (image == null || image.getStatus() != ListingImage.Status.PENDING) {
            return;
        }
        byte[] bytes = s3.getObjectAsBytes(r -> r.bucket(aws.s3Bucket()).key(image.getS3Key())).asByteArray();
        BufferedImage decoded = decode(bytes);
        ImageModerator.Verdict verdict = decoded == null
                ? ImageModerator.Verdict.reject("File is not a readable JPEG or PNG photo")
                : moderator.check(bytes, decoded);
        if (!verdict.allowed()) {
            reject(event, image, verdict.reason());
            return;
        }
        String thumbKey = thumbKeyFor(image.getS3Key());
        s3.putObject(r -> r.bucket(aws.s3Bucket()).key(thumbKey).contentType("image/jpeg"),
                RequestBody.fromBytes(thumbnail(decoded)));
        long hash = PerceptualHash.dHash(decoded);
        tx.executeWithoutResult(status -> images.findById(image.getId()).ifPresent(fresh -> {
            fresh.markReady(thumbKey, hash, clock.instant());
            cache.evictAfterCommit(event.listingId());
        }));
        meters.counter("campusx.images.processed", "result", "ready").increment();
        matching.onPhotoReady(event.listingId(), event.eventId(), event.occurredAt());
    }

    private void reject(ImageUploadedEvent event, ListingImage image, String reason) {
        log.info("Image {} of listing {} rejected: {}", image.getId(), event.listingId(), reason);
        s3.deleteObject(r -> r.bucket(aws.s3Bucket()).key(image.getS3Key()));
        Long ownerId = tx.execute(status -> {
            images.deleteById(image.getId());
            cache.evictAfterCommit(event.listingId());
            return listings.findById(event.listingId()).map(Listing::getOwner).map(o -> o.getId()).orElse(null);
        });
        if (ownerId != null) {
            notifications.onImageRejected(ownerId, event.listingId(), event.eventId(), event.occurredAt(), reason);
        }
        meters.counter("campusx.images.processed", "result", "rejected").increment();
    }

    static String thumbKeyFor(String key) {
        int slash = key.lastIndexOf('/');
        int dot = key.lastIndexOf('.');
        String name = key.substring(slash + 1, dot > slash ? dot : key.length());
        return key.substring(0, slash + 1) + "thumbs/" + name + ".jpg";
    }

    static BufferedImage decode(byte[] bytes) {
        try {
            return ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    /** Longest side 400 px, white background (PNG transparency), JPEG quality 0.8. */
    static byte[] thumbnail(BufferedImage source) {
        double scale = Math.min(1.0, (double) THUMB_SIDE / Math.max(source.getWidth(), source.getHeight()));
        int w = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(source.getHeight() * scale));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, w, h);
            g.drawImage(source, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(buffer)) {
            writer.setOutput(stream);
            ImageWriteParam params = writer.getDefaultWriteParam();
            params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            params.setCompressionQuality(0.8f);
            writer.write(null, new IIOImage(out, null, null), params);
        } catch (IOException ex) {
            throw new IllegalStateException("Could not encode thumbnail", ex);
        } finally {
            writer.dispose();
        }
        return buffer.toByteArray();
    }
}
