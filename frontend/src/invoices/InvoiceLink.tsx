import { useContext } from "react";
import { InvoiceNavigationContext } from "./navigation";

/**
 * An invoice reference that opens the invoice's details page. It is plain text when the invoice has no
 * dashboard ID or the user cannot open invoices, so a reference never leads to a dead end.
 */
export function InvoiceLink({
  entityId,
  invoiceId,
  number,
  className = "text-button",
}: {
  entityId: string;
  invoiceId?: string | null;
  number: string;
  className?: string;
}) {
  const navigation = useContext(InvoiceNavigationContext);
  if (!navigation || !invoiceId) return <>{number}</>;
  return (
    <button
      type="button"
      className={className}
      aria-label={`Open invoice ${number}`}
      onClick={() => navigation.openInvoice(entityId, invoiceId)}
    >
      {number}
    </button>
  );
}
