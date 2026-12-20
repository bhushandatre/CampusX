package com.campusx.media;

import com.campusx.auth.AuthUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Images")
public class ImageController {

    private final ImageService imageService;

    public ImageController(ImageService imageService) {
        this.imageService = imageService;
    }

    @PostMapping("/api/v1/listings/{id}/images/upload-url")
    public UploadUrlResponse uploadUrl(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                                       @Valid @RequestBody UploadUrlRequest request) {
        return imageService.createUploadUrl(user.id(), id, request);
    }
}
