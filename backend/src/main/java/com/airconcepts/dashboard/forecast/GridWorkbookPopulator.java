package com.airconcepts.dashboard.forecast;

import java.math.BigDecimal;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

/** Renders the authorised grid snapshot, without recalculating group overrides. */
@Component
public class GridWorkbookPopulator {
  public void populate(XSSFWorkbook workbook, String entityName, ForecastGridService.Grid grid) {
    if (grid.months().size() > 8) throw new IllegalArgumentException("Template supports eight months");
    reconcile(grid);
    var sheet = workbook.getSheet("Forecast");
    var normal = sheet.getRow(8).getCell(0).getCellStyle();
    var section = sheet.getRow(7).getCell(0).getCellStyle();
    var summary = sheet.getRow(11).getCell(0).getCellStyle();
    var money = sheet.getRow(8).getCell(1).getCellStyle();
    var summaryMoney = sheet.getRow(11).getCell(1).getCellStyle();
    var sectionMoney = sheet.getRow(7).getCell(1).getCellStyle();
    sheet.getRow(1).getCell(1, Row.MissingCellPolicy.CREATE_NULL_AS_BLANK).setCellValue(entityName);
    for (int i=0; i<8; i++) {
      var cell=sheet.getRow(4).getCell(i+1,Row.MissingCellPolicy.CREATE_NULL_AS_BLANK);
      if (i < grid.months().size()) cell.setCellValue(grid.months().get(i).month()); else cell.setBlank();
    }
    for (int i=5;i<=sheet.getLastRowNum();i++) { var row=sheet.getRow(i); if(row!=null) sheet.removeRow(row); }
    var groupsToCollapse=new ArrayList<Integer>();
    int row=5;
    row=write(sheet,row,"Opening balance",grid.months().stream().map(m->m.opening()==null?"Not recorded":m.opening()).toList(),summary,summaryMoney);
    for (String direction:List.of("IN","OUT")) {
      row=write(sheet,row,direction.equals("IN")?"Money In":"Money Out",List.of(),section,sectionMoney);
      Map<String,List<ForecastGridService.Row>> companies=new LinkedHashMap<>();
      List<ForecastGridService.Row> manual=new ArrayList<>();
      for (var item:grid.rows()) if (item.direction().equals(direction)) {
        if ("MANUAL".equals(item.source())) manual.add(item);
        else companies.computeIfAbsent(item.company(),key->new ArrayList<>()).add(item);
      }
      List<List<ForecastGridService.Row>> ordered=new ArrayList<>(companies.values());
      var pending=new ArrayList<>(manual);
      while (!pending.isEmpty()) {
        boolean inserted=false;
        for (int i=pending.size()-1;i>=0;i--) {
          var item=pending.get(i);var anchor=item.positionBefore();int position=-1;
          for(int j=0;j<ordered.size();j++) {
            var first=ordered.get(j).getFirst();
            if(anchor!=null && (anchor.equals("company:"+first.company()) && !"MANUAL".equals(first.source())
                || anchor.equals("manual:"+first.documentId()+":"+first.contact()) && "MANUAL".equals(first.source()))) {position=j;break;}
          }
          boolean targetPending=anchor!=null && pending.stream().anyMatch(other->anchor.equals("manual:"+other.documentId()+":"+other.contact()));
          if(position>=0 || anchor==null || !targetPending) {
            if(position<0) ordered.add(List.of(item)); else ordered.add(position,List.of(item));
            pending.remove(i);inserted=true;
          }
        }
        if(!inserted){for(var item:pending) ordered.add(List.of(item));pending.clear();}
      }
      for (var group:ordered) {
        var representative=group.getFirst();
        if("MANUAL".equals(representative.source())) {row=write(sheet,row,representative.contact(),amounts(grid,representative.amounts()),normal,money);continue;}
        var documents=group.stream().filter(item->"DOCUMENT".equals(item.source())).toList();
        boolean hasCompany=group.stream().anyMatch(item->"COMPANY".equals(item.source()));
        if (documents.size()>1 || hasCompany) {
          row=write(sheet,row,representative.company(),amounts(grid,representative.companyAmounts()),normal,money);
          int detailStart=row;
          for (var item:documents) row=write(sheet,row,"  "+item.contact(),amounts(grid,item.amounts()),normal,money);
          if(row>detailStart){sheet.groupRow(detailStart,row-1);groupsToCollapse.add(detailStart);}
        } else if (!documents.isEmpty()) {
          var item=documents.getFirst(); row=write(sheet,row,item.contact(),amounts(grid,item.amounts()),normal,money);
        }
      }
      if(direction.equals("OUT")) row=write(sheet,row,"Staffing Expenses",grid.months().stream().map(m->dash(m.staffingExpenses())).toList(),normal,money);
      row=write(sheet,row,direction.equals("IN")?"Total Money In":"Total Money Out",grid.months().stream().map(m->dash(direction.equals("IN")?m.moneyIn():m.moneyOut())).toList(),summary,summaryMoney);
    }
    write(sheet,row,"Closing balance",grid.months().stream().map(m->!m.available()?"—":m.closing()==null?"Not recorded":m.closing()).toList(),summary,summaryMoney);
    for(var firstRow:groupsToCollapse) sheet.setRowGroupCollapsed(firstRow,true);
  }
  private static void reconcile(ForecastGridService.Grid grid) {
    for (var month:grid.months()) {
      if (!month.available()) continue;
      for (var direction:List.of("IN","OUT")) {
        var companies=new HashMap<String,BigDecimal>();
        var sum=BigDecimal.ZERO;
        for(var item:grid.rows()) if(item.direction().equals(direction)) {
          if("MANUAL".equals(item.source())) {
            var amount=item.amounts().get(month.month()); if(amount!=null) sum=sum.add(new BigDecimal(amount));
          } else {
            var amount=item.companyAmounts().get(month.month()); if(amount!=null) companies.put(item.company(),new BigDecimal(amount));
          }
        }
        for(var amount:companies.values()) sum=sum.add(amount);
        if(direction.equals("OUT") && month.staffingExpenses()!=null) sum=sum.add(new BigDecimal(month.staffingExpenses()));
        var expected=direction.equals("IN")?month.moneyIn():month.moneyOut();
        if(expected==null || sum.compareTo(new BigDecimal(expected))!=0) throw new IllegalStateException("Forecast grid totals do not reconcile");
      }
      if(month.opening()!=null && month.closing()!=null) {
        var closing=new BigDecimal(month.opening()).add(new BigDecimal(month.moneyIn())).subtract(new BigDecimal(month.moneyOut()));
        if(closing.compareTo(new BigDecimal(month.closing()))!=0) throw new IllegalStateException("Forecast grid closing balance does not reconcile");
      }
    }
  }
  private static List<String> amounts(ForecastGridService.Grid grid,Map<String,String> values){return grid.months().stream().map(m->dash(values.get(m.month()))).toList();}
  private static String dash(String value){return value==null?"—":value;}
  private static int write(Sheet sheet,int index,String label,List<String> values,CellStyle labelStyle,CellStyle moneyStyle){
    var row=sheet.createRow(index); var title=row.createCell(0);title.setCellStyle(labelStyle);title.setCellValue(label);
    for(int i=0;i<8;i++) {var cell=row.createCell(i+1);cell.setCellStyle(moneyStyle);if(i<values.size()){var value=values.get(i);try{var number=new BigDecimal(value);if(number.precision()>15)throw new IllegalStateException("Forecast amount exceeds Excel numeric precision");cell.setCellValue(number.doubleValue());}catch(NumberFormatException ignored){cell.setCellValue(value);}}}
    return index+1;
  }
}
