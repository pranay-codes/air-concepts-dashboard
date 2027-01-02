import { Button, Link } from "../ui/Action";
import { hasFullAccess } from "../api/contracts";
import { Footer } from "../ui/Footer";
import type { ScheduleChoice } from "../scheduling/contracts";
import { NewRequestButton } from "../servicerequests/NewRequestButton";
import { lazy, Suspense, useCallback, useEffect, useLayoutEffect, useRef, useState } from "react";
import { ApiError, isAccessFailure } from "../api/client";
import type { Entity, Profile } from "../api/contracts";
import type { DashboardApi } from "../api/dashboard";
import { useResource } from "../api/useResource";
import { Invoices } from "../invoices/Invoices";
import { SyncRevisionContext, useRevalidateOn } from "../sync/syncRevision";
import { SyncWorkflowsControl, SyncWorkflowsFeedback } from "../sync/SyncWorkflows";
import { useWorkflowSync } from "../sync/useWorkflowSync";
import { Failure, Loading, Notice, roleNames } from "../ui/Feedback";
import { formatFetchTime } from "../ui/format";
import { useMediaQuery } from "../ui/useMediaQuery";
import { EntitySelector } from "./EntitySelector";
import { RequestNavigationContext, type RequestBooking } from "../servicerequests/navigation";
import { Toaster } from "../ui/toast/Toaster";
import { InvoiceNavigationContext } from "../invoices/navigation";
import type { EffectiveModule } from "../settings/permissionContracts";

