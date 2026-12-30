package com.airconcepts.dashboard.servicerequests;

import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.ServiceRequestAction.*;
import static com.airconcepts.dashboard.servicerequests.ServiceRequestViews.ServiceRequestStatus.*;

import com.airconcepts.dashboard.servicerequests.ServiceRequestViews.ServiceRequestAction;
import com.airconcepts.dashboard.servicerequests.ServiceRequestViews.ServiceRequestFlag;
import com.airconcepts.dashboard.servicerequests.ServiceRequestViews.ServiceRequestStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * Pure service request decisions (SR-FR-08, 18, 20, 30). The linked appointment, quote and job states are inputs only;
 * nothing here writes back to them. Persistence, audit, closing and the date-based Overdue flag belong to callers.
 */
public final class ServiceRequestDerivation {
  private ServiceRequestDerivation() {}

  /** A quoting appointment. invoiceStatus is the Xero status of its own invoice, or REVIEW when none could be created. */
  public record Visit(String status, String outcome, boolean chargeable, UUID responsibleId, Instant startsAt, String invoiceStatus) {
    public Visit(String status, String outcome, boolean chargeable, UUID responsibleId, Instant startsAt) {
      this(status, outcome, chargeable, responsibleId, startsAt, null);
    }
  }

  /** A mirrored Xero quote. jobKnown is true when its vWork job is also on the request. */
  public record QuoteBranch(String xeroStatus, String stage, String closeReason, boolean hasJob, boolean jobKnown,
      UUID ownerId, LocalDate expiry, boolean linkedVisit) {
    public QuoteBranch(String xeroStatus, String stage, String closeReason, boolean hasJob, boolean jobKnown,
        UUID ownerId, LocalDate expiry) {
      this(xeroStatus, stage, closeReason, hasJob, jobKnown, ownerId, expiry, false);
    }
  }

  private static boolean invoiced(Visit visit) {
    return visit.invoiceStatus() != null && java.util.Set.of("DRAFT", "SUBMITTED", "AUTHORISED", "PAID").contains(visit.invoiceStatus());
  }

  /** A booking whose vWork job has not been created yet (FR-01), as a vworkStatus. */
  public static final String NOT_CREATED = "NOT_CREATED";

  /** A vWork job, or a booking still waiting for one. scheduled means a non-cancelled local work period exists. */
  public record JobBranch(String vworkStatus, boolean deleted, String invoicingStatus, String invoiceStatus, UUID ownerId,
      boolean scheduled, UUID workerId) {}

  /** owner, serviceManager and financialAdmin may be null. active is every active staff ID. */
  public record People(UUID ownerId, UUID serviceManagerId, UUID financialAdminId, Set<UUID> active) {}

  public record Input(List<Visit> visits, List<QuoteBranch> quotes, List<JobBranch> jobs, People people, LocalDate today) {}

  /** paidAndFinished: no live work remains and a job's invoice is paid, so the request may close itself. */
  public record Result(ServiceRequestStatus status, ServiceRequestAction action, UUID actionOwnerId,
      Set<ServiceRequestFlag> flags, int otherQuotes, int otherJobs, boolean paidAndFinished) {}

  private enum Kind { VISIT, QUOTE, JOB }

  private record Branch(Kind kind, ServiceRequestStatus status, ServiceRequestAction action, UUID person) {}

  /** The order in which live branches need a person; the first match is shown. */
  private static final List<ServiceRequestStatus> RANK = List.of(READY_TO_INVOICE, JOB_TO_CREATE, JOB_TO_SCHEDULE,
      INVOICE_DRAFT, ASSESSMENT_SCHEDULED, JOB_SCHEDULED, INVOICED, QUOTE_OUT, AWAITING_QUOTE);

