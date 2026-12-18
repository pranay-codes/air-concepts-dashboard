package com.airconcepts.dashboard.invoices;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Which vWork job (and quote) holds each Xero invoice, read from the dashboard's own links. Xero stays the source of truth. */
@Repository
public class InvoiceJobLinks {
  private final JdbcTemplate jdbc;
  public InvoiceJobLinks(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  /** The entity's Xero short code, which keeps the edit link inside that entity's organisation; null when not known. */
  public String shortCode(UUID entity) {
    return jdbc.query("select xero_short_code from public.xero_entity_connections where entity_id=?",
        (r, n) -> java.util.Optional.ofNullable(r.getString(1)), entity).stream().findFirst().flatMap(v -> v).orElse(null);
  }

  public Map<UUID, InvoiceViews.LinkedJob> forInvoices(UUID entity, List<UUID> invoices) {
    if (invoices.isEmpty()) return Map.of();
    if (invoices.size() > 100) throw new IllegalArgumentException("Job link lookup exceeds page limit");
    var parameters = new ArrayList<Object>(); parameters.add(entity); parameters.addAll(invoices);
    var result = new HashMap<UUID, InvoiceViews.LinkedJob>();
    jdbc.query("select j.xero_invoice_id,j.vwork_job_id,j.reference,j.invoicing_status,w.quote_number,w.id quote_item_id,"
        + "r.id request_id,r.reference request_reference from public.vwork_jobs j "
        + "left join public.work_items w on w.entity_id=j.entity_id and w.vwork_job_id=j.vwork_job_id "
        + "left join public.service_requests r on r.id=j.service_request_id and r.entity_id=j.entity_id and r.deleted_at is null "
        + "where j.entity_id=? and j.xero_invoice_id in (" + String.join(",", Collections.nCopies(invoices.size(), "?")) + ")", r -> {
          result.put(r.getObject("xero_invoice_id", UUID.class), new InvoiceViews.LinkedJob(r.getString("vwork_job_id"),
              r.getString("reference"), r.getString("quote_number"), r.getString("invoicing_status"),
              r.getObject("quote_item_id", UUID.class), r.getObject("request_id", UUID.class), r.getString("request_reference")));
        }, parameters.toArray());
    return Map.copyOf(result);
  }
}
