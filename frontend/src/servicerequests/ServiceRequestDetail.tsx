import { RequestProgress } from "./RequestProgress";
import { useCallback, useState } from "react";
import { apiMessage, isAccessFailure } from "../api/client";
import type { Entity, Profile } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { CreateJobForm } from "../workitems/CreateJobForm";
import type { ScheduleChoice } from "../scheduling/contracts";
import { useRefreshOnSync } from "../sync/syncRevision";
import { Failure, Loading, Notice } from "../ui/Feedback";
import { formatFetchTime } from "../ui/format";
import { PageHeader, ResponsiveSecondaryActions } from "../ui/PageHeader";
import type { ContactResult, RecordType } from "./contracts";
import type { RequestBooking } from "./navigation";
import { AssigneePicker } from "./AssigneePicker";
import { DeleteRequestDialog } from "./DeleteRequestDialog";
import { CloseRequestDialog, LinkRecordDialog, RemoveQuoteDialog } from "./RecordDialogs";
import { RequestDetails } from "./RequestDetails";
import { DraftQuoteActions, DraftQuoteDialog } from "./DraftQuote";
import { NextActionLabel, RequestNextAction, type NextActionAccess } from "./RequestNextAction";
import { SavedQuoteDetails } from "../quotes/SavedQuoteDetails";
import { dateLabel, localInput } from "../scheduling/calendarModel";
import { RequestRecords } from "./RequestRecords";
import { ServiceRequestForm } from "./ServiceRequestForm";
import { actionLabels, closeReasonLabels, daysText, flagLabels, statusLabels, who } from "./text";
import "./serviceRequests.css";

export type RequestRecordHandlers = {
  /** edit opens the quote in its editor. */
  onOpenQuote(entityId: string, itemId: string, edit?: boolean): void;
  /** Quotes write access: offers Edit on a draft quote. */
  canEditQuotes?: boolean;
  onOpenVworkJob(entityId: string, vworkJobId: string): void;
  onOpenSchedule(entityId: string, entryId: string): void;
  onBookVisit(booking: RequestBooking): void;
  /** Opens the scheduling form with the job already chosen. */
  onScheduleJob?(job: ScheduleChoice): void;
  access?: NextActionAccess;
};

const fullAccess: NextActionAccess = {
  openQuotes: true,
  openJobs: true,
  openSchedule: true,
  schedule: true,
};

