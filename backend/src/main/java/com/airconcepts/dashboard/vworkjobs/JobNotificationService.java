package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.time.BusinessTime;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * GL-VJ-04: sends the Ready to Invoice email to the assigned Financial Admin. One row exists per job and recipient, so a repeated
 * event can never queue a second email; a row is sent at most once, and skipped if the job no longer awaits an invoice.
 */
@Service
public class JobNotificationService {
  private static final Logger log = LoggerFactory.getLogger(JobNotificationService.class);
  static final int MAX_ATTEMPTS = 5;
  private static final Duration LEASE = Duration.ofMinutes(5);
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);
  private record Due(UUID id, UUID jobId, String vworkJobId, String reference, String customer, String entityName, String email,
      String recipientName, java.time.Instant completedAt, UUID quoteId, String status, UUID owner, UUID recipient, int attempts) {}
  private final JdbcTemplate jdbc;
  private final EmailSender sender;
  private final ExternalLinks links;
  private final Clock clock;
  private final String dashboardUrl;
  public JobNotificationService(JdbcTemplate jdbc, EmailSender sender, ExternalLinks links, Clock clock,
      @Value("${dashboard.mail.dashboard-url:}") String dashboardUrl) {
    this.jdbc = jdbc; this.sender = sender; this.links = links; this.clock = clock;
    this.dashboardUrl = dashboardUrl != null && dashboardUrl.startsWith("https://") ? dashboardUrl : "";
  }

  /** @return the number of emails sent */
  public int dispatchDue(int limit) {
    int sent = 0;
    for (Due due : claim(limit)) {
      try {
        if (!due.status().equals("READY_TO_INVOICE") || !due.recipient().equals(due.owner())) { skip(due.id()); continue; }
        if (due.email() == null || due.email().isBlank()) { skip(due.id()); continue; }
        sender.send(due.email(), subject(due), body(due));
        jdbc.update("update public.vwork_job_notifications set status='SENT',sent_at=now(),last_error=null,next_attempt_at=null where id=?", due.id());
        sent++;
      } catch (RuntimeException failure) {
        log.warn("A Ready to Invoice email could not be sent");
        long minutes = Math.min(60, 1L << Math.min(due.attempts(), 6));
        jdbc.update("update public.vwork_job_notifications set status='FAILED',last_error='EMAIL_SEND_FAILED',next_attempt_at=? where id=?",
            Timestamp.from(clock.instant().plus(Duration.ofMinutes(minutes))), due.id());
      }
    }
    return sent;
  }

  private List<Due> claim(int limit) {
    return jdbc.query("""
        with claimed as (
          update public.vwork_job_notifications n set attempts=n.attempts+1,next_attempt_at=?
          where n.id in (select x.id from public.vwork_job_notifications x where x.status in ('PENDING','FAILED') and x.attempts<?
            and (x.next_attempt_at is null or x.next_attempt_at<=now()) order by x.created_at limit ? for update skip locked)
          returning n.id,n.job_id,n.recipient_id,n.attempts)
        select c.id,c.job_id,j.vwork_job_id,j.reference,coalesce(j.customer_name,w.customer_name) customer,e.display_name entity_name,
          r.email,r.display_name recipient_name,j.completed_at,w.xero_quote_id,j.invoicing_status,j.owner_id,c.recipient_id,c.attempts
        from claimed c join public.vwork_jobs j on j.id=c.job_id join public.entities e on e.id=j.entity_id
        join public.staff_users r on r.id=c.recipient_id and r.active
        left join public.work_items w on w.entity_id=j.entity_id and w.vwork_job_id=j.vwork_job_id
        """, (rs, n) -> new Due(rs.getObject("id", UUID.class), rs.getObject("job_id", UUID.class), rs.getString("vwork_job_id"),
        rs.getString("reference"), rs.getString("customer"), rs.getString("entity_name"), rs.getString("email"), rs.getString("recipient_name"),
        rs.getTimestamp("completed_at") == null ? null : rs.getTimestamp("completed_at").toInstant(), rs.getObject("xero_quote_id", UUID.class),
        rs.getString("invoicing_status"), rs.getObject("owner_id", UUID.class), rs.getObject("recipient_id", UUID.class), rs.getInt("attempts")),
        Timestamp.from(clock.instant().plus(LEASE)), MAX_ATTEMPTS, limit);
  }

  private void skip(UUID id) {
    jdbc.update("update public.vwork_job_notifications set status='SKIPPED',next_attempt_at=null where id=?", id);
  }

  static String label(Due due) { return due.reference() != null && !due.reference().isBlank() ? due.reference() : "vWork job " + due.vworkJobId(); }
  private String subject(Due due) { return "Ready to Invoice: " + label(due) + " (" + due.entityName() + ")"; }
  private String body(Due due) {
    var text = new StringBuilder();
    text.append("Hello ").append(due.recipientName() == null ? "" : due.recipientName()).append(",\n\n");
    text.append("A vWork job has been completed and has no invoice yet. Action: Ready to Invoice.\n\n");
    text.append("Entity: ").append(due.entityName()).append('\n');
    text.append("Job: ").append(label(due)).append('\n');
    if (due.customer() != null) text.append("Customer: ").append(due.customer()).append('\n');
    if (due.completedAt() != null) text.append("Completed: ").append(DATE.format(BusinessTime.dateOf(due.completedAt()))).append('\n');
    text.append('\n');
    String vwork = links.vworkJob(due.vworkJobId());
    if (vwork != null) text.append("vWork job: ").append(vwork).append('\n');
    String quote = links.xeroQuote(due.quoteId());
    if (quote != null) text.append("Xero quote: ").append(quote).append('\n');
    text.append("Xero invoice: none yet\n");
    if (!dashboardUrl.isEmpty()) text.append("\nOpen the dashboard: ").append(dashboardUrl).append('\n');
    text.append("\nCreate the draft invoice or link an existing Xero invoice from the vWork jobs page. This email is sent once for this job.\n");
    return text.toString();
  }
}
