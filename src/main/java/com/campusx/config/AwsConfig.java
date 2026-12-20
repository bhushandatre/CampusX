package com.campusx.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;

/**
 * AWS SDK v2 clients.
 *
 * Credentials: locally we pass dummy keys to DynamoDB Local / LocalStack. In production no keys are
 * configured, so DefaultCredentialsProvider finds the EC2 instance's IAM role through the instance
 * metadata service. Short-lived role credentials rotate automatically and never sit in code or env files.
 */
@Configuration
public class AwsConfig {

    @Bean
    public AwsCredentialsProvider awsCredentialsProvider(AwsProperties props) {
        if (hasText(props.accessKey()) && hasText(props.secretKey())) {
            return StaticCredentialsProvider.create(AwsBasicCredentials.create(props.accessKey(), props.secretKey()));
        }
        return DefaultCredentialsProvider.builder().build();
    }

    @Bean(destroyMethod = "close")
    public DynamoDbClient dynamoDbClient(AwsProperties props, AwsCredentialsProvider credentials) {
        var builder = DynamoDbClient.builder()
                .region(Region.of(props.region()))
                .credentialsProvider(credentials);
        if (hasText(props.dynamodbEndpoint())) {
            builder.endpointOverride(URI.create(props.dynamodbEndpoint()));
        }
        return builder.build();
    }

    @Bean(destroyMethod = "close")
    public S3Client s3Client(AwsProperties props, AwsCredentialsProvider credentials) {
        var builder = S3Client.builder()
                .region(Region.of(props.region()))
                .credentialsProvider(credentials);
        if (hasText(props.s3Endpoint())) {
            // Emulators serve buckets at http://host/bucket/key (path style), not bucket.host
            builder.endpointOverride(URI.create(props.s3Endpoint())).forcePathStyle(true);
        }
        return builder.build();
    }

    /**
     * Signs URLs locally with the credentials; it makes no network call. The URL must use the host the
     * CLIENT can reach: inside Docker the app talks to http://localstack:4566, but a browser needs
     * http://localhost:4566, hence the separate public endpoint.
     */
    @Bean(destroyMethod = "close")
    public S3Presigner s3Presigner(AwsProperties props, AwsCredentialsProvider credentials) {
        var builder = S3Presigner.builder()
                .region(Region.of(props.region()))
                .credentialsProvider(credentials);
        String endpoint = hasText(props.s3PublicEndpoint()) ? props.s3PublicEndpoint() : props.s3Endpoint();
        if (hasText(endpoint)) {
            builder.endpointOverride(URI.create(endpoint))
                    .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());
        }
        return builder.build();
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
