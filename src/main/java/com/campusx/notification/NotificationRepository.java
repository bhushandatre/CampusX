package com.campusx.notification;

import com.campusx.common.CursorPage;
import com.campusx.common.Cursors;
import com.campusx.config.AwsProperties;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;

import java.util.HashMap;
import java.util.Map;

/**
 * Table campusx_notifications: partition key userId, sort key createdAt.
 * "My notifications, newest first" is one Query on one partition, already sorted by the sort key.
 *
 * createdAt = <event time ISO-8601>_<eventId>. Because it is derived from the Kafka event, a redelivered
 * event produces the same key, and the conditional put below refuses to write it twice (idempotent consumer).
 */
@Repository
public class NotificationRepository {

    private final DynamoDbClient dynamo;
    private final String table;

    public NotificationRepository(DynamoDbClient dynamo, AwsProperties props) {
        this.dynamo = dynamo;
        this.table = props.notificationsTable();
    }

    /** @return true if stored, false if this notification already existed (duplicate event). */
    public boolean putIfAbsent(Long userId, String createdAt, NotificationType type, Long listingId, String text) {
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("userId", s(String.valueOf(userId)));
        item.put("createdAt", s(createdAt));
        item.put("type", s(type.name()));
        item.put("listingId", AttributeValue.fromN(String.valueOf(listingId)));
        item.put("text", s(text));
        item.put("read", AttributeValue.fromBool(false));
        try {
            dynamo.putItem(b -> b.tableName(table).item(item).conditionExpression("attribute_not_exists(createdAt)"));
            return true;
        } catch (ConditionalCheckFailedException duplicate) {
            return false;
        }
    }

    public CursorPage<NotificationResponse> findByUser(Long userId, String cursor, int limit) {
        String userKey = String.valueOf(userId);
        String after = Cursors.decode(cursor);
        QueryResponse response = dynamo.query(b -> {
            b.tableName(table)
                    .keyConditionExpression("userId = :u")
                    .expressionAttributeValues(Map.of(":u", s(userKey)))
                    .scanIndexForward(false)   // newest first
                    .limit(limit);
            if (after != null) {
                b.exclusiveStartKey(Map.of("userId", s(userKey), "createdAt", s(after)));
            }
        });
        var items = response.items().stream().map(NotificationRepository::toResponse).toList();
        String next = response.hasLastEvaluatedKey() && !response.lastEvaluatedKey().isEmpty()
                ? Cursors.encode(response.lastEvaluatedKey().get("createdAt").s()) : null;
        return new CursorPage<>(items, next);
    }

    /** @return false if no such notification exists for this user. */
    public boolean markRead(Long userId, String createdAt) {
        try {
            dynamo.updateItem(b -> b.tableName(table)
                    .key(Map.of("userId", s(String.valueOf(userId)), "createdAt", s(createdAt)))
                    .updateExpression("SET #r = :true")
                    .conditionExpression("attribute_exists(createdAt)")
                    .expressionAttributeNames(Map.of("#r", "read"))   // "read" is a reserved word
                    .expressionAttributeValues(Map.of(":true", AttributeValue.fromBool(true))));
            return true;
        } catch (ConditionalCheckFailedException missing) {
            return false;
        }
    }

    private static NotificationResponse toResponse(Map<String, AttributeValue> item) {
        return new NotificationResponse(
                item.get("createdAt").s(),
                NotificationType.valueOf(item.get("type").s()),
                Long.valueOf(item.get("listingId").n()),
                item.get("text").s(),
                item.get("read").bool());
    }

    private static AttributeValue s(String value) {
        return AttributeValue.fromS(value);
    }
}
