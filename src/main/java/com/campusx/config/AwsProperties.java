package com.campusx.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "campusx.aws")
public record AwsProperties(
        String region,
        String dynamodbEndpoint,
        String s3Endpoint,
        String s3PublicEndpoint,
        String accessKey,
        String secretKey,
        boolean createTables,
        String messagesTable,
        String conversationsTable,
        String notificationsTable,
        String s3Bucket) {
}
