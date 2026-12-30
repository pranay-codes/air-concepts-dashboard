package com.airconcepts.dashboard.vwork;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.security.*;
import com.airconcepts.dashboard.vwork.VworkJobTypeTemplatesService.Choice;
import com.airconcepts.dashboard.web.ApiFailure;
import com.airconcepts.dashboard.workitems.settings.GreenLineSettingsRepository;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

class VworkJobTypeTemplatesServiceTest {
  final UUID entity = UUID.randomUUID(), actor = UUID.randomUUID();
  final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  final VworkTemplatesRepository templates = mock(VworkTemplatesRepository.class);
  final GreenLineSettingsRepository settings = mock(GreenLineSettingsRepository.class);
  final VworkJobTypeTemplatesService service = new VworkJobTypeTemplatesService(jdbc, templates, settings);

  @Test void fr01_onlyADirectorChoosesTemplates() {
    for (var role : List.of(Role.FINANCIAL_ADMIN, Role.STANDARD_USER))
      assertThatThrownBy(() -> service.save(new CurrentUser(actor.toString(), role), entity, new Choice("1", "2"))).isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(jdbc, templates);
  }
  @Test void fr01_aTemplateMustBeAssignedToThisEntity() {
    when(settings.lockActor(actor)).thenReturn(Optional.of(Role.DIRECTOR));
    when(settings.lockEntity(entity)).thenReturn(true);
    when(templates.read(entity)).thenReturn(List.of(new VworkTemplatesRepository.Template("1", true)));
    var director = new CurrentUser(actor.toString(), Role.DIRECTOR);
    assertThatThrownBy(() -> service.save(director, entity, new Choice("1", "2"))).isInstanceOfSatisfying(ApiFailure.class,
        f -> assertThat(f.code()).isEqualTo("VWORK_TEMPLATES_INVALID"));
    verify(jdbc, never()).update(anyString(), any(Object[].class));
    assertThat(service.save(director, entity, new Choice("1", null))).isEqualTo(new Choice("1", null));
  }
}
