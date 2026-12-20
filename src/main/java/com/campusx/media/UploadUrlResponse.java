package com.campusx.media;

import java.time.Instant;
import java.util.Map;

/** The client must PUT the file to uploadUrl with exactly these headers, before expiresAt. */
public record UploadUrlResponse(String uploadUrl, String s3Key, int position, Instant expiresAt,
                                Map<String, String> requiredHeaders) {
}
