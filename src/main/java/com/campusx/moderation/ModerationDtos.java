package com.campusx.moderation;

import com.campusx.listing.ListingStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** Request and response shapes for reporting and moderation. */
public final class ModerationDtos {

    private ModerationDtos() {
    }

    public record ReportRequest(@NotNull ReportReason reason, @Size(max = 500) String details) {
    }

    public enum Action { DISMISS, REMOVE, BAN_OWNER }

    public record ModerateRequest(@NotNull Action action, @Size(max = 300) String note) {
    }

    public record ReportItem(Long reportId, String reporterName, ReportReason reason, String details,
                             Instant createdAt) {
    }

    /** One reported listing with all its open reports: what a moderator reviews. */
    public record ModerationCase(Long listingId, String title, String description, ListingStatus listingStatus,
                                 boolean hidden, Long ownerId, String ownerName, boolean ownerBanned,
                                 List<ReportItem> reports) {
    }
}
