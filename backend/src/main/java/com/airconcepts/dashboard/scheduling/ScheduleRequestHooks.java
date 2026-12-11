package com.airconcepts.dashboard.scheduling;

import com.airconcepts.dashboard.security.CurrentUser;
import java.util.UUID;

/**
 * What a schedule change means for a service request (SR-FR-07, 12). Scheduling declares the need and the service request
 * package implements it, so scheduling does not depend on requests. Calls run inside the scheduling transaction.
 */
public interface ScheduleRequestHooks {
  /** Throws unless the caller may schedule onto this open request of this entity. */
  void requireLinkable(CurrentUser user, UUID entity, UUID request);

  /** A quote was linked to one of the request's visits. */
  void quoteLinked(CurrentUser user, UUID entity, UUID request, UUID quote);

  /** One of the request's appointments was created or changed. */
  void changed(UUID request);

  ScheduleRequestHooks NONE = new ScheduleRequestHooks() {
    @Override public void requireLinkable(CurrentUser user, UUID entity, UUID request) {}
    @Override public void quoteLinked(CurrentUser user, UUID entity, UUID request, UUID quote) {}
    @Override public void changed(UUID request) {}
  };
}
