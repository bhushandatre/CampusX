package com.campusx.media;

import jakarta.persistence.Column;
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
}
