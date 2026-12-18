package com.airconcepts.dashboard.servicerequests;

import com.airconcepts.dashboard.workitems.sync.QuoteMirrorService;
import com.airconcepts.dashboard.xero.*;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.time.BusinessTime;
import java.time.Clock;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Makes at most one provider write per assessment; uncertain writes require human reconciliation. */
@Service
public class DraftQuoteProcessor {
  private static final Logger log=LoggerFactory.getLogger(DraftQuoteProcessor.class);
  private final DraftQuoteOperationRepository operations;
  private final XeroConnectionService connections;
  private final XeroDraftQuoteClient writer;
  private final XeroQuoteClient quotes;
  private final QuoteMirrorService mirror;
  private final ServiceRequestRefresher refresher;
  private final TransactionTemplate tx;
  private final Clock clock;
  private final com.airconcepts.dashboard.scheduling.QuotePreparationRepository preparations;

  public DraftQuoteProcessor(com.airconcepts.dashboard.scheduling.QuotePreparationRepository preparations, DraftQuoteOperationRepository operations, XeroConnectionService connections,
      XeroDraftQuoteClient writer, XeroQuoteClient quotes, QuoteMirrorService mirror,
      ServiceRequestRefresher refresher, TransactionTemplate tx, Clock clock) {
    this.clock=clock; this.preparations=preparations;
    this.operations=operations; this.connections=connections; this.writer=writer; this.quotes=quotes;
    this.mirror=mirror; this.refresher=refresher; this.tx=tx;
  }

  @Scheduled(fixedDelay = 15000, initialDelay = 20000)
  public void process() {
    XeroCallBudget.inBackground(this::processBackground);
  }
  private void processBackground() {
    tx.executeWithoutResult(s -> operations.stalePending());
    for (int i=0;i<10;i++) {
      var op=tx.execute(s -> operations.claim());
      if (op==null || op.isEmpty()) break;
      create(op.get());
    }
    for (var op:operations.confirmed()) link(op);
  }

  private void create(DraftQuoteOperationRepository.Operation op) {
    TenantAccess access;
    List<XeroDraftQuoteClient.Line> lines;
    try {
      access=connections.systemAccess(op.entityId());
      if (op.contactId()==null || !access.tenantId().equals(op.contactTenantId())
          || !operations.stillEligible(op,access.tenantId())) {
        tx.executeWithoutResult(s -> operations.fail(op,"QUOTE_DETAILS_REQUIRE_REVIEW",false));
        return;
      }
      if (!operations.financeAvailable(op.entityId())) {
        tx.executeWithoutResult(s -> operations.fail(op,"FINANCIAL_ADMIN_NOT_CONFIGURED",false));
        return;
      }
      XeroScopes.require(access.grantedScopes(),XeroScopes.INVOICES_WRITE);
      // Read before the write, so a local failure is never mistaken for an unknown Xero outcome.
      lines=preparations.forEntry(op.entryId(),op.entityId()).stream()
          .map(l -> new XeroDraftQuoteClient.Line(l.description(),l.quantity(),l.unitAmount())).toList();
      if (!Boolean.TRUE.equals(tx.execute(s -> operations.setTenant(op,access.tenantId())))) return;
    } catch (RuntimeException unavailable) {
      tx.executeWithoutResult(s -> operations.fail(op,"XERO_CONNECTION_UNAVAILABLE",false));
      return;
    }
    UUID id;
    try {
      var expiry=BusinessTime.today(clock).plusDays(operations.expiryDays(op.entityId()));
      id=writer.create(access,op.contactId(),op.reference(),op.operationId(),expiry,lines);
    } catch (RuntimeException uncertain) {
      if (uncertain instanceof ApiFailure failure && "XERO_DAILY_BUDGET_RESERVED".equals(failure.code())) {
        tx.executeWithoutResult(s -> operations.requeueBudget(op));
        return;
      }
      if (uncertain instanceof IllegalArgumentException) {
        tx.executeWithoutResult(s -> operations.fail(op,"QUOTE_DETAILS_REQUIRE_REVIEW",false));
        return;
      }
      if (uncertain instanceof XeroDraftQuoteClient.Rejected) {
        tx.executeWithoutResult(s -> operations.fail(op,"XERO_QUOTE_REJECTED",false));
        return;
      }
      if (uncertain instanceof ProviderFailure failure && Set.of(400,401,403,429).contains(failure.upstreamStatus())) {
        String code=failure.upstreamStatus()==400?"XERO_QUOTE_REJECTED":failure.upstreamStatus()==429?"XERO_RATE_LIMITED":"XERO_ACCESS_REJECTED";
        tx.executeWithoutResult(s -> operations.fail(op,code,false));
        return;
      }
      // A lost or malformed response can still mean Xero created the quote. Never repeat the write here.
      tx.executeWithoutResult(s -> operations.fail(op,"XERO_OUTCOME_UNKNOWN",true));
      return;
    }
    try {
      if (!Boolean.TRUE.equals(tx.execute(s -> operations.confirmed(op,id))))
        log.error("Confirmed Xero quote {} could not be recorded for operation {}",id,op.operationId());
    } catch (RuntimeException saveFailure) {
      // Retain the confirmed identifier in operational logs if the database is unavailable; never repeat the write.
      log.error("Confirmed Xero quote {} could not be recorded for operation {}",id,op.operationId());
    }
  }

  private void link(DraftQuoteOperationRepository.Operation op) {
    try {
      var access=connections.systemAccess(op.entityId());
      if (!access.tenantId().equals(op.tenantId())) {
        tx.executeWithoutResult(s -> operations.needsReview(op));
        return;
      }
      var quote=quotes.detail(access,op.externalId());
      if (!Objects.equals(quote.contactId(),op.contactId()) || !Objects.equals(quote.reference(),op.reference())
          || quote.status()==XeroQuoteClient.Status.DELETED) {
        tx.executeWithoutResult(s -> operations.needsReview(op));
        return;
      }
      var outcome=mirror.apply(new QuoteMirrorService.Mapping(access.entityId(),access.tenantId(),access.grantId()),
          quote,QuoteMirrorService.InvoiceMatch.UNCHECKED);
      if (outcome==QuoteMirrorService.Outcome.SKIPPED || outcome==QuoteMirrorService.Outcome.NEEDS_INVOICE_CHECK) {
        tx.executeWithoutResult(s -> operations.needsReview(op));
        return;
      }
      tx.executeWithoutResult(s -> {
        if (operations.link(op)) refresher.refresh(List.of(op.requestId()));
        else operations.needsReview(op);
      });
    } catch (RuntimeException transientFailure) {
      if (transientFailure instanceof ApiFailure failure && "XERO_DAILY_BUDGET_RESERVED".equals(failure.code())) {
        tx.executeWithoutResult(s -> operations.linkBudgetPause(op));
        return;
      }
      // A confirmed ID is retained; a later pass may safely retry reads and local linking only.
      tx.executeWithoutResult(s -> operations.linkRetry(op));
    }
  }
}
