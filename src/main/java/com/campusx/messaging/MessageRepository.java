package com.campusx.messaging;

import com.campusx.common.CursorPage;
import com.campusx.common.Cursors;
import com.campusx.config.AwsProperties;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Two DynamoDB tables:
 *
 * campusx_messages      PK conversationId, SK sentAt (ISO time + random suffix so two messages in the
 *                       same millisecond never collide). "Messages of a conversation in time order" is one
 *                       Query on one partition.
 * campusx_conversations PK userId, SK conversationId. One row per participant, updated on each message,
 *                       so "my conversations" is also one Query. (The spec lists two tables; a per-user
 *                       index is needed for GET /conversations, because the messages table can only be
 *                       read by conversationId. A GSI cannot index "either participant" in one key.)
 */
@Repository
public class MessageRepository {

    private final DynamoDbClient dynamo;
    private final String messagesTable;
    private final String conversationsTable;

    public MessageRepository(DynamoDbClient dynamo, AwsProperties props) {
        this.dynamo = dynamo;
        this.messagesTable = props.messagesTable();
        this.conversationsTable = props.conversationsTable();
    }

    public void save(ConversationId conversation, String sentAt, long senderId, String body) {
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("conversationId", s(conversation.toString()));
        item.put("sentAt", s(sentAt));
        item.put("senderId", AttributeValue.fromN(String.valueOf(senderId)));
        item.put("body", s(body));
        dynamo.putItem(b -> b.tableName(messagesTable).item(item));

        String preview = body.length() > 80 ? body.substring(0, 80) + "..." : body;
        upsertConversation(conversation.userA(), conversation, sentAt, preview);
        upsertConversation(conversation.userB(), conversation, sentAt, preview);
    }

    private void upsertConversation(long userId, ConversationId conversation, String sentAt, String preview) {
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("userId", s(String.valueOf(userId)));
        item.put("conversationId", s(conversation.toString()));
        item.put("listingId", AttributeValue.fromN(String.valueOf(conversation.listingId())));
        item.put("otherUserId", AttributeValue.fromN(String.valueOf(conversation.otherThan(userId))));
        item.put("lastMessageAt", s(sentAt));
        item.put("lastMessagePreview", s(preview));
        dynamo.putItem(b -> b.tableName(conversationsTable).item(item));
    }

    /** Newest first; nextCursor pages back to older messages. */
    public CursorPage<MessageResponse> findMessages(ConversationId conversation, String cursor, int limit) {
        String id = conversation.toString();
        String before = Cursors.decode(cursor);
        QueryResponse response = dynamo.query(b -> {
            b.tableName(messagesTable)
                    .keyConditionExpression("conversationId = :c")
                    .expressionAttributeValues(Map.of(":c", s(id)))
                    .scanIndexForward(false)
                    .limit(limit);
            if (before != null) {
                b.exclusiveStartKey(Map.of("conversationId", s(id), "sentAt", s(before)));
            }
        });
        List<MessageResponse> items = response.items().stream()
                .map(i -> new MessageResponse(id, i.get("sentAt").s(), Long.valueOf(i.get("senderId").n()), i.get("body").s()))
                .toList();
        String next = response.hasLastEvaluatedKey() && !response.lastEvaluatedKey().isEmpty()
                ? Cursors.encode(response.lastEvaluatedKey().get("sentAt").s()) : null;
        return new CursorPage<>(items, next);
    }

    public List<ConversationResponse> findConversations(long userId) {
        QueryResponse response = dynamo.query(b -> b.tableName(conversationsTable)
                .keyConditionExpression("userId = :u")
                .expressionAttributeValues(Map.of(":u", s(String.valueOf(userId)))));
        return response.items().stream()
                .map(i -> new ConversationResponse(i.get("conversationId").s(), Long.valueOf(i.get("listingId").n()),
                        null, Long.valueOf(i.get("otherUserId").n()), null, i.get("lastMessageAt").s(),
                        i.get("lastMessagePreview").s()))
                .sorted(Comparator.comparing(ConversationResponse::lastMessageAt).reversed())
                .toList();
    }

    private static AttributeValue s(String value) {
        return AttributeValue.fromS(value);
    }
}
