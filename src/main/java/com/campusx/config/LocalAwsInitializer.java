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
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.model.CORSRule;

/**
 * Creates the DynamoDB tables and the S3 bucket at startup in dev and tests (campusx.aws.create-tables=true),
 * against DynamoDB Local and LocalStack. In production they are created once by deploy/aws/setup-aws.sh,
 * and the app's IAM role is not allowed to create them.
 */
@Component
@ConditionalOnProperty(name = "campusx.aws.create-tables", havingValue = "true")
public class LocalAwsInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LocalAwsInitializer.class);

    private final DynamoDbClient dynamo;
    private final S3Client s3;
    private final AwsProperties props;

    public LocalAwsInitializer(DynamoDbClient dynamo, S3Client s3, AwsProperties props) {
        this.dynamo = dynamo;
        this.s3 = s3;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        createIfMissing(props.messagesTable(), "conversationId", "sentAt");
        createIfMissing(props.conversationsTable(), "userId", "conversationId");
        createIfMissing(props.notificationsTable(), "userId", "createdAt");
        createBucketIfMissing();
    }

    private void createBucketIfMissing() {
        try {
            s3.createBucket(b -> b.bucket(props.s3Bucket()));
            log.info("Created S3 bucket {}", props.s3Bucket());
        } catch (BucketAlreadyOwnedByYouException alreadyExists) {
            log.debug("S3 bucket {} already exists", props.s3Bucket());
        } catch (RuntimeException ex) {
            log.warn("Could not create S3 bucket {} (is LocalStack running?): {}", props.s3Bucket(), ex.getMessage());
            return;
        }
        // Browsers PUT straight to S3 with the pre-signed URL, so the bucket must allow cross-origin PUT.
        s3.putBucketCors(b -> b.bucket(props.s3Bucket()).corsConfiguration(c -> c.corsRules(CORSRule.builder()
                .allowedMethods("PUT", "GET").allowedOrigins("*").allowedHeaders("*").maxAgeSeconds(3000).build())));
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
