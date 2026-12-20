package com.airconcepts.dashboard.vwork;

import static org.assertj.core.api.Assertions.assertThat;

import com.airconcepts.dashboard.config.VworkConfig;
import com.airconcepts.dashboard.audit.ProviderAuditRecorder;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class VworkConfigTest {
  private final ApplicationContextRunner context = new ApplicationContextRunner()
      .withUserConfiguration(VworkConfig.class).withBean(Clock.class, Clock::systemUTC)
      .withBean(ProviderAuditRecorder.class, () -> org.mockito.Mockito.mock(ProviderAuditRecorder.class))
      .withBean(VworkConnectionRepository.class, () -> org.mockito.Mockito.mock(VworkConnectionRepository.class));

  @Test void providerIsDisabledUnlessExplicitlySelected() {
    context.run(application -> assertThat(application).doesNotHaveBean(VworkClient.class));
  }
  @Test void mockAndLiveAreSeparateExplicitModes() {
    context.withPropertyValues("dashboard.vwork.mode=mock")
        .run(application -> assertThat(application.getBean(VworkClient.class)).isInstanceOf(MockVworkClient.class));
    context.withPropertyValues("dashboard.vwork.mode=live", "dashboard.vwork.environment=test")
        .run(application -> assertThat(application.getBean(VworkClient.class)).isInstanceOf(VworkLiveClient.class));
  }
  @Test void explicitlySelectedMockRemainsAvailableInHostedProfile() {
    context.withPropertyValues("dashboard.vwork.mode=mock", "spring.profiles.active=hosted")
        .run(application -> assertThat(application.getBean(VworkClient.class)).isInstanceOf(MockVworkClient.class));
  }
}
