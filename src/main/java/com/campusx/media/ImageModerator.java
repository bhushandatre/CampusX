package com.campusx.media;

import java.awt.image.BufferedImage;

/**
 * Decides whether an uploaded photo may be shown. Implementations:
 *  - BasicImageChecks (default): sanity checks only, no content understanding.
 *  - RekognitionImageModerator (campusx.images.moderation=rekognition): Amazon Rekognition
 *    DetectModerationLabels, which flags nudity, violence, hate symbols and similar.
 */
public interface ImageModerator {

    record Verdict(boolean allowed, String reason) {
        public static Verdict ok() {
            return new Verdict(true, null);
        }

        public static Verdict reject(String reason) {
            return new Verdict(false, reason);
        }
    }

    Verdict check(byte[] bytes, BufferedImage decoded);
}
