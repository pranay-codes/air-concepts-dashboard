package com.airconcepts.dashboard.forecast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.forecast.calc.ForecastDataset;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ForecastGridHighlightServiceTest {
  private final ForecastAccess access=mock(ForecastAccess.class);
  private final ForecastDatasetLoader loader=mock(ForecastDatasetLoader.class);
  private final ForecastGridRepository store=mock(ForecastGridRepository.class);
  private final ForecastNoteRepository notes=mock(ForecastNoteRepository.class);
  private final UUID entity=UUID.randomUUID();
  private final UUID document=UUID.randomUUID();
  private final CurrentUser user=new CurrentUser(UUID.randomUUID().toString(),Role.FINANCIAL_ADMIN);
  private final ForecastGridService service=new ForecastGridService(access,loader,store,mock(ForecastMonthRepository.class),
      new ForecastCalendar(4,Clock.fixed(Instant.parse("2026-12-10T00:00:00Z"),ZoneOffset.UTC)),mock(ForecastAssumptionRepository.class),notes);

  @ParameterizedTest
  @ValueSource(strings={"RED","YELLOW","GREEN","NONE"})
  void def018_savesEachColourAndNoColour(String colour) {
    service.saveHighlight(user,entity,"2026-12","TOTAL:IN",colour);
    verify(access).requireWrite(user,entity);
    verify(store).saveHighlight(entity,UUID.fromString(user.subject()),YearMonth.of(2026,12),"TOTAL:IN",colour);
  }

  @Test void def018_pastMonthsCanBeHighlightedBecauseNoAmountChanges() {
    service.saveHighlight(user,entity,"2026-10","CLOSING","RED");
    verify(store).saveHighlight(entity,UUID.fromString(user.subject()),YearMonth.of(2026,10),"CLOSING","RED");
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings={"BLUE","red"})
  void def018_rejectsAnyOtherColour(String colour) {
    assertThatThrownBy(()->service.saveHighlight(user,entity,"2026-12","OPENING",colour)).isInstanceOf(RuntimeException.class);
    verifyNoInteractions(store);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings={"OTHER","TOTAL:SIDEWAYS","DOCUMENT:IN:not-a-uuid","COMPANY:IN:","OPENING:IN"})
  void def018_rejectsUnknownRows(String rowKey) {
    assertThatThrownBy(()->service.saveHighlight(user,entity,"2026-12",rowKey,"RED")).isInstanceOf(RuntimeException.class);
    verifyNoInteractions(store);
  }

  @Test void def018_documentMustBelongToTheOrganisation() {
    var key="DOCUMENT:OUT:"+document;
    assertThatThrownBy(()->service.saveHighlight(user,entity,"2026-12",key,"RED")).isInstanceOf(RuntimeException.class);
    verifyNoInteractions(store);
    when(notes.targetExists(entity,"DOCUMENT",document)).thenReturn(true);
    service.saveHighlight(user,entity,"2026-12",key,"RED");
    verify(store).saveHighlight(entity,UUID.fromString(user.subject()),YearMonth.of(2026,12),key,"RED");
  }

  @Test void def018_companyMustBeKnownToTheOrganisation() {
    var key="COMPANY:IN:Acme: North";
    assertThatThrownBy(()->service.saveHighlight(user,entity,"2026-12",key,"GREEN")).isInstanceOf(RuntimeException.class);
    when(notes.companyExists(entity,"Acme: North")).thenReturn(true);
    service.saveHighlight(user,entity,"2026-12",key,"GREEN");
    verify(store).saveHighlight(entity,UUID.fromString(user.subject()),YearMonth.of(2026,12),key,"GREEN");
  }

  @Test void def018_refusedRoleNeverReachesStorage() {
    when(access.requireWrite(user,entity)).thenThrow(new IllegalStateException("denied"));
    assertThatThrownBy(()->service.saveHighlight(user,entity,"2026-12","OPENING","RED")).hasMessage("denied");
    verifyNoInteractions(store,notes);
  }

  @Test void def018_gridReturnsSavedHighlightsByRowAndMonth() {
    when(loader.load(any(),any())).thenReturn(mock(ForecastDataset.class));
    var month=YearMonth.of(2026,12);
    when(store.highlights(entity,month,month.plusMonths(1))).thenReturn(List.of(
        new ForecastGridRepository.Highlight("OPENING",month,"RED"),
        new ForecastGridRepository.Highlight("OPENING",month.plusMonths(1),"GREEN")));
    var grid=service.grid(user,entity,"2026-12",2);
    assertThat(grid.highlights()).isEqualTo(Map.of("OPENING",Map.of("2026-12","RED","2027-01","GREEN")));
  }
}
