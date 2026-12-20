package com.campusx.media;

import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Only the S3 key is stored; the bytes live in S3 and never pass through this server. */
@Entity
@Table(name = "listing_images")
public class ListingImage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "listing_id", nullable = false)
    private Long listingId;

    @Column(name = "s3_key", nullable = false)
    private String s3Key;

    @Column(nullable = false)
    private int position;

    /** PENDING until ImageProcessor has checked the file, made a thumbnail and hashed it. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.PENDING;

    @Column(name = "thumb_key")
    private String thumbKey;

    /** 64-bit difference hash (see PerceptualHash); similar photos have hashes a few bits apart. */
    private Long dhash;

    @Column(name = "processed_at")
    private java.time.Instant processedAt;

    public enum Status { PENDING, READY, REJECTED }

    protected ListingImage() {
    }

    public ListingImage(Long listingId, String s3Key, int position) {
        this.listingId = listingId;
        this.s3Key = s3Key;
        this.position = position;
    }

    public Long getId() {
        return id;
    }

    public Long getListingId() {
        return listingId;
    }

    public String getS3Key() {
        return s3Key;
    }

    public int getPosition() {
        return position;
    }

    public void markReady(String thumbKey, long dhash, java.time.Instant at) {
        this.status = Status.READY;
        this.thumbKey = thumbKey;
        this.dhash = dhash;
        this.processedAt = at;
    }

    public Status getStatus() {
        return status;
    }

    public String getThumbKey() {
        return thumbKey;
    }

    public Long getDhash() {
        return dhash;
    }
}
