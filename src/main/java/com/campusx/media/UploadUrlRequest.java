package com.campusx.media;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

public record UploadUrlRequest(@NotBlank String contentType, @Positive long contentLength) {
}
