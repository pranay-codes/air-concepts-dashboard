import { recordPath, Link } from "../ui/Action";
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
  className,
}: {
  entityId: string;
  invoiceId?: string | null;
  number: string;
  className?: string;
}) {
  const navigation = useContext(InvoiceNavigationContext);
  if (!navigation || !invoiceId) return <>{number}</>;
  return (
    <Link
      href={recordPath("invoices", entityId, invoiceId)}
      className={className}
      aria-label={`Open invoice ${number}`}
      onNavigate={() => navigation.openInvoice(entityId, invoiceId)}
    >
      {number}
    </Link>
  );
}
