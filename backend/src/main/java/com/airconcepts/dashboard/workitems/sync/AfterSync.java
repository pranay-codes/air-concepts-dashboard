package com.airconcepts.dashboard.workitems.sync;

import java.util.UUID;

/** Work to do from local data once an entity's sync has run. A failure here never fails the sync. */
public interface AfterSync {
  void synced(UUID entity);
}
