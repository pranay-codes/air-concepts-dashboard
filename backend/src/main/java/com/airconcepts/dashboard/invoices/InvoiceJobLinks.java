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

  public Map<UUID, InvoiceViews.LinkedJob> forInvoices(UUID entity, List<UUID> invoices) {
    if (invoices.isEmpty()) return Map.of();
    if (invoices.size() > 100) throw new IllegalArgumentException("Job link lookup exceeds page limit");
    var parameters = new ArrayList<Object>(); parameters.add(entity); parameters.addAll(invoices);
    var result = new HashMap<UUID, InvoiceViews.LinkedJob>();
    jdbc.query("select j.xero_invoice_id,j.vwork_job_id,j.reference,j.invoicing_status,w.quote_number from public.vwork_jobs j "
        + "left join public.work_items w on w.entity_id=j.entity_id and w.vwork_job_id=j.vwork_job_id "
        + "where j.entity_id=? and j.xero_invoice_id in (" + String.join(",", Collections.nCopies(invoices.size(), "?")) + ")", r -> {
          result.put(r.getObject("xero_invoice_id", UUID.class), new InvoiceViews.LinkedJob(r.getString("vwork_job_id"),
              r.getString("reference"), r.getString("quote_number"), r.getString("invoicing_status")));
        }, parameters.toArray());
    return Map.copyOf(result);
  }
}
