package com.airconcepts.dashboard.config;

import com.airconcepts.dashboard.vworkjobs.EmailSender;
import com.airconcepts.dashboard.vworkjobs.LoggingEmailSender;
import com.airconcepts.dashboard.vworkjobs.SmtpEmailSender;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;

@Configuration
public class VworkJobsConfig {
  /** Email stays off (messages are logged without content) until MAIL_ENABLED=true with an SMTP host and sender address. */
  @Bean public EmailSender emailSender(@Value("${dashboard.mail.enabled:false}") boolean enabled,
      @Value("${dashboard.mail.from:}") String from, @Value("${spring.mail.host:}") String host, ObjectProvider<JavaMailSender> mail) {
    if (!enabled) return new LoggingEmailSender();
    var sender = mail.getIfAvailable();
    if (sender == null || host.isBlank() || from.isBlank() || !from.matches("[^\\s@]+@[^\\s@]+"))
      throw new IllegalStateException("MAIL_ENABLED requires MAIL_HOST and a valid MAIL_FROM address");
    return new SmtpEmailSender(sender, from);
  }
}
