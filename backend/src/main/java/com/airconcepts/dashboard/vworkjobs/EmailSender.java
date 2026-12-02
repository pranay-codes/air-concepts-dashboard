package com.airconcepts.dashboard.vworkjobs;

/** Outbound email boundary. Implementations must not log message content or recipient addresses. */
public interface EmailSender {
  /** @throws RuntimeException when the message could not be handed to the mail provider */
  void send(String to, String subject, String text);
}
