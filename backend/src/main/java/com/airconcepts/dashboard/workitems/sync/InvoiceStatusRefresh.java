package com.airconcepts.dashboard.workitems.sync;

import com.airconcepts.dashboard.xero.TenantAccess;
import java.util.UUID;
import java.util.function.Supplier;

/** GL-STATUS-09: the step of a sync that reads Xero for the entity's jobs still awaiting invoicing. */
public interface InvoiceStatusRefresh {
  /** failed: checks Xero could not answer. remaining: jobs not started because the time limit was reached. */
  record Result(int checked, int failed, int remaining) {}

  Result refresh(UUID entity, Supplier<TenantAccess> access);
}
