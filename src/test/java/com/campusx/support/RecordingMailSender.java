package com.campusx.support;

import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Stands in for the SMTP server in tests: keeps every email so tests can read links out of them. */
public class RecordingMailSender extends JavaMailSenderImpl {

    private final List<SimpleMailMessage> sent = new CopyOnWriteArrayList<>();

    @Override
    public void send(SimpleMailMessage... messages) {
        sent.addAll(List.of(messages));
    }

    public List<SimpleMailMessage> to(String address) {
        return sent.stream().filter(m -> m.getTo() != null && List.of(m.getTo()).contains(address)).toList();
    }

    /** The token from the newest email to this address that contains a link with the given path. */
    public Optional<String> tokenFromLink(String address, String path) {
        Pattern p = Pattern.compile(Pattern.quote(path) + "\\?token=([A-Za-z0-9_-]+)");
        List<SimpleMailMessage> mails = to(address);
        for (int i = mails.size() - 1; i >= 0; i--) {
            Matcher m = p.matcher(mails.get(i).getText());
            if (m.find()) {
                return Optional.of(m.group(1));
            }
        }
        return Optional.empty();
    }
}
