package com.airconcepts.dashboard.config;

import com.airconcepts.dashboard.forecast.sync.ForecastDocumentRepository;
import com.airconcepts.dashboard.forecast.sync.ForecastSyncService;
import com.airconcepts.dashboard.security.ModulePermissionService;
import com.airconcepts.dashboard.sync.WorkflowSyncService;
import com.airconcepts.dashboard.workitems.sync.GreenLineSyncRunRepository;
import com.airconcepts.dashboard.workitems.sync.GreenLineSyncService;
import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** GL-SYNC-10: the combined sync runs off the request thread. Its lanes are private so no other Spring executor changes. */
@Configuration
public class WorkflowSyncConfig {
  @Bean WorkflowSyncService workflowSyncService(ModulePermissionService permissions, GreenLineSyncService workflow, ForecastSyncService forecast,
      GreenLineSyncRunRepository workflowRuns, ForecastDocumentRepository forecastRuns, Clock clock) {
    return new WorkflowSyncService(permissions, workflow, forecast, workflowRuns, forecastRuns, clock,
        lane("workflow-sync"), lane("forecast-sync"));
  }

  private static ExecutorService lane(String name) {
    return Executors.newSingleThreadExecutor(Thread.ofPlatform().name(name).daemon().factory());
  }
}
