package com.airconcepts.dashboard.forecast;

import com.airconcepts.dashboard.security.CurrentUser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

@Service
public class ForecastGridExportService {
  public record Export(byte[] bytes,String filename,java.time.Instant generatedAt) {}
  private final ForecastAccess access;
  private final ForecastGridService grids;
  private final GridWorkbookPopulator populator;
  private final ForecastExportRepository repository;
  private final Clock clock;
  public ForecastGridExportService(ForecastAccess access,ForecastGridService grids,GridWorkbookPopulator populator,ForecastExportRepository repository,Clock clock){
    this.access=access;this.grids=grids;this.populator=populator;this.repository=repository;this.clock=clock;
  }
  public Export export(CurrentUser user,UUID entity,String startMonth) throws IOException {
    var authorised=access.requireRead(user,entity);
    var start=ForecastMonths.parse(startMonth);
    var grid=grids.grid(user,entity,start.toString(),8);
    if(!entity.equals(grid.entityId())) throw new IllegalStateException("Forecast grid entity does not match the request");
    var resource=getClass().getResourceAsStream("/forecast/template-grid-v2.xlsx");
    if(resource==null) throw new IOException("Forecast workbook template is unavailable");
    var generated=clock.instant();
    try(resource;var workbook=new XSSFWorkbook(resource);var output=new ByteArrayOutputStream()){
      populator.populate(workbook,authorised.displayName(),grid);
      workbook.write(output);
      var code=repository.entityCode(entity);
      var filename="forecast-"+code+"-"+start+"-"+DateTimeFormatter.ofPattern("yyyyMMdd-HHmm").withZone(ForecastMonths.ZONE).format(generated)+".xlsx";
      repository.recordGrid(entity,UUID.fromString(user.subject()),start,grid,generated);
      return new Export(output.toByteArray(),filename,generated);
    }
  }
}
