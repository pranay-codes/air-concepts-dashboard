package com.airconcepts.dashboard.forecast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class GridWorkbookPopulatorTest {
  @Test void frUc04_21_rejectsGridWhoseRowsDoNotMatchItsTotals() throws Exception {
    var month=new ForecastGridService.Month("2026-11",true,null,"50.00","0.00","0.00","0.00","50.00","ENTERED",null);
    var grid=new ForecastGridService.Grid(UUID.randomUUID(),List.of(month),List.of(),Map.of());
    try(var stream=getClass().getResourceAsStream("/forecast/template-grid-v2.xlsx");var workbook=new XSSFWorkbook(stream)) {
      assertThatThrownBy(()->new GridWorkbookPopulator().populate(workbook,"Example",grid)).isInstanceOf(IllegalStateException.class).hasMessageContaining("reconcile");
    }
  }
  @Test void frUc04_21_gridWorkbookPreservesOverridesAndUnavailableMonths() throws Exception {
    var entity = UUID.randomUUID();
    var month = new ForecastGridService.Month("2026-11", true, null, "175.00", "40.00", "10.00", "100.00", "235.00", "ENTERED", null);
    var unavailable = new ForecastGridService.Month("2026-12", false, null, null, null, null, null, null, null, null);
    var first = new ForecastGridService.Row("IN", "Customer - 1", "Customer", Map.of("2026-11", "100.00"), Map.of("2026-11", "175.00"), UUID.randomUUID(), null, "DOCUMENT", null);
    var second = new ForecastGridService.Row("IN", "Customer - 2", "Customer", Map.of("2026-11", "200.00"), Map.of("2026-11", "175.00"), UUID.randomUUID(), null, "DOCUMENT", null);
    var manual = new ForecastGridService.Row("OUT", "Rent", "Rent", Map.of("2026-11", "30.00"), Map.of(), UUID.randomUUID(), null, "MANUAL", null);
    var grid = new ForecastGridService.Grid(entity, List.of(month, unavailable), List.of(first, second, manual), Map.of());
    try (var stream = getClass().getResourceAsStream("/forecast/template-grid-v2.xlsx"); var workbook = new XSSFWorkbook(stream)) {
      new GridWorkbookPopulator().populate(workbook, "Example entity", grid);
      var sheet = workbook.getSheet("Forecast");
      assertThat(sheet.getRow(1).getCell(1).getStringCellValue()).isEqualTo("Example entity");
      assertThat(sheet.getRow(4).getCell(1).getStringCellValue()).isEqualTo("2026-11");
      assertThat(value(sheet, "Customer", 1)).isEqualTo(175.0);
      assertThat(value(sheet, "Customer - 1", 1)).isEqualTo(100.0);
      var detail = row(sheet, "Customer - 1");
      assertThat(detail.getZeroHeight()).isTrue();
      assertThat(sheet.getRow(detail.getRowNum()+2).getCTRow().getCollapsed()).isTrue();
      assertThat(value(sheet, "Rent", 1)).isEqualTo(30.0);
      assertThat(value(sheet, "Staffing Expenses", 1)).isEqualTo(10.0);
      assertThat(value(sheet, "Closing balance", 1)).isEqualTo(235.0);
      assertThat(row(sheet, "Closing balance").getCell(2).getStringCellValue()).isEqualTo("—");
      var bytes=new java.io.ByteArrayOutputStream();workbook.write(bytes);
      try(var reopened=new XSSFWorkbook(new java.io.ByteArrayInputStream(bytes.toByteArray()))) {
        var saved=reopened.getSheet("Forecast");var savedDetail=row(saved,"Customer - 1");
        assertThat(savedDetail.getZeroHeight()).isTrue();
        assertThat(saved.getRow(savedDetail.getRowNum()+2).getCTRow().getCollapsed()).isTrue();
      }
    }
  }
  private static org.apache.poi.ss.usermodel.Row row(org.apache.poi.ss.usermodel.Sheet sheet, String label) {
    for (var row : sheet) if (row.getCell(0) != null && label.equals(row.getCell(0).toString().strip())) return row;
    throw new AssertionError("Missing row: " + label);
  }
  private static double value(org.apache.poi.ss.usermodel.Sheet sheet, String label, int column) {return row(sheet,label).getCell(column).getNumericCellValue();}
}
