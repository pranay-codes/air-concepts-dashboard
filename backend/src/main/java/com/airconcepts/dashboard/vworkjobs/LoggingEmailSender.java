package com.airconcepts.dashboard.vworkjobs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Used while email is not configured: records that a message would have been sent, never its content or address. */
public final class LoggingEmailSender implements EmailSender {
  private static final Logger log = LoggerFactory.getLogger(LoggingEmailSender.class);
  @Override public void send(String to, String subject, String text) { log.info("Email disabled: a notification was not sent"); }
}
