package com.campusx.mail;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** campusx.mail.*: sender address and the public URL used to build links in emails. */
@ConfigurationProperties(prefix = "campusx.mail")
public record MailSettings(String from, String appUrl) {
}
