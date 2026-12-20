package com.campusx.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.ResourceInUseException;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;

/**
 * Creates the DynamoDB tables at startup in dev and tests (campusx.aws.create-tables=true).
 * In production the tables are created once by deploy/aws/create-dynamodb-tables.sh, and the app's
 * IAM role is not allowed to create tables.
 */
@Component
@ConditionalOnProperty(name = "campusx.aws.create-tables", havingValue = "true")
public class DynamoTableInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DynamoTableInitializer.class);

    private final DynamoDbClient dynamo;
    private final AwsProperties props;

    public DynamoTableInitializer(DynamoDbClient dynamo, AwsProperties props) {
        this.dynamo = dynamo;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        createIfMissing(props.messagesTable(), "conversationId", "sentAt");
        createIfMissing(props.conversationsTable(), "userId", "conversationId");
        createIfMissing(props.notificationsTable(), "userId", "createdAt");
    }

    private void createIfMissing(String table, String partitionKey, String sortKey) {
        try {
            dynamo.createTable(b -> b.tableName(table)
                    .billingMode(BillingMode.PAY_PER_REQUEST)   // on-demand: pay per request, no capacity planning
                    .attributeDefinitions(
                            AttributeDefinition.builder().attributeName(partitionKey).attributeType(ScalarAttributeType.S).build(),
                            AttributeDefinition.builder().attributeName(sortKey).attributeType(ScalarAttributeType.S).build())
                    .keySchema(
                            KeySchemaElement.builder().attributeName(partitionKey).keyType(KeyType.HASH).build(),
                            KeySchemaElement.builder().attributeName(sortKey).keyType(KeyType.RANGE).build()));
            log.info("Created DynamoDB table {}", table);
        } catch (ResourceInUseException alreadyExists) {
            log.debug("DynamoDB table {} already exists", table);
        }
    }
}
