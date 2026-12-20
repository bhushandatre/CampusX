package com.campusx.media;

import com.campusx.config.AwsProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.rekognition.RekognitionClient;
import software.amazon.awssdk.services.rekognition.model.ModerationLabel;

import java.awt.image.BufferedImage;
import java.util.Set;

/**
 * Production content check with Amazon Rekognition (Free Tier: 5,000 images a month for 12 months, then about
 * $1 per 1,000). Labels at 80%+ confidence in these top-level groups reject the photo. The EC2 role needs
 * rekognition:DetectModerationLabels. Enable with IMAGE_MODERATION=rekognition.
 */
@Component
@ConditionalOnProperty(name = "campusx.images.moderation", havingValue = "rekognition")
public class RekognitionImageModerator implements ImageModerator, AutoCloseable {

    static final Set<String> BLOCKED = Set.of("Explicit", "Explicit Nudity", "Non-Explicit Nudity of Intimate parts and Kissing",
            "Violence", "Visually Disturbing", "Hate Symbols");

    private final RekognitionClient client;

    public RekognitionImageModerator(AwsProperties aws) {
        this.client = RekognitionClient.builder().region(Region.of(aws.region())).build();
    }

    @Override
    public Verdict check(byte[] bytes, BufferedImage decoded) {
        var labels = client.detectModerationLabels(r -> r.image(i -> i.bytes(SdkBytes.fromByteArray(bytes)))
                .minConfidence(80f)).moderationLabels();
        for (ModerationLabel label : labels) {
            if (BLOCKED.contains(label.name()) || BLOCKED.contains(label.parentName())) {
                return Verdict.reject("Photo was flagged: " + label.name());
            }
        }
        return Verdict.ok();
    }

    @Override
    public void close() {
        client.close();
    }
}
