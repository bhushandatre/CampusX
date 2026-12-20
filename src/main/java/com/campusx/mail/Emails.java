package com.campusx.mail;

import com.campusx.events.EmailRequestedEvent;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/** The text of every email CampusX sends, in one place. Plain text: readable everywhere, never "spammy". */
@Component
public class Emails {

    private final MailSettings settings;

    public Emails(MailSettings settings) {
        this.settings = settings;
    }

    public EmailRequestedEvent verify(String to, String name, String rawToken) {
        return email(to, "Verify your CampusX email", """
                Hi %s,

                Welcome to CampusX! Confirm your email to start posting, claiming and chatting:

                %s/verify?token=%s

                The link works for 24 hours. If you did not sign up, ignore this email.
                """.formatted(name, settings.appUrl(), rawToken));
    }

    public EmailRequestedEvent resetPassword(String to, String name, String rawToken) {
        return email(to, "Reset your CampusX password", """
                Hi %s,

                Someone (hopefully you) asked to reset your CampusX password. Choose a new one here:

                %s/reset-password?token=%s

                The link works for 30 minutes and only once. If you did not ask, ignore this email;
                your password stays the same.
                """.formatted(name, settings.appUrl(), rawToken));
    }

    public EmailRequestedEvent strongMatch(String to, String name, long listingId, String myTitle,
                                           String otherTitle, int score) {
        return email(to, "Very likely match for \"" + myTitle + "\"", """
                Hi %s,

                A new post looks like a %d%% match for your post "%s":

                  %s

                Open your post to see it: %s/listings/%d

                You get these emails only for matches of 95%% or more. Turn them off in your profile.
                """.formatted(name, score, myTitle, otherTitle, settings.appUrl(), listingId));
    }

    public EmailRequestedEvent matchDigest(String to, String name, long listingId, String myTitle,
                                           List<String> matchLines) {
        String body = matchLines.isEmpty()
                ? "No matching posts yet. We will keep looking and alert you in the app."
                : "Possible matches so far:\n\n" + String.join("\n", matchLines);
        return email(to, "Your match update for \"" + myTitle + "\"", """
                Hi %s,

                You asked for a match update on your post "%s".

                %s

                Open your post: %s/listings/%d
                """.formatted(name, myTitle, body, settings.appUrl(), listingId));
    }

    private static EmailRequestedEvent email(String to, String subject, String body) {
        return new EmailRequestedEvent(UUID.randomUUID().toString(), to, subject, body);
    }
}