const Settings = lazy(() => import("../settings/Settings"));
const Scheduling = lazy(() => import("../scheduling/Scheduling"));
const ServiceRequests = lazy(() =>
  import("../servicerequests/ServiceRequests").then((module) => ({
    default: module.ServiceRequests,
  })),
);
const Forecast = lazy(() => import("../forecast/Forecast"));
const JobsList = lazy(() =>
  import("../workitems/JobsList").then((module) => ({ default: module.JobsList })),
);
const DirectorOverview = lazy(() =>
  import("../workitems/DirectorOverview").then((module) => ({
    default: module.DirectorOverview,
  })),
);
const VworkJobs = lazy(() =>
  import("../vworkjobs/VworkJobs").then((module) => ({ default: module.VworkJobs })),
);
const MyWork = lazy(() =>
  import("../workitems/MyWork").then((module) => ({ default: module.MyWork })),
);
const destinations = [
  ["overview", "Overview"],
  ["mywork", "My Work"],
  ["requests", "Requests"],
  ["invoices", "Invoices"],
  ["jobs", "Quotes"],
  ["vworkjobs", "vWork jobs"],
  ["forecast", "Forecast"],
  ["scheduling", "Scheduling"],
  ["settings", "Settings"],
] as const;
type Route = (typeof destinations)[number][0];
type Target = { route: Route; entityId: string; id: string };
type Location = { route: Route; entityId?: string; id?: string; allRequests?: boolean };
function readLocation(): Location {
  const [page, entityId, id, extra] = window.location.pathname.slice(1).split("/");
  const route = destinations.find(([key]) => key === page)?.[0];
  if (!route || extra !== undefined) {
    return {
      route: new URLSearchParams(window.location.search).has("xeroAttempt") ? "settings" : "mywork",
    };
  }
  const valid = (part?: string) => Boolean(part && /^[a-zA-Z0-9_-]+$/.test(part));
  return {
    route,
    entityId: valid(entityId) ? entityId : undefined,
    id: valid(entityId) && valid(id) ? id : undefined,
    allRequests: route === "requests" && Boolean(id) && window.history.state?.allRequests === true,
  };
}
function pathFor({ route, entityId, id }: Location) {
  return (
    "/" +
    [route, entityId, id]
      .filter((part): part is string => Boolean(part))
      .map(encodeURIComponent)
      .join("/")
  );
}
interface Props {
  api: DashboardApi;
  profile: Profile;
  entities: Entity[];
  onSignOut(): void;
  onAccessDenied(): void;
  onEntitiesChanged(): void;
}
const preference = (subject: string) => `uc5.entity.v1:${subject}`;
function remembered(profile: Profile, entities: Entity[]): string | null {
  try {
    const stored: unknown = JSON.parse(localStorage.getItem(preference(profile.subject)) ?? "null");
    if (
      stored &&
      typeof stored === "object" &&
      "entityId" in stored &&
      typeof stored.entityId === "string" &&
      entities.some((entity) => entity.id === stored.entityId)
    )
      return stored.entityId;
  } catch {
    /* A preference is optional; never relax authorised selection. */
  }
  return entities[0]?.id ?? null;
}
export function Workspace(props: Props) {
  const load = useCallback(
    (signal: AbortSignal) => props.api.effectiveModules(signal),
    [props.api],
  );
  const resource = useResource(`permissions:${props.profile.subject}`, load);
  const revalidatePermissions = resource.revalidate;
  useEffect(() => {
    const refresh = () => revalidatePermissions();
    window.addEventListener("focus", refresh);
    const timer = window.setInterval(refresh, 30000);
    return () => {
      window.removeEventListener("focus", refresh);
      window.clearInterval(timer);
    };
  }, [revalidatePermissions]);
  if (!resource.data && resource.status === "error")
    return <Failure error={resource.error} onRetry={resource.refresh} />;
  if (!resource.data) return <Loading label="Loading permissions…" />;
  if (!resource.data.some((module) => module.level !== "NO_ACCESS"))
    return (
      <>
        <main>
          <Notice tone="warning">
            You do not have access to any dashboard pages. Ask a Director to update your
            permissions.
          </Notice>
          <Button variant="tertiary" onClick={props.onSignOut}>
            Sign out
          </Button>
        </main>
        <Footer />
      </>
    );
  // Remount screen state when grants change so previously loaded protected data is discarded.
  const permissionKey = JSON.stringify(
    [...resource.data].sort((a, b) => a.id.localeCompare(b.id)).map(({ id, level }) => [id, level]),
  );
  return <WorkspaceContent key={permissionKey} {...props} modules={resource.data} />;
}
function WorkspaceContent({
  api,
  profile,
  entities,
  onSignOut,
  onAccessDenied,
  onEntitiesChanged,
  modules,
}: Props & { modules: EffectiveModule[] }) {
  const [choice, setChoice] = useState(() => ({
    subject: profile.subject,
    id: remembered(profile, entities),
    generation: 0,
  }));
  if (choice.subject !== profile.subject)
    setChoice({
      subject: profile.subject,
      id: remembered(profile, entities),
      generation: choice.generation + 1,
    });
  const [location, setLocation] = useState(readLocation);
  useLayoutEffect(() => {
    if (
      hasFullAccess(profile.role) &&
      window.location.pathname === "/" &&
      new URLSearchParams(window.location.search).has("xeroAttempt")
    ) {
      window.history.replaceState(window.history.state, "", "/settings" + window.location.search);
    }
  }, [profile.role]);
  const mobile = useMediaQuery("(width < 48rem)");
  const [more, setMore] = useState(false);
  const moreButton = useRef<HTMLButtonElement>(null);
  const moduleFor: Record<Route, string> = {
    overview: "overview",
    mywork: "mywork",
    requests: "requests",
    invoices: "invoices",
    jobs: "quotes",
    vworkjobs: "vwork_jobs",
    forecast: "forecast",
    scheduling: "scheduling",
    settings: "settings",
  };
  const permitted = destinations.filter(
    ([key]) =>
      modules.some((module) => module.id === moduleFor[key] && module.level !== "NO_ACCESS") &&
      (key !== "requests" || Boolean(api.serviceRequests)) &&
      (key !== "settings" || hasFullAccess(profile.role)),
  );
  const route = permitted.some(([key]) => key === location.route)
    ? location.route
    : (permitted[0]?.[0] ?? "mywork");
  const unavailable = Boolean(
    location.entityId &&
    (location.entityId !== "__all__" || location.id) &&
    !entities.some((entity) => entity.id === location.entityId),
  );
  const activeChoice =
    !unavailable && route === location.route
      ? ((location.allRequests ? "__all__" : location.entityId) ?? choice.id)
      : choice.id;
  const pending =
    route === location.route && !unavailable && location.id && location.entityId
      ? { route, id: location.id, entityId: location.entityId }
      : null;
  const [collapsed, setCollapsed] = useState(false);
  const shell = useRef<HTMLDivElement>(null);
  const navigation = useRef<HTMLElement>(null);
  // Bottom action bars sit above the fixed mobile navigation, whose height grows when labels wrap.
  useLayoutEffect(() => {
    const nav = navigation.current;
    const root = shell.current;
    if (!nav || !root) return;
    const measure = () =>
      root.style.setProperty("--bottom-nav-height", `${nav.getBoundingClientRect().height}px`);
    measure();
    if (typeof ResizeObserver === "undefined") return;
    const observer = new ResizeObserver(measure);
    observer.observe(nav);
    return () => observer.disconnect();
  }, [mobile]);
  const [dirty, setDirty] = useState(false);
  const [startRequest, setStartRequest] = useState(false);
  const [requestLaunch, setRequestLaunch] = useState(0);
  const [origin, setOrigin] = useState<{ route: Route; index: number } | null>(null);

  const [booking, setBooking] = useState<RequestBooking | null>(null);
  const [jobBooking, setJobBooking] = useState<ScheduleChoice | null>(null);
  // The quote "Edit" was chosen for, so its page opens in the editor.
  const [editQuote, setEditQuote] = useState<string | null>(null);
  const [accessError, setAccessError] = useState<unknown>(null);
  const aggregate =
    route === "scheduling" ||
    (activeChoice === "__all__" &&
      (route === "mywork" ||
        route === "requests" ||
        route === "forecast" ||
        (route === "overview" && hasFullAccess(profile.role))));
  const selected = aggregate
    ? undefined
    : (entities.find((entity) => entity.id === activeChoice) ?? entities[0]);
  const entityId = selected?.id;
  const settingsPermission =
    modules.find((module) => module.id === "settings")?.level ?? "NO_ACCESS";
  const canSeeConnections = settingsPermission !== "NO_ACCESS";
  const canSync = modules.some(
    (module) =>
      (module.id === "requests" || module.id === "forecast") && module.level === "READ_WRITE",
  );
  const sync = useWorkflowSync({
    api,
    entities,
    inView: canSync ? (aggregate ? entities : selected ? [selected] : []) : [],
    onAccessDenied,
  });
  // Pages reload when a sync finishes, but never underneath unsaved changes.
  const [pageRevisions, setPageRevisions] = useState(sync.revisions);
  if (!dirty && pageRevisions !== sync.revisions) setPageRevisions(sync.revisions);
  const loadConnection = useCallback(
    async (signal: AbortSignal) => {
      if (!entityId) throw new ApiError(400, "INVALID_REQUEST");
      try {
        return await api.connection(entityId, signal);
      } catch (error) {
        if (!signal.aborted && isAccessFailure(error)) onAccessDenied();
        throw error;
      }
    },
    [api, entityId, onAccessDenied],
  );
  const connection = useResource(
    `${profile.subject}:${entityId ?? "none"}`,
    loadConnection,
    Boolean(entityId && canSeeConnections),
  );
  useRevalidateOn(sync.revisions, entityId ?? null, connection.revalidate);
  useEffect(() => {
    let current: AbortController | undefined;
    const check = () => {
      current?.abort();
      const controller = new AbortController();
      current = controller;
      api
        .me(controller.signal)
        .then((fresh) => {
          if (controller.signal.aborted) return;
          setAccessError(null);
          if (fresh.subject !== profile.subject || fresh.role !== profile.role) onAccessDenied();
        })
        .catch((error) => {
          if (controller.signal.aborted) return;
          if (isAccessFailure(error)) onAccessDenied();
          else setAccessError(error);
        });
    };
    window.addEventListener("focus", check);
    return () => {
      window.removeEventListener("focus", check);
      current?.abort();
    };
  }, [api, profile.subject, profile.role, onAccessDenied]);
  const historyIndex = useRef(Number(window.history.state?.workspaceIndex ?? 0));
  const restoring = useRef(false);
  useEffect(() => {
    const pop = () => {
      const index = Number(window.history.state?.workspaceIndex ?? 0);
      if (restoring.current) {
        restoring.current = false;
        return;
      }
      if (
        index !== historyIndex.current &&
        dirty &&
        !window.confirm("Discard unsaved changes before leaving this page?")
      ) {
        restoring.current = true;
        window.history.go(historyIndex.current - index);
        return;
      }
      if (index !== historyIndex.current) {
        setDirty(false);
        setBooking(null);
        setJobBooking(null);
        setMore(false);
      }
      historyIndex.current = index;
      setLocation(readLocation());
    };
    const unload = (event: BeforeUnloadEvent) => {
      if (!dirty) return;
      event.preventDefault();
      event.returnValue = "";
    };
    window.addEventListener("popstate", pop);
    window.addEventListener("beforeunload", unload);
    return () => {
      window.removeEventListener("popstate", pop);
      window.removeEventListener("beforeunload", unload);
    };
  }, [dirty]);
  function go(next: Location, replace = false) {
    const path = pathFor(next);
    if (window.location.pathname !== path || window.location.search) {
      if (replace)
        window.history.replaceState(
          { workspaceIndex: historyIndex.current, allRequests: next.allRequests },
          "",
          path,
        );
      else
        window.history.pushState(
          { workspaceIndex: ++historyIndex.current, allRequests: next.allRequests },
          "",
          path,
        );
    }
    setLocation(next);
  }
  function navigate(next: Route) {
    if (dirty && !window.confirm("Discard unsaved changes before leaving this page?")) return false;
    setOrigin(null);
    setDirty(false);
    setMore(false);
    go({ route: next, entityId: activeChoice ?? undefined });
    document.getElementById("workspace-main")?.focus();
    return true;
  }
  /** Leaves a request for the scheduling form, keeping the way back to it. */
  function scheduleFromRequest() {
    if (navigate("scheduling"))
      setOrigin({ route: "requests", index: Number(window.history.state?.workspaceIndex ?? 0) });
  }
  const currentRoute = route;
  function openTarget(next: Target) {
    if (!entities.some((entity) => entity.id === next.entityId)) return false;
    if (dirty && !window.confirm("Discard unsaved changes before leaving this page?")) return false;
    setDirty(false);
    setEditQuote(null);
    go(next);
    // Remember where a record was opened from, so it can be returned to rather than to its own list.
    setOrigin(
      next.route !== route
        ? { route, index: Number(window.history.state?.workspaceIndex ?? 0) }
        : null,
    );
    document.getElementById("workspace-main")?.focus();
    return true;
  }
  function openQuote(entity: string, id: string, edit = false) {
    if (openTarget({ route: "jobs", entityId: entity, id }) && edit) setEditQuote(id);
  }
  function recordChanged(id: string | null, entity: string | undefined) {
    if (!id) setEditQuote(null);
    go(
      {
        route,
        entityId: entity ?? activeChoice ?? undefined,
        id: id ?? undefined,
        allRequests: Boolean(id) && route === "requests" && aggregate,
      },
      !id,
    );
  }
  const targetFor = (wanted: Route) =>
    pending && pending.route === wanted && pending.entityId === entityId ? pending.id : null;
  const openVworkJob = (entity: string, id: string) =>
    openTarget({ route: "vworkjobs", entityId: entity, id });
  const requestNavigation =
    api.serviceRequests && permitted.some(([key]) => key === "requests")
      ? {
          openRequest: (entity: string, id: string) =>
            openTarget({ route: "requests", entityId: entity, id }),
          openQuote: (entity: string, id: string) => openQuote(entity, id),
          ...(permitted.some(([key]) => key === "scheduling")
            ? {
                openSchedule: (entity: string, id: string) =>
                  void openTarget({ route: "scheduling", entityId: entity, id }),
              }
            : {}),
        }
      : null;
  const invoiceNavigation = permitted.some(([key]) => key === "invoices")
    ? {
        openInvoice: (entity: string, id: string) =>
          openTarget({ route: "invoices", entityId: entity, id }),
      }
    : null;
  const originLabel = origin ? destinations.find(([key]) => key === origin.route)?.[1] : undefined;
  const backToRequest =
    origin?.route === "requests" &&
    route !== "requests" &&
    route !== "invoices" &&
    origin.index === Number(window.history.state?.workspaceIndex ?? 0);
  // Only while the invoice opened from another page is still the current history entry.
  const returnTo =
    origin && originLabel && origin.index === Number(window.history.state?.workspaceIndex ?? 0)
      ? { label: `Back to ${originLabel}`, go: () => window.history.back() }
      : undefined;
  function changeChoice(id: string) {
    go({ route, entityId: id });
    setChoice((current) => ({ ...current, id, generation: current.generation + 1 }));
    try {
      if (id !== "__all__")
        localStorage.setItem(
          preference(profile.subject),
          JSON.stringify({ version: 1, entityId: id }),
        );
    } catch {
      /* The current selection remains valid when storage is unavailable. */
    }
  }
  const requestQuickAction =
    !unavailable &&
    api.serviceRequests &&
    entities.length > 0 &&
    modules.some((module) => module.id === "requests" && module.level === "READ_WRITE") ? (
      <NewRequestButton
        onClick={() => {
          if (dirty && !window.confirm("Discard unsaved changes before leaving this page?")) return;
          setDirty(false);
          setMore(false);
          setStartRequest(true);
          setRequestLaunch((value) => value + 1);
          go({ route: "requests", entityId: activeChoice ?? undefined });
        }}
      />
    ) : null;
  return (
    <div ref={shell} className={`workspace-shell${collapsed ? " navigation-collapsed" : ""}`}>
      <Link className="skip-link" href="#workspace-main">
        Skip to content
      </Link>
      <Toaster />
      <aside className="sidebar" aria-label="Workspace navigation">
        <div className="brand">
          <strong>Air Concepts</strong>
          <span>{roleNames[profile.role]}</span>
        </div>
        <Button
          className="navigation-toggle"
          aria-expanded={!collapsed}
          onClick={() => setCollapsed((value) => !value)}
        >
          {collapsed ? "Expand navigation" : "Collapse navigation"}
        </Button>
        {!mobile && (
          <nav className="desktop-navigation" aria-label="Main navigation">
            {permitted.map(([key, label]) => (
              <Link
                href={pathFor({ route: key, entityId: activeChoice ?? undefined })}
                key={key}
                aria-current={route === key ? "page" : undefined}
                onNavigate={() => navigate(key)}
              >
                {label}
              </Link>
            ))}
          </nav>
        )}
        {mobile && (
          <nav
            ref={navigation}
            className="mobile-navigation"
            aria-label="Mobile navigation"
            onKeyDown={(event) => {
              if (event.key === "Escape" && more) {
                setMore(false);
                moreButton.current?.focus();
              }
            }}
          >
            {(["overview", "invoices", "mywork"] as const).map((key) => {
              const item = permitted.find(([page]) => page === key);
              return (
                item && (
                  <Link
                    href={pathFor({ route: key, entityId: activeChoice ?? undefined })}
                    key={key}
                    aria-current={route === key ? "page" : undefined}
                    onNavigate={() => navigate(key)}
                  >
                    {item[1]}
                  </Link>
                )
              );
            })}
            <Button
              ref={moreButton}
              aria-expanded={more}
              aria-controls="mobile-more"
              onClick={() => setMore(!more)}
            >
              More
            </Button>
            <div id="mobile-more" className="mobile-more" hidden={!more}>
              {permitted
                .filter(([key]) => key !== "overview" && key !== "invoices" && key !== "mywork")
                .map(([key, label]) => (
                  <Link
                    href={pathFor({ route: key, entityId: activeChoice ?? undefined })}
                    key={key}
                    aria-current={route === key ? "page" : undefined}
                    onNavigate={() => navigate(key)}
                  >
                    {label}
                  </Link>
                ))}
              <div className="mobile-account">
                <p>
                  Signed in as <strong>{profile.displayName}</strong>
                </p>
                <p className="supporting">{roleNames[profile.role]}</p>
                <Button variant="tertiary" onClick={onSignOut}>
                  Sign out
                </Button>
              </div>
            </div>
          </nav>
        )}
        <div className="account-area">
          <p>
            Signed in as <strong>{profile.displayName}</strong>
          </p>
          <p className="supporting">{roleNames[profile.role]}</p>
          <Button variant="tertiary" onClick={onSignOut}>
            Sign out
          </Button>
        </div>
      </aside>
      <div className="workspace-content">
        <header className="context-bar">
          <div className="context-primary">
            {currentRoute === "scheduling" ? (
              <p>
                <strong>All authorised entities</strong> · Scheduling
              </p>
            ) : (
              <EntitySelector
                entities={entities}
                selectedId={aggregate ? "__all__" : (selected?.id ?? null)}
                allowAll={
                  currentRoute === "mywork" ||
                  currentRoute === "requests" ||
                  currentRoute === "overview" ||
                  currentRoute === "forecast"
                }
                onSelect={(id) => {
                  if (dirty && !window.confirm("Discard unsaved changes before switching entity?"))
                    return;
                  setDirty(false);
                  changeChoice(id);
                }}
              />
            )}
            {requestQuickAction}
          </div>
          <div
            className="connection-info"
            hidden={aggregate || !canSeeConnections}
            aria-label="Selected entity Xero connection"
          >
            {connection.status === "loading" ? <p role="status">Checking connection…</p> : null}
            {connection.status === "error" ? (
              <Failure
                error={connection.error}
                onRetry={connection.refresh}
                label="Retry connection"
              />
            ) : null}
            {connection.data ? (
              <details
                className="connection-details"
                onKeyDown={(event) => {
                  if (event.key === "Escape") {
                    event.currentTarget.open = false;
                    event.currentTarget.querySelector("summary")?.focus();
                  }
                }}
              >
                <summary>
                  <span
                    className={`badge ${
                      connection.data.status === "CONNECTED"
                        ? connection.data.errorCode
                          ? "warning"
                          : "success"
                        : connection.data.status === "NEEDS_RECONNECTION"
                          ? "warning"
                          : "error"
                    }`}
                  >
                    {connection.data.status === "CONNECTED"
                      ? connection.data.errorCode
                        ? "Xero needs attention"
                        : "Connected to Xero"
                      : connection.data.status === "NEEDS_RECONNECTION"
                        ? "Needs reconnection"
                        : "Not connected"}
                  </span>
                </summary>
                <div className="connection-details-panel">
                  {connection.data.organisationName ? (
                    <p>{connection.data.organisationName}</p>
                  ) : null}
                  <p className="supporting">
                    Connection last confirmed: {formatFetchTime(connection.data.lastConfirmedAt)}
                  </p>
                </div>
              </details>
            ) : null}
          </div>
          {canSync && <SyncWorkflowsControl sync={sync} />}
        </header>
        <SyncRevisionContext.Provider value={pageRevisions}>
          <RequestNavigationContext.Provider value={requestNavigation}>
            <InvoiceNavigationContext.Provider value={invoiceNavigation}>
              <main id="workspace-main" className="workspace-main" tabIndex={-1}>
                <SyncWorkflowsFeedback held={pageRevisions !== sync.revisions} />
                {backToRequest ? (
                  <Button variant="text" onClick={() => window.history.back()}>
                    ← Back to service request
                  </Button>
                ) : null}
                {accessError ? (
                  <Failure
                    error={accessError}
                    onRetry={onAccessDenied}
                    label="Check access again"
                  />
                ) : null}
                {unavailable ? (
                  <Notice>This organisation is unavailable to your account.</Notice>
                ) : currentRoute === "requests" && entities.length ? (
                  <Suspense fallback={<Loading label="Opening requests…" />}>
                    <ServiceRequests
                      readOnly={
                        modules.find((module) => module.id === "requests")?.level !== "READ_WRITE"
                      }
                      key={`${profile.subject}:${profile.role}:${activeChoice}:${choice.generation}:${requestLaunch}`}
                      api={api}
                      profile={profile}
                      globalCreateAction
                      initialCreate={startRequest}
                      onCreateShown={() => setStartRequest(false)}
                      entity={selected ?? null}
                      entities={entities}
                      target={pending?.route === "requests" ? pending.id : null}
                      onRecordChange={(id, entity) => recordChanged(id, entity)}
                      onDirty={setDirty}
                      onAccessDenied={onAccessDenied}
                      onOpenQuote={openQuote}
                      canEditQuotes={
                        modules.find((module) => module.id === "quotes")?.level === "READ_WRITE"
                      }
                      onOpenVworkJob={openVworkJob}
                      onOpenSchedule={(entity, id) =>
                        openTarget({ route: "scheduling", entityId: entity, id })
                      }
                      onBookVisit={(next) => {
                        setBooking(next);
                        scheduleFromRequest();
                      }}
                      onScheduleJob={(job) => {
                        setJobBooking(job);
                        scheduleFromRequest();
                      }}
                      access={{
                        openQuotes: permitted.some(([key]) => key === "jobs"),
                        openJobs: permitted.some(([key]) => key === "vworkjobs"),
                        openSchedule: permitted.some(([key]) => key === "scheduling"),
                        schedule:
                          modules.find((module) => module.id === "scheduling")?.level ===
                          "READ_WRITE",
                      }}
                    />
                  </Suspense>
                ) : currentRoute === "scheduling" ? (
                  <Suspense fallback={<Loading label="Opening scheduling…" />}>
                    <Scheduling
                      canPrepareQuote={
                        modules.find((module) => module.id === "quotes")?.level === "READ_WRITE"
                      }
                      readOnly={
                        modules.find((module) => module.id === "scheduling")?.level !== "READ_WRITE"
                      }
                      key={`${profile.subject}:${profile.role}:${entities.map((e) => e.id).join(",")}`}
                      api={api}
                      profile={profile}
                      entities={entities}
                      onDirty={setDirty}
                      onAccessDenied={onAccessDenied}
                      onOpenJob={openVworkJob}
                      target={pending?.route === "scheduling" ? pending.id : null}
                      onRecordChange={(id, entity) => recordChanged(id, entity)}
                      booking={booking}
                      jobBooking={jobBooking}
                      onBookingShown={() => {
                        setBooking(null);
                        setJobBooking(null);
                      }}
                    />
                  </Suspense>
                ) : currentRoute === "settings" && hasFullAccess(profile.role) ? (
                  <Suspense fallback={<Loading label="Opening Settings…" />}>
                    <Settings
                      api={api}
                      profile={profile}
                      entities={entities}
                      onDirty={setDirty}
                      onEntitiesChanged={() => {
                        onEntitiesChanged();
                        connection.refresh();
                      }}
                      onAccessDenied={onAccessDenied}
                    />
                  </Suspense>
                ) : currentRoute === "overview" && entities.length ? (
                  <Suspense fallback={<Loading label="Opening Overview…" />}>
                    <DirectorOverview
                      key={`${profile.subject}:${profile.role}`}
                      api={api}
                      profile={profile}
                      entity={selected ?? null}
                      entities={entities}
                      onDirty={setDirty}
                      onAccessDenied={onAccessDenied}
                      onOpenVworkJob={openVworkJob}
                      onSelectEntity={(id) => {
                        setDirty(false);
                        changeChoice(id);
                      }}
                    />
                  </Suspense>
                ) : currentRoute === "mywork" && entities.length ? (
                  <Suspense fallback={<Loading label="Opening My Work…" />}>
                    <MyWork
                      key={`${profile.subject}:${profile.role}`}
                      api={api}
                      profile={profile}
                      entity={selected ?? null}
                      entities={entities}
                      onDirty={setDirty}
                      onAccessDenied={onAccessDenied}
                      onOpenVworkJob={openVworkJob}
                      onOpenSchedule={
                        permitted.some(([key]) => key === "scheduling")
                          ? (entityId, id) => openTarget({ route: "scheduling", entityId, id })
                          : undefined
                      }
                      showPreparation={
                        permitted.some(([key]) => key === "requests") &&
                        permitted.some(([key]) => key === "jobs")
                      }
                      showSync={canSeeConnections}
                      quoteReadOnly={
                        modules.find((module) => module.id === "quotes")?.level !== "READ_WRITE"
                      }
                      onSelectEntity={(id) => {
                        setDirty(false);
                        changeChoice(id);
                      }}
                    />
                  </Suspense>
                ) : currentRoute === "forecast" ? (
                  <Suspense fallback={<Loading label="Opening Forecast…" />}>
                    <Forecast
                      readOnly={
                        modules.find((module) => module.id === "forecast")?.level !== "READ_WRITE"
                      }
                      key={`${profile.subject}:${profile.role}:${aggregate ? "all" : selected?.id}:${choice.generation}`}
                      api={api}
                      profile={profile}
                      entity={selected ?? null}
                      entities={entities}
                      combined={aggregate}
                      onDirty={setDirty}
                      onAccessDenied={onAccessDenied}
                    />
                  </Suspense>
                ) : currentRoute === "jobs" && selected ? (
                  <Suspense fallback={<Loading label="Opening quotes…" />}>
                    <JobsList
                      showSync={canSeeConnections}
                      readOnly={
                        modules.find((module) => module.id === "quotes")?.level !== "READ_WRITE"
                      }
                      key={`${profile.subject}:${profile.role}:${selected.id}:${choice.generation}`}
                      api={api}
                      entity={selected}
                      profile={profile}
                      onAccessDenied={onAccessDenied}
                      onDirty={setDirty}
                      target={targetFor("jobs")}
                      editTarget={editQuote}
                      onRecordChange={(id) => recordChanged(id, entityId)}
                      onOpenVworkJob={
                        permitted.some(([key]) => key === "vworkjobs")
                          ? (id) => openVworkJob(selected.id, id)
                          : undefined
                      }
                    />
                  </Suspense>
                ) : currentRoute === "vworkjobs" && selected ? (
                  <Suspense fallback={<Loading label="Opening vWork jobs…" />}>
                    <VworkJobs
                      canReadQuotes={modules.some(
                        (module) => module.id === "quotes" && module.level !== "NO_ACCESS",
                      )}
                      invoiceAccess={
                        modules.find((module) => module.id === "invoices")?.level ?? "NO_ACCESS"
                      }
                      readOnly={
                        modules.find((module) => module.id === "vwork_jobs")?.level !== "READ_WRITE"
                      }
                      key={`${profile.subject}:${profile.role}:${selected.id}:${choice.generation}`}
                      api={api}
                      entity={selected}
                      profile={profile}
                      target={targetFor("vworkjobs")}
                      onRecordChange={(id) => recordChanged(id, entityId)}
                      onAccessDenied={onAccessDenied}
                      onDirty={setDirty}
                      onOpenInvoice={
                        permitted.some(([key]) => key === "invoices")
                          ? (id) => openTarget({ route: "invoices", entityId: selected.id, id })
                          : undefined
                      }
                      onOpenQuote={
                        permitted.some(([key]) => key === "jobs")
                          ? (id) => openTarget({ route: "jobs", entityId: selected.id, id })
                          : undefined
                      }
                    />
                  </Suspense>
                ) : selected ? (
                  <Invoices
                    readOnly={
                      modules.find((module) => module.id === "invoices")?.level !== "READ_WRITE"
                    }
                    key={`${profile.subject}:${profile.role}:${selected.id}:${choice.generation}`}
                    api={api}
                    entity={selected}
                    profile={profile}
                    onAccessDenied={onAccessDenied}
                    onSettings={() => navigate("settings")}
                    target={targetFor("invoices")}
                    onRecordChange={(id) => recordChanged(id, entityId)}
                    onOpenVworkJob={
                      permitted.some(([key]) => key === "vworkjobs")
                        ? (id) => openVworkJob(selected.id, id)
                        : undefined
                    }
                    onOpenQuote={
                      permitted.some(([key]) => key === "jobs")
                        ? (id) => openTarget({ route: "jobs", entityId: selected.id, id })
                        : undefined
                    }
                    onOpenRequest={
                      api.serviceRequests && permitted.some(([key]) => key === "requests")
                        ? (id) => openTarget({ route: "requests", entityId: selected.id, id })
                        : undefined
                    }
                    returnTo={returnTo}
                  />
                ) : (
                  <>
                    <h1>
                      {currentRoute === "jobs"
                        ? "Quotes"
                        : currentRoute === "vworkjobs"
                          ? "vWork jobs"
                          : currentRoute === "mywork"
                            ? "My Work"
                            : currentRoute === "overview"
                              ? "Overview"
                              : "Invoices"}
                    </h1>
                    <Notice>
                      No entities are available.{" "}
                      {hasFullAccess(profile.role) ? (
                        <Link
                          href={pathFor({ route: "settings", entityId: activeChoice ?? undefined })}
                          onNavigate={() => navigate("settings")}
                        >
                          Add an entity in Settings
                        </Link>
                      ) : (
                        "Ask a Director to configure your entities."
                      )}
                    </Notice>
                  </>
                )}
              </main>
              <Footer />
            </InvoiceNavigationContext.Provider>
          </RequestNavigationContext.Provider>
        </SyncRevisionContext.Provider>
      </div>
    </div>
  );
}