export function ServiceRequestDetail({
  api,
  profile,
  entities,
  requestId,
  notice,
  onBack,
  onDeleted,
  onDirty,
  onAccessDenied,
  onOpenRequest,
  onOpenQuote,
  onOpenVworkJob,
  onOpenSchedule,
  onBookVisit,
  onScheduleJob,
  access = fullAccess,
  canEditQuotes = false,
  readOnly = false,
}: {
  api: DashboardApi;
  profile: Profile;
  entities: Entity[];
  requestId: string;
  /** A confirmation to show on arrival, such as after creating the request. */
  notice?: string;
  onBack(): void;
  onDeleted(reference: string): void;
  onDirty(value: boolean): void;
  onAccessDenied(): void;
  onOpenRequest(id: string): void;
  readOnly?: boolean;
} & RequestRecordHandlers) {
  const [dialog, setDialog] = useState<"edit" | "link" | "close" | "delete" | null>(null);
  const [preparing, setPreparing] = useState(false);
  const [preparingDirty, setPreparingDirty] = useState(false);
  const [drafting, setDrafting] = useState(false);
  const [jobQuote, setJobQuote] = useState<string | null>(null);
  const [jobDirty, setJobDirty] = useState(false);
  const changeJobDirty = useCallback(
    (value: boolean) => {
      setJobDirty(value);
      onDirty(value);
    },
    [onDirty],
  );
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [message, setMessage] = useState(notice ?? "");
  const [matches, setMatches] = useState<ContactResult["matches"] | null>(null);
  const [removingQuote, setRemovingQuote] = useState<{ id: string; label: string } | null>(null);
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        const [detail, timeline] = await Promise.all([
          api.serviceRequests!.get(requestId, signal),
          api.serviceRequests!.timeline(requestId, signal),
        ]);
        return { detail, timeline };
      } catch (failure) {
        if (!signal.aborted && isAccessFailure(failure)) onAccessDenied();
        throw failure;
      }
    },
    [api, requestId, onAccessDenied],
  );
  const resource = useResource(
    JSON.stringify(["service-request", profile.subject, profile.role, requestId]),
    load,
  );
  useRefreshOnSync(resource.revalidate, null);

  const back = (
    <button type="button" className="text-button" onClick={onBack}>
      ← Back to requests
    </button>
  );
  if (!resource.data)
    return (
      <section>
        {back}
        {resource.error ? (
          <Failure error={resource.error} onRetry={resource.refresh} label="Retry request" />
        ) : (
          <Loading label="Loading the request…" />
        )}
      </section>
    );

  const { timeline } = resource.data;
  const detail = readOnly
    ? {
        ...resource.data.detail,
        capabilities: {
          edit: false,
          link: false,
          unlink: false,
          close: false,
          reopen: false,
          createContact: false,
          delete: false,
        },
      }
    : resource.data.detail;
  const { summary, capabilities } = detail;
  const closed = summary.status === "CLOSED";
  const entityId = summary.entityId;
  const entity = entities.find((entry) => entry.id === entityId);

  if (!readOnly && jobQuote && entity) {
    return (
      <CreateJobForm
        api={api}
        entity={entity}
        itemId={jobQuote}
        profile={profile}
        onDirty={changeJobDirty}
        onAccessDenied={onAccessDenied}
        onCancel={() => {
          if (jobDirty && !window.confirm("Discard unsaved job details?")) return;
          onDirty(false);
          setJobDirty(false);
          setJobQuote(null);
          resource.refresh();
        }}
        onCompleted={() => {
          onDirty(false);
          setJobDirty(false);
          setJobQuote(null);
          setMessage("vWork job created. It is now managed on the vWork jobs page.");
          resource.refresh();
        }}
      />
    );
  }

  // QV-02: the visit details are edited on their own view, only until a live quote exists (QV-05).
  const preparations = (detail.quotePreparations ?? []).filter((visit) => !visit.quoted);
  if (preparing) {
    const leave = () => {
      if (preparingDirty && !window.confirm("Discard unsaved quote details?")) return;
      onDirty(false);
      setPreparingDirty(false);
      setPreparing(false);
      resource.refresh();
    };
    return (
      <section aria-labelledby="request-quote-details-heading">
        <button type="button" className="text-button" onClick={leave}>
          ← Back to {summary.reference}
        </button>
        <PageHeader
          title="Quote details"
          headingId="request-quote-details-heading"
          context={`${summary.reference} · ${summary.customerName} · ${summary.siteAddress}`}
        />
        {preparations.map((visit) => (
          <div key={visit.entryId} className="card request-section">
            <h2>Visit on {dateLabel(localInput(visit.visitStartsAt).slice(0, 10))}</h2>
            <SavedQuoteDetails
              value={visit}
              canEdit={!readOnly && !closed}
              onSave={(version, lines) =>
                api.serviceRequests!.saveQuotePreparation(summary.id, visit.entryId, {
                  version,
                  lines,
                })
              }
              onSaved={resource.revalidate}
              onDirty={(value) => {
                setPreparingDirty(value);
                onDirty(value);
              }}
              onAccessDenied={onAccessDenied}
            />
          </div>
        ))}
      </section>
    );
  }

  function done(text: string) {
    setDialog(null);
    setMessage(text);
    setError("");
    resource.refresh();
  }

  async function run(operation: () => Promise<void>) {
    if (busy) return;
    setBusy(true);
    setError("");
    setMessage("");
    try {
      await operation();
    } catch (failure) {
      if (isAccessFailure(failure)) onAccessDenied();
      setError(apiMessage(failure));
    } finally {
      setBusy(false);
    }
  }

  const reopen = () =>
    run(async () => {
      await api.serviceRequests!.reopen(summary.id, summary.version);
      done("Request reopened.");
    });

  const assign = (assigneeId: string) =>
    void run(async () => {
      await api.serviceRequests!.assign(summary.id, summary.version, assigneeId);
      done("Assignee changed.");
    });

  const unlink = (type: RecordType, recordId: string, label: string) => {
    if (type === "QUOTE") {
      setMessage("");
      setError("");
      setRemovingQuote({ id: recordId, label });
      return;
    }
    if (!window.confirm(`Remove ${label} from ${summary.reference}? The record itself is kept.`))
      return;
    void run(async () => {
      await api.serviceRequests!.unlink(summary.id, summary.version, type, recordId);
      done(`Removed ${label} from the request.`);
    });
  };

  const createContact = (confirmNew: boolean) => {
    if (
      !window.confirm(
        `Create "${summary.customerName}" as a new contact in the Xero organisation of ${summary.entityName}?`,
      )
    )
      return;
    void run(async () => {
      const result = await api.serviceRequests!.createContact(
        summary.id,
        summary.version,
        confirmNew,
      );
      if (result.outcome === "MATCHES_FOUND") {
        setMatches(result.matches);
        return;
      }
      setMatches(null);
      done(
        result.outcome === "CREATED"
          ? "Customer created in Xero and linked."
          : "Linked to the existing Xero contact.",
      );
    });
  };

  const linkMatch = (contactId: string) =>
    void run(async () => {
      // Resolving first records the contact against this entity's current Xero connection.
      await api.resolveScheduleContact(entityId, contactId);
      await api.serviceRequests!.save(summary.id, {
        entityId,
        customerName: summary.customerName,
        contactDetails: detail.contactDetails,
        contactFields: detail.contactFields,
        siteAddress: summary.siteAddress,
        issueDescription: summary.issueDescription,
        notes: detail.notes,
        source: detail.source,
        equipmentNote: detail.equipmentNote,
        preferredDate: detail.preferredDate,
        ownerId: summary.owner?.id ?? null,
        xeroContactId: contactId,
        version: summary.version,
      });
      setMatches(null);
      done("Linked to the existing Xero contact.");
    });

  function book() {
    onBookVisit({
      requestId: summary.id,
      reference: summary.reference,
      entityId,
      customerName: summary.customerName,
      contactDetails: detail.contactDetails,
      siteAddress: summary.siteAddress,
      description: summary.issueDescription,
      contact: detail.contact
        ? { id: detail.contact.id, name: detail.contact.name ?? summary.customerName }
        : null,
    });
  }

  const bookingIsNext =
    access.schedule &&
    (summary.nextAction === "ARRANGE_ASSESSMENT" || summary.nextAction === "BOOK_VISIT");
  const acceptedQuotes = detail.quotes.filter(
    (quote) => quote.xeroStatus === "ACCEPTED" && quote.stage === "TO_SCHEDULE",
  );

  function nextAction() {
    if (summary.nextAction === "CREATE_JOB" && !readOnly && entity && acceptedQuotes.length)
      return acceptedQuotes.map((quote) => (
        <CreateQuoteJobAction
          key={quote.id}
          api={api}
          entityId={entityId}
          quoteId={quote.id}
          quoteNumber={quote.quoteNumber}
          profile={profile}
          onAccessDenied={onAccessDenied}
          onCreate={() => setJobQuote(quote.id)}
          onOpenQuote={access.openQuotes ? () => onOpenQuote(entityId, quote.id) : undefined}
        />
      ));
    if (summary.nextAction === "CREATE_JOB")
      return (
        <>
          {actionLabels.CREATE_JOB}
          <p className="supporting">
            {readOnly
              ? "You do not have access to change this request."
              : "The accepted quote is not available. Sync or link it to this request."}
          </p>
        </>
      );
    return (
      <RequestNextAction
        key={summary.nextAction}
        detail={detail}
        readOnly={readOnly}
        access={access}
        canEditQuotes={canEditQuotes}
        handlers={{
          onBook: book,
          onDraftQuote: () => setDrafting(true),
          ...(preparations.length && !closed ? { onQuoteDetails: () => setPreparing(true) } : {}),
          onCloseRequest: () => setDialog("close"),
          onOpenQuote: (id, edit) => onOpenQuote(entityId, id, edit),
          onOpenVworkJob: (id) => onOpenVworkJob(entityId, id),
          onOpenSchedule: (id) => onOpenSchedule(entityId, id),
          ...(onScheduleJob
            ? {
                onScheduleJob: (job) =>
                  onScheduleJob({
                    id: job.id,
                    entityId,
                    label: job.reference || job.vworkJobId,
                    customerName: summary.customerName,
                    description: summary.issueDescription,
                    schedulingStatus: "Not scheduled",
                  }),
              }
            : {}),
        }}
      />
    );
  }

  return (
    <section aria-labelledby="request-heading">
      {back}
      <PageHeader
        title={`${summary.reference} · ${summary.customerName}`}
        headingId="request-heading"
        context={
          <>
            <strong>{summary.entityName}</strong> · {summary.siteAddress}
          </>
        }
        actions={
          <>
            {!readOnly && !closed ? (
              <>
                {bookingIsNext ? null : (
                  <button type="button" onClick={book}>
                    Book assessment visit
                  </button>
                )}
                <button type="button" onClick={() => setDialog("link")}>
                  {capabilities.link ? "Link a record" : "Link an appointment"}
                </button>
              </>
            ) : null}
            {(!closed && capabilities.edit) ||
            capabilities.close ||
            capabilities.reopen ||
            capabilities.delete ? (
              <ResponsiveSecondaryActions>
                {!closed && capabilities.edit ? (
                  <button type="button" onClick={() => setDialog("edit")}>
                    Edit request
                  </button>
                ) : null}
                {capabilities.close ? (
                  <button type="button" onClick={() => setDialog("close")}>
                    Close request
                  </button>
                ) : null}
                {capabilities.reopen ? (
                  <button type="button" disabled={busy} onClick={() => void reopen()}>
                    Reopen request
                  </button>
                ) : null}
                {capabilities.delete ? (
                  <button type="button" className="danger" onClick={() => setDialog("delete")}>
                    Delete request
                  </button>
                ) : null}
              </ResponsiveSecondaryActions>
            ) : null}
          </>
        }
      />
      {resource.error ? (
        <Failure error={resource.error} onRetry={resource.refresh} label="Retry request" />
      ) : null}
      {error ? (
        <p role="alert" className="notice error">
          {error}
        </p>
      ) : null}
      {message ? <Notice tone="success">{message}</Notice> : null}

      <div className="card request-section">
        <RequestProgress status={summary.status} closeReason={detail.closeReason} />
        <dl className="request-facts">
          <div>
            <dt>Status</dt>
            <dd>
              <span className="badge information">{statusLabels[summary.status]}</span>
              <span className="supporting"> {daysText(summary.daysInStatus)}</span>
            </dd>
          </div>
          <div>
            <dt>Next action</dt>
            <dd>{nextAction()}</dd>
          </div>
          <div>
            <dt>Assignee</dt>
            <dd>
              {closed || readOnly ? (
                who(summary)
              ) : (
                <AssigneePicker
                  api={api}
                  entityId={entityId}
                  assignee={summary.actionOwner}
                  disabled={busy}
                  onChange={assign}
                />
              )}
            </dd>
          </div>
          <div>
            <dt>Request owner</dt>
            <dd>{summary.owner?.name ?? "Unassigned"}</dd>
          </div>
        </dl>
        {summary.flags.length ? (
          <p className="status-group">
            {summary.flags.map((flag) => (
              <span key={flag} className={`badge ${flag === "OVERDUE" ? "error" : "warning"}`}>
                {flagLabels[flag]}
              </span>
            ))}
          </p>
        ) : null}
        {closed ? (
          <p>
            Closed {formatFetchTime(detail.closedAt)}:{" "}
            {detail.closeReason ? closeReasonLabels[detail.closeReason] : "No reason recorded"}.{" "}
            {detail.closingNote}
          </p>
        ) : null}
      </div>

      <RequestDetails
        detail={detail}
        busy={busy}
        matches={readOnly ? null : matches}
        onCreateContact={createContact}
        onLinkMatch={linkMatch}
      />
      <RequestRecords
        detail={detail}
        timeline={timeline}
        busy={busy}
        onUnlink={unlink}
        onOpenQuote={onOpenQuote}
        onOpenVworkJob={onOpenVworkJob}
        onOpenSchedule={onOpenSchedule}
        onOpenRequest={onOpenRequest}
        canEditQuotes={canEditQuotes}
        {...(preparations.length && !readOnly && !closed
          ? { onEditPreparation: () => setPreparing(true) }
          : {})}
        // Creating a quote follows Quotes access, not request editing: the server sets canCreate.
        quoteAction={
          <DraftQuoteActions
            api={api}
            detail={detail}
            onDirty={onDirty}
            onAccessDenied={onAccessDenied}
            onStale={resource.revalidate}
            onCreated={() => done("Draft quote created in Xero.")}
          />
        }
      />

      {!readOnly && drafting && detail.draftQuote ? (
        <DraftQuoteDialog
          api={api}
          detail={detail}
          onDirty={onDirty}
          onStale={resource.revalidate}
          onAccessDenied={onAccessDenied}
          onClose={() => setDrafting(false)}
          onCreated={() => {
            setDrafting(false);
            done("Draft quote created in Xero.");
          }}
        />
      ) : null}
      {!readOnly && dialog === "edit" ? (
        <ServiceRequestForm
          api={api}
          entities={entities}
          entityId={entityId}
          existing={detail}
          onOpenRequest={(id) => {
            setDialog(null);
            onOpenRequest(id);
          }}
          onDirty={onDirty}
          onAccessDenied={onAccessDenied}
          onClose={() => setDialog(null)}
          onSaved={() => done("Request saved.")}
        />
      ) : null}
      {!readOnly && dialog === "link" ? (
        <LinkRecordDialog
          api={api}
          request={detail}
          appointmentsOnly={!capabilities.link}
          onClose={() => setDialog(null)}
          onLinked={() => done("Record linked.")}
          onAccessDenied={onAccessDenied}
        />
      ) : null}
      {!readOnly && removingQuote ? (
        <RemoveQuoteDialog
          api={api}
          request={detail}
          quote={removingQuote}
          onClose={() => setRemovingQuote(null)}
          onRemoved={() => {
            setRemovingQuote(null);
            done(`Removed ${removingQuote.label} from the request.`);
          }}
          onFailed={resource.revalidate}
          onAccessDenied={onAccessDenied}
        />
      ) : null}
      {!readOnly && dialog === "close" ? (
        <CloseRequestDialog
          api={api}
          request={detail}
          onClose={() => setDialog(null)}
          onClosed={() => done("Request closed.")}
          onAccessDenied={onAccessDenied}
        />
      ) : null}
      {!readOnly && dialog === "delete" ? (
        <DeleteRequestDialog
          api={api}
          request={summary}
          onClose={() => setDialog(null)}
          onDeleted={onDeleted}
          onAccessDenied={onAccessDenied}
        />
      ) : null}
    </section>
  );
}

