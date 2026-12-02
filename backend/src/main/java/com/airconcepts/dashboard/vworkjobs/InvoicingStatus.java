package com.airconcepts.dashboard.vworkjobs;

/**
 * The dashboard's invoicing status for a vWork job (GL-VJ-03). It is stored apart from the vWork status, which is only ever
 * copied from vWork, and from the Xero invoice status, which is only ever copied from Xero.
 */
public enum InvoicingStatus {
  NOT_COMPLETED, READY_TO_INVOICE, INVOICE_CREATED, INVOICED, NEEDS_REVIEW, NO_INVOICE_NEEDED;

  /** The outstanding action for the assigned Financial Admin (GL-VJ-08), or null when nothing is outstanding. */
  public String nextAction() {
    return switch (this) {
      case READY_TO_INVOICE -> "READY_TO_INVOICE";
      case INVOICE_CREATED -> "REVIEW_AND_SEND";
      case NEEDS_REVIEW -> "REVIEW_INVOICE_MATCH";
      case NOT_COMPLETED, INVOICED, NO_INVOICE_NEEDED -> null;
    };
  }

  /** Statuses that leave work outstanding for the assigned user. */
  public boolean outstanding() { return nextAction() != null; }
}
