package com.campusx.media;

import com.campusx.common.ApiException;
import com.campusx.config.AsyncConfig;
import com.campusx.config.AwsProperties;
import com.campusx.listing.Listing;
import com.campusx.listing.ListingCache;
import com.campusx.listing.ListingRepository;
import com.campusx.listing.ListingStatus;
import com.campusx.events.ImageUploadedEvent;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;

import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

/**
 * Images via S3 pre-signed URLs:
 *  1. Client asks POST /listings/{id}/images/upload-url with the file's type and size.
 *  2. We check owner, count (max 3), type (JPEG/PNG) and size (max 2 MB), reserve a key, and sign a PUT URL.
 *     Content-Type and Content-Length are part of the signature, so S3 rejects a different type or size.
 *  3. Client PUTs the bytes straight to S3. Our server never handles file data (no memory or bandwidth cost).
 * The bucket is private; viewers get short-lived signed GET URLs in the listing detail.
 */
@Service
public class ImageService {

    private static final Map<String, String> EXTENSIONS = Map.of("image/jpeg", "jpg", "image/png", "png");

    private final ListingRepository listingRepository;
    private final ListingImageRepository imageRepository;
    private final S3Presigner presigner;
    private final AwsProperties aws;
    private final ImageProperties props;
    private final ListingCache cache;
    private final Executor executor;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public ImageService(ApplicationEventPublisher events, ListingRepository listingRepository, ListingImageRepository imageRepository,
                        S3Presigner presigner, AwsProperties aws, ImageProperties props, ListingCache cache,
                        @Qualifier(AsyncConfig.APP_EXECUTOR) Executor executor, Clock clock) {
        this.listingRepository = listingRepository;
        this.imageRepository = imageRepository;
        this.presigner = presigner;
        this.aws = aws;
        this.props = props;
        this.cache = cache;
        this.executor = executor;
        this.clock = clock;
        this.events = events;
    }

    @Transactional
    public UploadUrlResponse createUploadUrl(Long userId, Long listingId, UploadUrlRequest req) {
        Listing listing = listingRepository.findById(listingId)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + listingId + " not found"));
        if (!listing.isOwnedBy(userId)) {
            throw ApiException.forbidden("NOT_LISTING_OWNER", "Only the owner can add images");
        }
        if (listing.getStatus() == ListingStatus.CLOSED) {
            throw ApiException.conflict("LISTING_CLOSED", "A closed listing cannot get new images");
        }
        String extension = EXTENSIONS.get(req.contentType());
        if (extension == null) {
            throw ApiException.badRequest("UNSUPPORTED_IMAGE_TYPE", "Only image/jpeg and image/png are allowed");
        }
        if (req.contentLength() > props.maxBytes()) {
            throw ApiException.badRequest("IMAGE_TOO_LARGE", "Images can be at most " + props.maxBytes() / (1024 * 1024) + " MB");
        }
        long existing = imageRepository.countByListingId(listingId);
        if (existing >= props.maxPerListing()) {
            throw ApiException.badRequest("TOO_MANY_IMAGES", "A listing can have at most " + props.maxPerListing() + " images");
        }

        String key = "listings/" + listingId + "/" + UUID.randomUUID() + "." + extension;
        // After the last position, not at "count": a rejected photo leaves a gap.
        int position = imageRepository.maxPosition(listingId) + 1;
        // UNIQUE (listing_id, position) stops two parallel requests from both taking the last slot.
        imageRepository.saveAndFlush(new ListingImage(listingId, key, position));
        cache.evictAfterCommit(listingId);

        PresignedPutObjectRequest signed = presigner.presignPutObject(p -> p
                .signatureDuration(props.uploadUrlTtl())
                .putObjectRequest(o -> o.bucket(aws.s3Bucket()).key(key)
                        .contentType(req.contentType())
                        .contentLength(req.contentLength())));
        return new UploadUrlResponse(signed.url().toString(), key, position, clock.instant().plus(props.uploadUrlTtl()),
                Map.of("Content-Type", req.contentType(), "Content-Length", String.valueOf(req.contentLength())));
    }

    /**
     * Signs a GET URL for each image in parallel on the bounded app executor, then waits for all of them
     * with CompletableFuture.allOf. Signing is local CPU work, so this is mainly a demonstration of the
     * fan-out pattern you would use for slow, independent I/O calls (e.g. fetching from several services).
     */
    public List<String> viewUrls(Long listingId) {
        List<CompletableFuture<String>> futures = imageRepository.findByListingIdOrderByPosition(listingId).stream()
                .filter(image -> image.getStatus() != ListingImage.Status.REJECTED)
                .map(image -> CompletableFuture.supplyAsync(() -> signGet(image.getS3Key()), executor))
                .toList();
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        return futures.stream().map(CompletableFuture::join).toList();
    }

    /**
     * listingId -> signed URL of its cover photo, for search result cards (one SQL query per page).
     * The cover is the first photo; its small thumbnail is used once the image worker has made it.
     */
    public Map<Long, String> coverUrls(Collection<Long> listingIds) {
        if (listingIds.isEmpty()) {
            return Map.of();
        }
        return imageRepository.findByListingIdIn(listingIds).stream()
                .filter(image -> image.getStatus() != ListingImage.Status.REJECTED)
                .collect(Collectors.toMap(ListingImage::getListingId, image -> image,
                        (a, b) -> a.getPosition() <= b.getPosition() ? a : b))
                .entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> signGet(
                        e.getValue().getThumbKey() != null ? e.getValue().getThumbKey() : e.getValue().getS3Key())));
    }

    /**
     * The client calls this after its PUT to S3 succeeded. We queue the photo for the image worker
     * (thumbnail, content check, perceptual hash) through the outbox; the request returns at once.
     */
    @Transactional
    public void confirmUpload(Long userId, Long listingId, int position) {
        Listing listing = listingRepository.findById(listingId)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + listingId + " not found"));
        if (!listing.isOwnedBy(userId)) {
            throw ApiException.forbidden("NOT_LISTING_OWNER", "Only the owner can add images");
        }
        ListingImage image = imageRepository.findByListingIdAndPosition(listingId, position)
                .orElseThrow(() -> ApiException.notFound("IMAGE_NOT_FOUND", "No image at position " + position));
        if (image.getStatus() == ListingImage.Status.PENDING) {
            events.publishEvent(new ImageUploadedEvent(UUID.randomUUID().toString(), listingId, image.getId(),
                    image.getS3Key(), clock.instant()));
        }
    }

    String signGet(String key) {
        return presigner.presignGetObject(p -> p
                        .signatureDuration(props.viewUrlTtl())
                        .getObjectRequest(o -> o.bucket(aws.s3Bucket()).key(key)))
                .url().toString();
    }
}
