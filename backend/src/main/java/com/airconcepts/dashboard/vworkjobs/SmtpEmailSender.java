package com.airconcepts.dashboard.vworkjobs;

import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

/** Plain-text email over SMTP, for example Amazon SES SMTP or any provider the host is configured with. */
public final class SmtpEmailSender implements EmailSender {
  private final JavaMailSender mail;
  private final String from;
  public SmtpEmailSender(JavaMailSender mail, String from) { this.mail = mail; this.from = from; }
  @Override public void send(String to, String subject, String text) {
    var message = new SimpleMailMessage();
    message.setFrom(from); message.setTo(to); message.setSubject(subject); message.setText(text);
    mail.send(message);
  }
}
