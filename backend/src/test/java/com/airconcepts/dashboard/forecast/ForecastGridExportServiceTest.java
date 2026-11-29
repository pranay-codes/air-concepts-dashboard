package com.airconcepts.dashboard.forecast;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.Entity;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import java.io.ByteArrayInputStream;
import java.time.*;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class ForecastGridExportServiceTest {
  @Test void frUc04_exportUsesOnlyAuthorisedEntityAndRequestedStartMonth() throws Exception {
    var entity=UUID.randomUUID(); var user=new CurrentUser(UUID.randomUUID().toString(),Role.DIRECTOR);
    var access=mock(ForecastAccess.class);var grids=mock(ForecastGridService.class);var repository=mock(ForecastExportRepository.class);
    when(access.requireRead(user,entity)).thenReturn(new Entity(entity,"Example entity"));
    var month=new ForecastGridService.Month("2026-11",true,null,"0.00","0.00","0.00","100.00","100.00","ENTERED",null);
    when(grids.grid(user,entity,"2026-11",8)).thenReturn(new ForecastGridService.Grid(entity,List.of(month),List.of(),Map.of()));
    when(repository.entityCode(entity)).thenReturn("services");
    var service=new ForecastGridExportService(access,grids,new GridWorkbookPopulator(),repository,Clock.fixed(Instant.EPOCH,ZoneOffset.UTC));
    var result=service.export(user,entity,"2026-11");
    assertThat(result.filename()).startsWith("forecast-services-2026-11-");
    try(var workbook=new XSSFWorkbook(new ByteArrayInputStream(result.bytes()))) {assertThat(workbook.getSheet("Forecast").getRow(1).getCell(1).getStringCellValue()).isEqualTo("Example entity");}
    verify(grids).grid(user,entity,"2026-11",8);verify(repository).recordGrid(eq(entity),eq(UUID.fromString(user.subject())),eq(YearMonth.of(2026,11)),any(),any());
  }
  @Test void frUc04_exportStopsBeforeReadingGridWhenAccessDenied() {
    var entity=UUID.randomUUID();var user=new CurrentUser(UUID.randomUUID().toString(),Role.STANDARD_USER);
    var access=mock(ForecastAccess.class);var grids=mock(ForecastGridService.class);var repo=mock(ForecastExportRepository.class);
    when(access.requireRead(user,entity)).thenThrow(new SecurityException("denied"));
    var service=new ForecastGridExportService(access,grids,new GridWorkbookPopulator(),repo,Clock.systemUTC());
    assertThatThrownBy(()->service.export(user,entity,"2026-11")).isInstanceOf(SecurityException.class);
    verifyNoInteractions(grids,repo);
  }
}