  public static Result derive(Input input) {
    var people = input.people();
    var owner = person(people, input.people().ownerId(), null);
    var serviceManager = person(people, people.serviceManagerId(), owner);
    var finance = person(people, people.financialAdminId(), null);
    var live = new ArrayList<Branch>();
    var flags = EnumSet.noneOf(ServiceRequestFlag.class);
    int paid = 0, unbilled = 0;
    boolean advanced = false; // a job at or past completion supersedes appointments that were skipped

    for (var job : input.jobs()) {
      String invoicing = job.invoicingStatus();
      boolean cancelled = job.deleted() || "CANCELED".equals(job.vworkStatus());
      if (cancelled && "NOT_COMPLETED".equals(invoicing)) {
        flags.add(ServiceRequestFlag.VWORK_JOB_CANCELLED);
        unbilled++;
        continue;
      }
      var biller = finance;
      if ("COMPLETED".equals(job.vworkStatus()) || Set.of("READY_TO_INVOICE", "NEEDS_REVIEW", "INVOICE_CREATED", "INVOICED").contains(invoicing))
        advanced = true;
      switch (invoicing) {
        case "NOT_COMPLETED" -> {
          if (NOT_CREATED.equals(job.vworkStatus())) {
            live.add(new Branch(Kind.JOB, JOB_TO_CREATE, CREATE_JOB, serviceManager));
          } else if ("COMPLETED".equals(job.vworkStatus())) {
            live.add(new Branch(Kind.JOB, READY_TO_INVOICE, CREATE_INVOICE, biller));
          } else if (job.scheduled() || Set.of("STARTED", "PAUSED").contains(job.vworkStatus())) {
            live.add(new Branch(Kind.JOB, JOB_SCHEDULED, COMPLETE_JOB, person(people, job.workerId(), serviceManager)));
          } else {
            live.add(new Branch(Kind.JOB, JOB_TO_SCHEDULE, SCHEDULE_JOB, serviceManager));
          }
        }
        case "READY_TO_INVOICE" -> live.add(new Branch(Kind.JOB, READY_TO_INVOICE, CREATE_INVOICE, biller));
        case "NEEDS_REVIEW" -> {
          flags.add(ServiceRequestFlag.INVOICE_NEEDS_REVIEW);
          live.add(new Branch(Kind.JOB, READY_TO_INVOICE, REVIEW_INVOICE, biller));
        }
        case "INVOICE_CREATED", "INVOICED" -> {
          if ("PAID".equals(job.invoiceStatus())) {
            paid++;
          } else if ("VOIDED".equals(job.invoiceStatus()) || "DELETED".equals(job.invoiceStatus())) {
            flags.add(ServiceRequestFlag.INVOICE_NEEDS_REVIEW);
            live.add(new Branch(Kind.JOB, READY_TO_INVOICE, REVIEW_INVOICE, biller));
          } else if ("INVOICE_CREATED".equals(invoicing)) {
            live.add(new Branch(Kind.JOB, INVOICE_DRAFT, SEND_INVOICE, biller));
          } else {
            live.add(new Branch(Kind.JOB, INVOICED, AWAIT_PAYMENT, finance));
          }
        }
        default -> unbilled++; // NO_INVOICE_NEEDED
      }
    }

    int deadQuotes = 0, activeQuotes = 0;
    for (var quote : input.quotes()) {
      if (quote.hasJob()) {
        // Its job normally speaks for it. Until the vWork read brings the job in, the work still needs scheduling.
        if (!quote.jobKnown()) {
          activeQuotes++;
          live.add(new Branch(Kind.QUOTE, JOB_TO_SCHEDULE, SCHEDULE_JOB, serviceManager));
        }
        continue;
      }
      boolean lost = "DECLINED".equals(quote.xeroStatus()) || "DELETED".equals(quote.xeroStatus())
          || ("CLOSED".equals(quote.stage()) && "LOST".equals(quote.closeReason()));
      if (lost) {
        deadQuotes++;
      } else if ("CLOSED".equals(quote.stage())) {
        continue;
      } else if ("ACCEPTED".equals(quote.xeroStatus()) || "INVOICED".equals(quote.xeroStatus())
          || "TO_SCHEDULE".equals(quote.stage())) {
        activeQuotes++;
        live.add(new Branch(Kind.QUOTE, JOB_TO_CREATE, CREATE_JOB, serviceManager));
      } else if ("SENT".equals(quote.xeroStatus()) && quote.expiry() != null && quote.expiry().isBefore(input.today())) {
        deadQuotes++;
      } else if ("DRAFT".equals(quote.xeroStatus())) {
        activeQuotes++;
        live.add(new Branch(Kind.QUOTE, AWAITING_QUOTE, PREPARE_QUOTE, person(people, quote.ownerId(), owner)));
      } else {
        activeQuotes++;
        live.add(new Branch(Kind.QUOTE, QUOTE_OUT, FOLLOW_UP_QUOTE, person(people, quote.ownerId(), owner)));
      }
    }
    boolean decision = deadQuotes > 0 && activeQuotes == 0;
    if (decision) flags.add(ServiceRequestFlag.QUOTE_DECISION_NEEDED);

    Visit latestCompleted = null;
    for (var visit : input.visits()) {
      // Once the visit has its own invoice, the flag would ask finance for a second one.
      if (visit.chargeable() && !"CANCELLED".equals(visit.status()) && !invoiced(visit)) flags.add(ServiceRequestFlag.CHARGEABLE_VISIT);
      switch (visit.status()) {
        case "SCHEDULED" -> { if (!advanced) live.add(new Branch(Kind.VISIT, ASSESSMENT_SCHEDULED, COMPLETE_VISIT,
            person(people, visit.responsibleId(), owner))); }
        case "AWAITING_QUOTE" -> { if (!advanced) live.add(new Branch(Kind.VISIT, AWAITING_QUOTE, PREPARE_QUOTE,
            person(people, visit.responsibleId(), owner))); }
        case "COMPLETED" -> {
          switch (visit.invoiceStatus()) {
            case null -> { }
            case "PAID" -> paid++;
            case "DRAFT", "SUBMITTED" -> live.add(new Branch(Kind.VISIT, INVOICE_DRAFT, SEND_INVOICE, finance));
            case "AUTHORISED" -> live.add(new Branch(Kind.VISIT, INVOICED, AWAIT_PAYMENT, finance));
            default -> flags.add(ServiceRequestFlag.INVOICE_NEEDS_REVIEW); // not created, voided or deleted
          }
          if (latestCompleted == null || visit.startsAt().isAfter(latestCompleted.startsAt())) latestCompleted = visit;
        }
        default -> { } // QUOTED is spoken for by its quote; CANCELLED no longer counts.
      }
    }
    String outcome = latestCompleted == null ? null : latestCompleted.outcome();

    boolean unmatchedQuote = input.quotes().stream().anyMatch(q -> !q.linkedVisit() && !q.hasJob()
        && (!"CLOSED".equals(q.stage()) || decision));
    if (decision && unmatchedQuote && !advanced && live.stream().allMatch(b -> b.kind() == Kind.VISIT && b.status() == AWAITING_QUOTE))
      return result(QUOTE_DECISION, DECIDE_QUOTE, owner, flags, people, 0, 0, false);
    if (!live.isEmpty()) {
      var primary = live.stream().min(Comparator.comparingInt((Branch b) ->
          b.kind() == Kind.VISIT && b.status() == AWAITING_QUOTE && !unmatchedQuote
              ? RANK.indexOf(QUOTE_OUT) * 2 - 1
              : RANK.indexOf(b.status()) * 2 + (b.kind() == Kind.VISIT ? 1 : 0))).orElseThrow();
      var others = new ArrayList<>(live);
      others.remove(primary);
      return result(primary.status(), primary.action(), primary.person(), flags, people,
          count(others, Kind.QUOTE), count(others, Kind.JOB), false);
    }
    if (decision) return result(QUOTE_DECISION, DECIDE_QUOTE, owner, flags, people, 0, 0, false);
    boolean furtherVisit = "FURTHER_VISIT".equals(outcome);
    if (paid > 0 && !furtherVisit && unbilled == 0) return result(PAID, CLOSE_REQUEST, finance, flags, people, 0, 0, true);
    if (furtherVisit) return result(NEW, BOOK_VISIT, owner, flags, people, 0, 0, false);
    boolean visitSettled = outcome != null && Set.of("RESOLVED_ON_SITE", "NO_QUOTE_NEEDED", "CUSTOMER_DECLINED").contains(outcome);
    if (unbilled > 0 || visitSettled) return result(CLOSURE_TO_CONFIRM, CONFIRM_CLOSE, finance, flags, people, 0, 0, false);
    return result(NEW, ARRANGE_ASSESSMENT, owner, flags, people, 0, 0, false);
  }

  private static Result result(ServiceRequestStatus status, ServiceRequestAction action, UUID person,
      EnumSet<ServiceRequestFlag> flags, People people, int otherQuotes, int otherJobs, boolean paid) {
    if (person == null || person(people, people.ownerId(), null) == null) flags.add(ServiceRequestFlag.UNASSIGNED);
    return new Result(status, action, person, Collections.unmodifiableSet(flags), otherQuotes, otherJobs, paid);
  }

  /** The preferred person if active, otherwise the fallback. */
  private static UUID person(People people, UUID preferred, UUID fallback) {
    return preferred != null && people.active().contains(preferred) ? preferred : fallback;
  }

  private static int count(List<Branch> branches, Kind kind) {
    return (int) branches.stream().filter(b -> b.kind() == kind).count();
  }
}
