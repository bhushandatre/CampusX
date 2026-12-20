package com.campusx.moderation;

import com.campusx.auth.RefreshTokenRepository;
import com.campusx.common.ApiException;
import com.campusx.listing.Listing;
import com.campusx.listing.ListingCache;
import com.campusx.listing.ListingRepository;
import com.campusx.moderation.ModerationDtos.Action;
import com.campusx.moderation.ModerationDtos.ModerationCase;
import com.campusx.moderation.ModerationDtos.ReportItem;
import com.campusx.user.User;
import com.campusx.user.UserRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Students report posts; moderators (role ADMIN) review them.
 * Community safety net: once AUTO_HIDE_AT different people report a post it is hidden immediately,
 * so a scam does not stay up overnight waiting for a moderator. The moderator then dismisses (post comes
 * back), removes it, or removes it and bans the owner.
 */
@Service
public class ModerationService {

    static final int AUTO_HIDE_AT = 3;

    private final ReportRepository reports;
    private final ListingRepository listings;
    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final ListingCache cache;
    private final MeterRegistry meters;
    private final AuditLog audit;

    public ModerationService(ReportRepository reports, ListingRepository listings, UserRepository users,
                             RefreshTokenRepository refreshTokens, ListingCache cache, MeterRegistry meters,
                             AuditLog audit) {
        this.audit = audit;
        this.reports = reports;
        this.listings = listings;
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.cache = cache;
        this.meters = meters;
    }

    @Transactional
    public void report(Long userId, Long listingId, ReportReason reason, String details) {
        Listing listing = listings.findWithDetailsById(listingId)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + listingId + " not found"));
        if (listing.isOwnedBy(userId)) {
            throw ApiException.badRequest("OWN_LISTING", "You cannot report your own listing");
        }
        if (reports.existsByListingIdAndReporterId(listingId, userId)) {
            throw alreadyReported();
        }
        String cleaned = details == null || details.isBlank() ? null : details.trim();
        try {
            reports.saveAndFlush(new Report(listing, users.getReferenceById(userId), reason, cleaned));
        } catch (DataIntegrityViolationException ex) {
            throw alreadyReported();
        }
        meters.counter("campusx.reports.created", "reason", reason.name()).increment();
        if (!listing.isHidden() && reports.countByListingIdAndStatus(listingId, ReportStatus.OPEN) >= AUTO_HIDE_AT) {
            listing.hide();
            cache.evictAfterCommit(listingId);
        }
    }

    /** Open reports grouped by listing, oldest first: the moderation queue. */
    @Transactional(readOnly = true)
    public List<ModerationCase> openCases() {
        Map<Long, List<Report>> byListing = new LinkedHashMap<>();
        for (Report r : reports.findByStatusOrderByCreatedAtAsc(ReportStatus.OPEN)) {
            byListing.computeIfAbsent(r.getListing().getId(), k -> new java.util.ArrayList<>()).add(r);
        }
        return byListing.values().stream().map(rs -> {
            Listing l = rs.getFirst().getListing();
            User owner = l.getOwner();
            return new ModerationCase(l.getId(), l.getTitle(), l.getDescription(), l.getStatus(), l.isHidden(),
                    owner.getId(), owner.getName(), owner.isBanned(),
                    rs.stream().map(r -> new ReportItem(r.getId(), r.getReporter().getName(), r.getReason(),
                            r.getDetails(), r.getCreatedAt())).toList());
        }).toList();
    }

    @Transactional
    public void moderate(Long adminId, Long listingId, Action action, String note) {
        Listing listing = listings.findWithDetailsById(listingId)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + listingId + " not found"));
        ReportStatus outcome = action == Action.DISMISS ? ReportStatus.DISMISSED : ReportStatus.ACTIONED;
        List<Report> open = reports.findByListingIdAndStatus(listingId, ReportStatus.OPEN);
        open.forEach(r -> r.resolve(outcome, adminId));
        String details = "\"" + listing.getTitle() + "\", " + open.size() + " open report(s)"
                + (note == null || note.isBlank() ? "" : ". Note: " + note.trim());
        switch (action) {
            case DISMISS -> {
                listing.unhide();
                audit.record(adminId, "DISMISS_REPORTS", "LISTING", listingId, details);
            }
            case REMOVE -> {
                listing.remove();
                audit.record(adminId, "REMOVE_LISTING", "LISTING", listingId, details);
            }
            case BAN_OWNER -> {
                User owner = listing.getOwner();
                if (owner.getId().equals(adminId)) {
                    throw ApiException.badRequest("CANNOT_BAN_SELF", "You cannot ban yourself");
                }
                listing.remove();
                owner.ban();
                refreshTokens.revokeAllForUser(owner.getId());   // access tokens die within 15 minutes
                audit.record(adminId, "REMOVE_LISTING", "LISTING", listingId, details);
                audit.record(adminId, "BAN_USER", "USER", owner.getId(),
                        owner.getName() + " (" + owner.getEmail() + "), for listing " + listingId);
            }
        }
        cache.evictAfterCommit(listingId);
        meters.counter("campusx.moderation.actions", "action", action.name()).increment();
    }

    @Transactional(readOnly = true)
    public List<AuditLog.Entry> auditTrail(Long before, int limit) {
        return audit.recent(before, limit);
    }

    private static ApiException alreadyReported() {
        return ApiException.conflict("ALREADY_REPORTED", "You already reported this listing");
    }
}
