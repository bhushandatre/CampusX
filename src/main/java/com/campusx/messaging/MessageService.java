package com.campusx.messaging;

import com.campusx.common.ApiException;
import com.campusx.common.CursorPage;
import com.campusx.events.MessageSentEvent;
import com.campusx.listing.Listing;
import com.campusx.listing.ListingRepository;
import com.campusx.user.User;
import com.campusx.user.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

@Service
public class MessageService {

    private final MessageRepository messageRepository;
    private final ListingRepository listingRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public MessageService(MessageRepository messageRepository, ListingRepository listingRepository,
                          UserRepository userRepository, ApplicationEventPublisher events, Clock clock) {
        this.messageRepository = messageRepository;
        this.listingRepository = listingRepository;
        this.userRepository = userRepository;
        this.events = events;
        this.clock = clock;
    }

    public MessageResponse send(long senderId, long listingId, SendMessageRequest req) {
        Listing listing = listingRepository.findById(listingId)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + listingId + " not found"));
        long ownerId = listing.getOwner().getId();
        long recipientId;
        if (senderId == ownerId) {
            if (req.recipientId() == null || req.recipientId() == ownerId) {
                throw ApiException.badRequest("RECIPIENT_REQUIRED", "The owner must say which user to reply to");
            }
            if (!userRepository.existsById(req.recipientId())) {
                throw ApiException.notFound("USER_NOT_FOUND", "Recipient not found");
            }
            recipientId = req.recipientId();
        } else {
            if (req.recipientId() != null && req.recipientId() != ownerId) {
                throw ApiException.forbidden("NOT_A_PARTICIPANT", "You can only message the listing owner");
            }
            recipientId = ownerId;
        }

        ConversationId conversation = ConversationId.of(listingId, senderId, recipientId);
        // ISO-8601 strings sort in time order; the random suffix keeps keys unique within one millisecond.
        String sentAt = clock.instant().toString() + "#" + HexFormat.of().toHexDigits(ThreadLocalRandom.current().nextInt());
        String body = req.body().trim();
        messageRepository.save(conversation, sentAt, senderId, body);

        String preview = body.length() > 50 ? body.substring(0, 50) + "..." : body;
        events.publishEvent(new MessageSentEvent(UUID.randomUUID().toString(), conversation.toString(), listingId,
                senderId, recipientId, preview, clock.instant()));
        return new MessageResponse(conversation.toString(), sentAt, senderId, body);
    }

    public CursorPage<MessageResponse> messages(long userId, String conversationId, String cursor, int limit) {
        ConversationId conversation = ConversationId.parse(conversationId);
        if (!conversation.hasParticipant(userId)) {
            throw ApiException.forbidden("NOT_A_PARTICIPANT", "Only the two participants can read this conversation");
        }
        return messageRepository.findMessages(conversation, cursor, limit);
    }

    /** Two batched MySQL lookups (WHERE id IN (...)) add names and titles; no query per conversation. */
    public List<ConversationResponse> conversations(long userId) {
        List<ConversationResponse> raw = messageRepository.findConversations(userId);
        Map<Long, String> names = userRepository.findAllById(raw.stream().map(ConversationResponse::otherUserId).toList())
                .stream().collect(Collectors.toMap(User::getId, User::getName));
        Map<Long, String> titles = listingRepository.findAllById(raw.stream().map(ConversationResponse::listingId).toList())
                .stream().collect(Collectors.toMap(Listing::getId, Listing::getTitle));
        return raw.stream()
                .map(c -> new ConversationResponse(c.conversationId(), c.listingId(), titles.get(c.listingId()),
                        c.otherUserId(), names.get(c.otherUserId()), c.lastMessageAt(), c.lastMessagePreview()))
                .toList();
    }
}
