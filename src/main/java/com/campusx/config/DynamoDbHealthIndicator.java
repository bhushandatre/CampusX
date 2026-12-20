package com.campusx.config;

import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

/** Shows up as "dynamodb" in /actuator/health: checks the notifications table is reachable. */
@Component("dynamodb")
public class DynamoDbHealthIndicator extends AbstractHealthIndicator {

    private final DynamoDbClient dynamo;
    private final AwsProperties props;

    public DynamoDbHealthIndicator(DynamoDbClient dynamo, AwsProperties props) {
        this.dynamo = dynamo;
        this.props = props;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        var table = dynamo.describeTable(b -> b.tableName(props.notificationsTable())).table();
        builder.up().withDetail("table", table.tableName()).withDetail("status", table.tableStatusAsString());
    }
}
