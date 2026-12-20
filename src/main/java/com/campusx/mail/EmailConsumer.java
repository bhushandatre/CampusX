package com.campusx.mail;

import com.campusx.events.EmailRequestedEvent;
import com.campusx.events.Topics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;

/**
 * Consumer group "campusx-mailer". SMTP has no idempotency key, so a redelivered event could send the same
 * email twice; SET NX on the event id in Redis (kept 2 days) turns at-least-once delivery into
 * "send once" in practice. If the send fails the key is removed so the retry can try again.
 */
@Component
public class EmailConsumer {

    private static final Logger log = LoggerFactory.getLogger(EmailConsumer.class);

    private final JavaMailSender mailSender;
    private final MailSettings settings;
    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;
    private final Counter sent;

    public EmailConsumer(JavaMailSender mailSender, MailSettings settings, StringRedisTemplate redis,
                         JsonMapper jsonMapper, MeterRegistry meters) {
        this.mailSender = mailSender;
        this.settings = settings;
        this.redis = redis;
        this.jsonMapper = jsonMapper;
        this.sent = Counter.builder("campusx.emails.sent").description("Emails handed to the SMTP server")
                .register(meters);
    }

    @KafkaListener(topics = Topics.EMAIL_REQUESTED, groupId = "campusx-mailer")
    public void onEmailRequested(ConsumerRecord<String, String> record) {
        EmailRequestedEvent e = jsonMapper.readValue(record.value(), EmailRequestedEvent.class);
        String dedupKey = "email:sent:" + e.eventId();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(dedupKey, "1", Duration.ofDays(2)))) {
            log.info("Email {} already sent, skipping duplicate", e.eventId());
            return;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(settings.from());
        message.setTo(e.to());
        message.setSubject(e.subject());
        message.setText(e.body());
        try {
            mailSender.send(message);
            sent.increment();
        } catch (RuntimeException ex) {
            redis.delete(dedupKey);   // let the retry (and later the DLT) handle it
            throw ex;
        }
    }
}
