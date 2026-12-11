package com.airconcepts.dashboard.vworkjobs;

import java.util.UUID;

/**
 * SR-FR-30: invoiced jobs are no longer rechecked, yet something may still be waiting for their payment. The refresh asks
 * here whether to read changed invoices anyway, and reports back once it has.
 */
public interface PaymentWatch {
  boolean awaiting(UUID entity);

  void checked(UUID entity);

  PaymentWatch NONE = new PaymentWatch() {
    @Override public boolean awaiting(UUID entity) { return false; }
    @Override public void checked(UUID entity) {}
  };
}