function CreateQuoteJobAction({
  api,
  entityId,
  quoteId,
  quoteNumber,
  profile,
  onAccessDenied,
  onCreate,
  onOpenQuote,
}: {
  api: DashboardApi;
  entityId: string;
  quoteId: string;
  quoteNumber: string;
  profile: Profile;
  onAccessDenied(): void;
  onCreate(): void;
  onOpenQuote?: (() => void) | undefined;
}) {
  const load = useCallback(
    async (signal: AbortSignal) => {
      try {
        return await api.workItem(entityId, quoteId, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entityId, quoteId, onAccessDenied],
  );
  const resource = useResource(
    JSON.stringify(["request-quote-action", profile.subject, profile.role, entityId, quoteId]),
    load,
  );
  if (resource.error)
    return (
      <Failure
        error={resource.error}
        onRetry={resource.refresh}
        label={`Retry quote ${quoteNumber}`}
      />
    );
  if (!resource.data) return <p className="supporting">Checking quote {quoteNumber}…</p>;
  if (!resource.data.allowedActions.includes("CREATE_JOB"))
    return onOpenQuote ? (
      <button type="button" className="next-action" onClick={onOpenQuote}>
        <NextActionLabel>Open quote {quoteNumber}</NextActionLabel>
      </button>
    ) : (
      <p className="supporting">You cannot create the job for {quoteNumber}.</p>
    );
  return (
    <button type="button" className="primary next-action" onClick={onCreate}>
      <NextActionLabel>Create vWork job for {quoteNumber}</NextActionLabel>
    </button>
  );
}
