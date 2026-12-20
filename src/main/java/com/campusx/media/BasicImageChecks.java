package com.campusx.media;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;

/**
 * Default moderator for local runs and when Rekognition is not enabled: it only rejects photos that are
 * useless on a listing (tiny, or a single flat colour such as a black lens-cap shot). It does NOT detect
 * explicit content; production turns on RekognitionImageModerator for that.
 */
@Component
@ConditionalOnProperty(name = "campusx.images.moderation", havingValue = "basic", matchIfMissing = true)
public class BasicImageChecks implements ImageModerator {

    static final int MIN_SIDE = 64;

    @Override
    public Verdict check(byte[] bytes, BufferedImage image) {
        if (image.getWidth() < MIN_SIDE || image.getHeight() < MIN_SIDE) {
            return Verdict.reject("Photo is too small (at least " + MIN_SIDE + " x " + MIN_SIDE + " pixels)");
        }
        double[][] grid = PerceptualHash.grey(image, 16, 16);
        double min = Double.MAX_VALUE;
        double max = -1;
        for (double[] row : grid) {
            for (double v : row) {
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
        }
        if (max - min < 4) {
            return Verdict.reject("Photo is blank (one flat colour)");
        }
        return Verdict.ok();
    }
}
