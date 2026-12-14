package com.airconcepts.dashboard.forecast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.entities.Entity;
import com.airconcepts.dashboard.forecast.calc.ForecastDataset;
import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.Role;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;

class ForecastGridServiceTest {
  @Test void frUc04_blankManualOverrideSurvivesMonthRollover() {
    var access=mock(ForecastAccess.class);var store=mock(ForecastGridRepository.class);var assumptions=mock(ForecastAssumptionRepository.class);
    var entity=UUID.randomUUID();var item=UUID.randomUUID();var month=YearMonth.of(2026,11);
    var service=new ForecastGridService(access,unsynced(),store,mock(ForecastMonthRepository.class),new ForecastCalendar(4,Clock.fixed(Instant.parse("2026-12-10T00:00:00Z"),ZoneOffset.UTC)),assumptions,mock(ForecastNoteRepository.class));
    when(store.months(entity,month,month)).thenReturn(Map.of(month,Instant.EPOCH));
    when(store.overrides(entity,month,month)).thenReturn(List.of(new ForecastGridOverrides.Override(month,"OUT","MANUAL",item.toString(),new BigDecimal("40.00"))));
    when(assumptions.manualItems(entity,true)).thenReturn(List.of(new ForecastDataset.ManualItem(item,"OUT","OTHER_PAYMENT","Reserve",BigDecimal.ONE,"ONE_OFF",1,month,null,false)));
    var result=service.grid(new CurrentUser(UUID.randomUUID().toString(),Role.DIRECTOR),entity,month.toString(),1);
    assertThat(result.months().getFirst().moneyOut()).isEqualTo("40.00");
    assertThat(result.rows()).singleElement().satisfies(row->assertThat(row.amounts()).containsEntry("2026-11","40.00"));
  }
  @Test void frUc04_inactiveManualOverrideDoesNotReappearInFuture() {
    var access=mock(ForecastAccess.class);var store=mock(ForecastGridRepository.class);var assumptions=mock(ForecastAssumptionRepository.class);
    var entity=UUID.randomUUID();var item=UUID.randomUUID();var month=YearMonth.of(2026,11);
    var service=new ForecastGridService(access,unsynced(),store,mock(ForecastMonthRepository.class),new ForecastCalendar(4,Clock.fixed(Instant.parse("2026-11-10T00:00:00Z"),ZoneOffset.UTC)),assumptions,mock(ForecastNoteRepository.class));
    when(store.months(entity,month,month)).thenReturn(Map.of(month,Instant.EPOCH));
    when(store.overrides(entity,month,month)).thenReturn(List.of(new ForecastGridOverrides.Override(month,"IN","MANUAL",item.toString(),new BigDecimal("50.00"))));
    var result=service.grid(new CurrentUser(UUID.randomUUID().toString(),Role.DIRECTOR),entity,month.toString(),1);
    assertThat(result.months().getFirst().moneyIn()).isEqualTo("0.00");
    assertThat(result.rows()).isEmpty();
  }
  @Test void frUc04_companyOverrideRemainsVisibleWhenDocumentsDisappear() {
    var access=mock(ForecastAccess.class);var store=mock(ForecastGridRepository.class);var assumptions=mock(ForecastAssumptionRepository.class);
    var entity=UUID.randomUUID();var month=YearMonth.of(2026,11);
    var service=new ForecastGridService(access,unsynced(),store,mock(ForecastMonthRepository.class),new ForecastCalendar(4,Clock.fixed(Instant.parse("2026-11-10T00:00:00Z"),ZoneOffset.UTC)),assumptions,mock(ForecastNoteRepository.class));
    when(store.months(entity,month,month)).thenReturn(Map.of(month,Instant.EPOCH));
    when(store.overrides(entity,month,month)).thenReturn(List.of(new ForecastGridOverrides.Override(month,"IN","COMPANY","Acme",new BigDecimal("50.00"))));
    var result=service.grid(new CurrentUser(UUID.randomUUID().toString(),Role.DIRECTOR),entity,month.toString(),1);
    assertThat(result.months().getFirst().moneyIn()).isEqualTo("50.00");
    assertThat(result.rows()).singleElement().satisfies(row->{assertThat(row.source()).isEqualTo("COMPANY");assertThat(row.companyAmounts()).containsEntry("2026-11","50.00");});
  }
  @Test void frUc04_companyOverrideDeterminesTotalWithoutChangingRows() {
    var access=mock(ForecastAccess.class);var store=mock(ForecastGridRepository.class);var assumptions=mock(ForecastAssumptionRepository.class);
    var entity=UUID.randomUUID();var first=UUID.randomUUID();var second=UUID.randomUUID();var month=YearMonth.of(2026,11);
    var service=new ForecastGridService(access,unsynced(),store,mock(ForecastMonthRepository.class),new ForecastCalendar(4,Clock.fixed(Instant.parse("2026-11-10T00:00:00Z"),ZoneOffset.UTC)),assumptions,mock(ForecastNoteRepository.class));
    when(store.months(entity,month,month)).thenReturn(Map.of(month,Instant.EPOCH));
    when(assumptions.openingAnchors(entity)).thenReturn(Map.of(month,new ForecastAssumptionRepository.OpeningBalance(new BigDecimal("100.00"),"Bank")));
    when(store.lines(entity,month,month)).thenReturn(List.of(new ForecastGridRepository.Line(month,first,null,"IN","Acme",new BigDecimal("10.00"),"1"),new ForecastGridRepository.Line(month,second,null,"IN","Acme",new BigDecimal("20.00"),"2")));
    when(store.overrides(entity,month,month)).thenReturn(List.of(new ForecastGridOverrides.Override(month,"IN","COMPANY","Acme",new BigDecimal("50.00"))));
    var result=service.grid(new CurrentUser(UUID.randomUUID().toString(),Role.DIRECTOR),entity,month.toString(),1);
    assertThat(result.months().getFirst().moneyIn()).isEqualTo("50.00");
    assertThat(result.months().getFirst().closing()).isEqualTo("150.00");
    assertThat(result.rows()).filteredOn(row->row.documentId().equals(first)).singleElement().satisfies(row->{assertThat(row.amounts()).containsEntry("2026-11","10.00");assertThat(row.companyAmounts()).containsEntry("2026-11","50.00");});
  }
  @Test void frUc04_manualEditsAndDeactivationNeverChangePreviousMonths() {
    var access=mock(ForecastAccess.class);var store=mock(ForecastGridRepository.class);var assumptions=mock(ForecastAssumptionRepository.class);
    var clock=Clock.fixed(Instant.parse("2026-12-10T00:00:00Z"),ZoneOffset.UTC);
    var service=new ForecastGridService(access,unsynced(),store,mock(ForecastMonthRepository.class),new ForecastCalendar(4,clock),assumptions,mock(ForecastNoteRepository.class));
    var entity=UUID.randomUUID();var item=UUID.randomUUID();var nov=YearMonth.of(2026,11);var dec=nov.plusMonths(1);
    when(store.months(entity,nov,dec)).thenReturn(Map.of(nov,Instant.EPOCH,dec,Instant.EPOCH));
    when(assumptions.openingAnchors(entity)).thenReturn(Map.of(nov,new ForecastAssumptionRepository.OpeningBalance(new BigDecimal("100.00"),"Bank")));
    when(store.manualLines(entity,nov,dec)).thenReturn(List.of(new ForecastGridRepository.ManualLine(nov,item,"IN","Original",new BigDecimal("25.00"))));
    when(assumptions.manualItems(entity,false)).thenReturn(List.of(new ForecastDataset.ManualItem(item,"IN","OTHER_RECEIPT","Revised",new BigDecimal("50.00"),"MONTHLY",1,nov,null,true)),List.of());
    var user=new CurrentUser(UUID.randomUUID().toString(),Role.DIRECTOR);
    var edited=service.grid(user,entity,nov.toString(),2);var deactivated=service.grid(user,entity,nov.toString(),2);
    assertThat(edited.months().getFirst().closing()).isEqualTo("125.00");
    assertThat(deactivated.months().getFirst().closing()).isEqualTo("125.00");
    assertThat(edited.months().get(1).closing()).isEqualTo("175.00");
    assertThat(edited.rows()).filteredOn(row->row.contact().equals("Original")).singleElement().satisfies(row->assertThat(row.amounts()).containsOnlyKeys(nov.toString()));
    assertThat(edited.rows()).filteredOn(row->row.contact().equals("Revised")).singleElement().satisfies(row->assertThat(row.amounts()).containsOnlyKeys(dec.toString()));
    assertThat(deactivated.months().get(1).closing()).isEqualTo("125.00");
    assertThat(deactivated.rows()).singleElement().satisfies(row->assertThat(row.amounts()).containsEntry(nov.toString(),"25.00"));
  }
  @Test void frUc04_03_manualItemsAreIncludedOnceInBalancesAndKeepPosition() {
    var access=mock(ForecastAccess.class);var store=mock(ForecastGridRepository.class);var assumptions=mock(ForecastAssumptionRepository.class);
    var service=new ForecastGridService(access,unsynced(),store,mock(ForecastMonthRepository.class),new ForecastCalendar(4,Clock.fixed(Instant.parse("2026-11-10T00:00:00Z"),ZoneOffset.UTC)),assumptions,mock(ForecastNoteRepository.class));
    var entity=UUID.randomUUID();var item=UUID.randomUUID();var month=YearMonth.of(2026,11);var next=month.plusMonths(1);
    when(store.months(entity,month,next)).thenReturn(Map.of(month,Instant.EPOCH,next,Instant.EPOCH));
    when(assumptions.openingAnchors(entity)).thenReturn(Map.of(month,new ForecastAssumptionRepository.OpeningBalance(new BigDecimal("100.00"),"Bank")));
    when(assumptions.manualItems(entity,false)).thenReturn(List.of(new ForecastDataset.ManualItem(item,"IN","OTHER_RECEIPT","Manual",new BigDecimal("25.00"),"ONE_OFF",1,month,null,true)));
    when(assumptions.manualPositions(entity)).thenReturn(Map.of(item,"City Limousines"));
    var grid=service.grid(new CurrentUser(UUID.randomUUID().toString(),Role.DIRECTOR),entity,month.toString(),2);
    assertThat(grid.months().getFirst().moneyIn()).isEqualTo("25.00");
    assertThat(grid.months().getFirst().closing()).isEqualTo("125.00");
    assertThat(grid.months().get(1).opening()).isEqualTo("125.00");
    assertThat(grid.rows()).singleElement().satisfies(row->{assertThat(row.source()).isEqualTo("MANUAL");assertThat(row.positionBefore()).isEqualTo("City Limousines");assertThat(row.amounts()).containsOnlyKeys(month.toString());});
  }
  @Test void frUc04_20_gridNotesBelongToIndividualDocuments() {
    var access=mock(ForecastAccess.class); var store=mock(ForecastGridRepository.class);
    var notes=mock(ForecastNoteRepository.class); var entity=UUID.randomUUID(); var first=UUID.randomUUID(); var second=UUID.randomUUID();
    var service=new ForecastGridService(access,unsynced(),store,mock(ForecastMonthRepository.class),new ForecastCalendar(4,Clock.systemUTC()),mock(ForecastAssumptionRepository.class),notes);
    var user=new CurrentUser(UUID.randomUUID().toString(),Role.DIRECTOR); var month=YearMonth.of(2026,11);
    when(store.lines(entity,month,month)).thenReturn(List.of(
      new ForecastGridRepository.Line(month,first,null,"IN","Customer",new BigDecimal("12.00"),"INV-1"),
      new ForecastGridRepository.Line(month,second,null,"IN","Customer",new BigDecimal("9.00"),"INV-2")));
    when(notes.notes(entity)).thenReturn(List.of(new ForecastNoteRepository.TransactionNote("DOCUMENT",first,"Call Monday",Instant.EPOCH)));
    var rows=service.grid(user,entity,"2026-11",1).rows();
    assertThat(rows).filteredOn(r->r.documentId().equals(first)).singleElement().satisfies(r->assertThat(r.note()).isEqualTo("Call Monday"));
    assertThat(rows).filteredOn(r->r.documentId().equals(second)).singleElement().satisfies(r->assertThat(r.note()).isNull());
    verify(notes).notes(entity); verify(access).requireRead(user,entity);
  }
  @Test void frUc04_03_staffingIsIncludedOnceAndCarriesIntoNextOpening() {
    var access=mock(ForecastAccess.class);var loader=unsynced();var store=mock(ForecastGridRepository.class);var legacy=mock(ForecastMonthRepository.class);var assumptions=mock(ForecastAssumptionRepository.class);
    var service=new ForecastGridService(access,loader,store,legacy,new ForecastCalendar(4,Clock.systemUTC()),assumptions,mock(ForecastNoteRepository.class));
    var entity=UUID.randomUUID();var user=new CurrentUser(UUID.randomUUID().toString(),Role.DIRECTOR);var jan=YearMonth.of(2026,1);var feb=jan.plusMonths(1);
    when(assumptions.openingAnchors(entity)).thenReturn(Map.of(jan,new ForecastAssumptionRepository.OpeningBalance(new BigDecimal("10000.00"),"Bank")));
    when(store.months(entity,jan,feb)).thenReturn(Map.of(jan,Instant.EPOCH,feb,Instant.EPOCH));
    when(assumptions.staffing(entity,false)).thenReturn(List.of(new ForecastDataset.StaffingLine(UUID.randomUUID(),"Private",BigDecimal.ZERO,null,jan,null,true,new BigDecimal("25.00"),new BigDecimal("40.00"),"WEEKLY",LocalDate.of(2026,1,2),null,null)));
    var result=service.grid(user,entity,"2026-01",2);
    assertThat(result.months().getFirst().staffingExpenses()).isEqualTo("5000.00");
    assertThat(result.months().getFirst().moneyOut()).isEqualTo("5000.00");
    assertThat(result.months().getFirst().closing()).isEqualTo("5000.00");
    assertThat(result.months().get(1).opening()).isEqualTo("5000.00");
    assertThat(result.rows()).isEmpty();
    verify(access).requireRead(user,entity);verify(assumptions).staffing(entity,false);
  }
  @Test void frUc04_05_gridCarriesBalanceFromBeforeTheVisibleWindow() {
    var access=mock(ForecastAccess.class);var loader=unsynced();var store=mock(ForecastGridRepository.class);var legacy=mock(ForecastMonthRepository.class);var assumptions=mock(ForecastAssumptionRepository.class);
    var calendar=new ForecastCalendar(4,Clock.systemUTC());var service=new ForecastGridService(access,loader,store,legacy,calendar,assumptions,mock(ForecastNoteRepository.class));
    var id=UUID.randomUUID();var user=new CurrentUser(UUID.randomUUID().toString(),Role.DIRECTOR);var nov=YearMonth.of(2026,11);var dec=nov.plusMonths(1);var end=dec.plusMonths(7);
    when(assumptions.openingAnchors(id)).thenReturn(Map.of(nov,new ForecastAssumptionRepository.OpeningBalance(new BigDecimal("100.00"),"Statement")));
    when(store.months(id,nov,end)).thenReturn(Map.of(nov,Instant.EPOCH,dec,Instant.EPOCH));
    when(store.lines(id,nov,end)).thenReturn(List.of(new ForecastGridRepository.Line(nov,UUID.randomUUID(),null,"IN","A",new BigDecimal("50.00"))));
    var result=service.grid(user,id,dec.toString(),8);
    assertThat(result.months().getFirst().opening()).isEqualTo("150.00");
    assertThat(result.months().getFirst().closing()).isEqualTo("150.00");
    assertThat(result.months().getFirst().openingSource()).isEqualTo("CARRIED_FORWARD");
  }
  @Test void frUc04_gridGroupsInvoicesAndBillsAndMarksMissingMonthsUnavailable() {
    var access=mock(ForecastAccess.class); var loader=unsynced(); var store=mock(ForecastGridRepository.class); var legacy=mock(ForecastMonthRepository.class);
    var calendar=new ForecastCalendar(4,Clock.fixed(Instant.parse("2026-11-10T00:00:00Z"),ZoneOffset.UTC));
    var service=new ForecastGridService(access,loader,store,legacy,calendar,mock(ForecastAssumptionRepository.class),mock(ForecastNoteRepository.class));var id=UUID.randomUUID();var user=new CurrentUser(UUID.randomUUID().toString(),Role.DIRECTOR);var nov=YearMonth.of(2026,11);
    when(store.months(id,nov,nov.plusMonths(7))).thenReturn(Map.of(nov,Instant.EPOCH));
    when(store.lines(id,nov,nov.plusMonths(7))).thenReturn(List.of(
      new ForecastGridRepository.Line(nov,UUID.randomUUID(),null,"IN","Customer",new BigDecimal("12.30")),
      new ForecastGridRepository.Line(nov,UUID.randomUUID(),null,"IN","Customer",new BigDecimal("7.70")),
      new ForecastGridRepository.Line(nov,UUID.randomUUID(),null,"OUT","Customer",new BigDecimal("5.00"))));
    var result=service.grid(user,id,"2026-11",8);
    assertThat(result.months().getFirst().available()).isTrue();assertThat(result.months().get(1).available()).isFalse();
    assertThat(result.rows()).hasSize(3);
    assertThat(result.rows().stream().filter(row->row.direction().equals("IN"))).allSatisfy(row->assertThat(row.companyAmounts()).containsEntry(nov.toString(),"20.00"));
    assertThat(result.rows().stream().filter(row->row.direction().equals("OUT"))).allSatisfy(row->assertThat(row.companyAmounts()).containsEntry(nov.toString(),"5.00"));
    assertThat(result.months().getFirst().moneyIn()).isEqualTo("20.00");
    verify(access).requireRead(user,id);
  }
  @Test void frUc04_20_gridShowsEachCompanyAndInvoiceNumber() {
    var access=mock(ForecastAccess.class); var store=mock(ForecastGridRepository.class); var legacy=mock(ForecastMonthRepository.class);
    var service=new ForecastGridService(access,unsynced(),store,legacy,new ForecastCalendar(4,Clock.systemUTC()),mock(ForecastAssumptionRepository.class),mock(ForecastNoteRepository.class));
    var id=UUID.randomUUID(); var user=new CurrentUser(UUID.randomUUID().toString(),Role.DIRECTOR); var month=YearMonth.of(2026,11);
    when(store.months(id,month,month)).thenReturn(Map.of(month,Instant.EPOCH));
    when(store.lines(id,month,month)).thenReturn(List.of(
      new ForecastGridRepository.Line(month,UUID.randomUUID(),null,"IN","Customer",new BigDecimal("12.30"),"INV-1"),
      new ForecastGridRepository.Line(month,UUID.randomUUID(),null,"IN","Customer",new BigDecimal("7.70"),"INV-2"),
      new ForecastGridRepository.Line(month,UUID.randomUUID(),null,"OUT","Supplier",new BigDecimal("5.00"),null)));
    var grid=service.grid(user,id,"2026-11",1);
    assertThat(grid.rows()).extracting(ForecastGridService.Row::contact).containsExactlyInAnyOrder("Customer - INV-1","Customer - INV-2","Supplier - Number unavailable");
    assertThat(grid.months().getFirst().moneyIn()).isEqualTo("20.00");
    assertThat(grid.months().getFirst().moneyOut()).isEqualTo("5.00");
  }


  private static final YearMonth NOV=YearMonth.of(2026,11), DEC=NOV.plusMonths(1), JAN=DEC.plusMonths(1);

  /** A store with saved history only: nothing has been synced, so nothing is calculated live. */
  private static ForecastDatasetLoader unsynced() {
    var loader=mock(ForecastDatasetLoader.class);
    when(loader.load(any(),any())).thenReturn(new ForecastDataset(UUID.randomUUID(),"Synthetic",NOV,LocalDate.of(2026,11,10),null,null,List.of(),List.of(),List.of(),new ForecastDataset.SyncInfo(null,null,true)));
    return loader;
  }

  @Test void frUc04_15_unpaidItemsAreLiveInTheMonthTheyAreExpectedOnAnyDay() {
    var run=new Live("2026-12-14");
    var december=document("ACCREC","2026-12-16","100.00");var january=document("ACCPAY","2027-01-20","40.00");
    var grid=run.grid(DEC,2,december,january);
    assertThat(run.amounts(grid,december.id())).containsExactly(entry("2026-12","100.00"));
    assertThat(run.amounts(grid,january.id())).containsExactly(entry("2027-01","40.00"));
    assertThat(grid.months().getFirst().moneyIn()).isEqualTo("100.00");
    assertThat(grid.months().get(1).moneyOut()).isEqualTo("40.00");
  }

  @Test void frUc04_15_overdueItemStaysInItsMonthAndShowsInTheCurrentMonthUntilPaid() {
    var run=new Live("2026-12-14");var invoice=document("ACCREC","2026-11-30","100.00");
    run.saved(NOV,invoice.id(),"100.00");run.anchor(NOV,"1000.00");
    var grid=run.grid(NOV,2,invoice);
    assertThat(run.amounts(grid,invoice.id())).containsExactly(entry("2026-11","100.00"),entry("2026-12","100.00"));
    assertThat(grid.rows()).singleElement().satisfies(row->assertThat(row.overdue()).isTrue());
    assertThat(grid.months().getFirst().closing()).isEqualTo("1100.00");
    // Not received in November, so December does not start with it and counts it once.
    assertThat(grid.months().get(1).opening()).isEqualTo("1000.00");
    assertThat(grid.months().get(1).closing()).isEqualTo("1100.00");
  }

  @Test void frUc04_15_enteredOpeningBalanceIsUsedAsIs() {
    var run=new Live("2026-12-14");var invoice=document("ACCREC","2026-11-30","100.00");
    run.saved(NOV,invoice.id(),"100.00");run.anchor(DEC,"500.00");
    assertThat(run.grid(NOV,2,invoice).months().get(1).opening()).isEqualTo("500.00");
  }

  @Test void frUc04_15_paidAmountsStayInTheirMonthAndCount() {
    var run=new Live("2026-12-14");var partPaid=document("ACCREC","2026-12-20","60.00");var settled=UUID.randomUUID();
    run.paid(DEC,partPaid.id(),"40.00");run.paid(DEC,settled,"25.00");run.settledIds.add(settled);
    var grid=run.grid(DEC,1,partPaid);
    assertThat(run.amounts(grid,partPaid.id())).containsExactly(entry("2026-12","100.00"));
    assertThat(run.row(grid,partPaid.id()).paidAmounts()).containsExactly(entry("2026-12","40.00"));
    assertThat(run.row(grid,settled).amounts()).containsExactly(entry("2026-12","25.00"));
    assertThat(run.row(grid,settled).settled()).isTrue();
    assertThat(grid.months().getFirst().moneyIn()).isEqualTo("125.00");
    assertThat(run.row(grid,settled).companyAmounts()).containsExactly(entry("2026-12","125.00"));
  }

  @Test void frUc04_15_itemPaidAfterItsMonthIsNotCountedTwice() {
    var run=new Live("2026-12-14");var invoice=UUID.randomUUID();
    run.saved(NOV,invoice,"100.00");run.anchor(NOV,"1000.00");run.paid(DEC,invoice,"100.00");run.settledIds.add(invoice);
    var december=run.grid(NOV,2).months().get(1);
    assertThat(december.opening()).isEqualTo("1000.00");
    assertThat(december.closing()).isEqualTo("1100.00");
  }

  @Test void frUc04_15_finishedMonthsKeepTheirSavedAmounts() {
    var run=new Live("2026-12-14");var invoice=document("ACCREC","2026-11-30","70.00");
    run.saved(NOV,invoice.id(),"100.00");
    assertThat(run.amounts(run.grid(NOV,1,invoice),invoice.id())).containsExactly(entry("2026-11","100.00"));
    assertThat(run.grid(NOV,1,invoice).months().getFirst().moneyIn()).isEqualTo("100.00");
  }

  @Test void frUc04_15_savedCurrentMonthLinesDoNotOverrideLiveData() {
    var run=new Live("2026-12-14");var moved=document("ACCREC","2027-01-15","80.00");
    run.saved(DEC,moved.id(),"80.00");
    var grid=run.grid(DEC,2,moved);
    assertThat(run.amounts(grid,moved.id())).containsExactly(entry("2027-01","80.00"));
  }

  @Test void frUc04_15_userAmountSurvivesAndOverrideOnSettledDocumentIsIgnored() {
    var run=new Live("2026-12-14");var open=document("ACCREC","2026-12-20","50.00");var settled=UUID.randomUUID();
    run.overrides.add(new ForecastGridOverrides.Override(DEC,"IN","DOCUMENT",open.id().toString(),new BigDecimal("30.00")));
    run.overrides.add(new ForecastGridOverrides.Override(DEC,"IN","DOCUMENT",settled.toString(),new BigDecimal("99.00"),"Synthetic contact","9"));
    var grid=run.grid(DEC,1,open);
    assertThat(grid.rows()).singleElement().satisfies(row->assertThat(row.amounts()).containsExactly(entry("2026-12","30.00")));
  }

  @Test void frUc04_15_scheduledSyncSavesOnlyTheCurrentMonth() {
    var run=new Live("2026-12-14");var due=document("ACCREC","2026-12-20","50.00");var later=document("ACCREC","2027-01-20","9.00");
    run.load(due,later);
    run.service.record(run.id,null);
    verify(run.store).append(eq(run.id),eq(DEC),isNull(),argThat(lines->lines.size()==1&&lines.getFirst().sourceId().equals(due.id())),eq(new BigDecimal("0.00")));
    verify(run.store,times(1)).append(any(),any(),any(),anyList(),any());
    verify(run.assumptions).captureManualMonth(run.id,DEC);
  }

  @Test void frUc04_15_unchangedCurrentMonthIsNotSavedAgain() {
    var run=new Live("2026-12-14");var due=document("ACCREC","2026-12-20","50.00");run.load(due);
    run.saved(DEC,due.id(),"50.00");
    when(run.store.staffingTotals(run.id,DEC,DEC)).thenReturn(Map.of(DEC,new BigDecimal("0.00")));
    run.service.record(run.id,null);
    verify(run.store,never()).append(any(),any(),any(),anyList(),any());
  }

  @Test void frUc04_15_nothingIsSavedBeforeASuccessfulSync() {
    var service=new ForecastGridService(mock(ForecastAccess.class),unsynced(),mock(ForecastGridRepository.class),mock(ForecastMonthRepository.class),
        new ForecastCalendar(4,Clock.systemUTC()),mock(ForecastAssumptionRepository.class),mock(ForecastNoteRepository.class));
    service.record(UUID.randomUUID(),null);
  }

  private static Map.Entry<String,String> entry(String month,String amount){return org.assertj.core.api.Assertions.entry(month,amount);}

  private static ForecastDataset.Document document(String type,String due,String amount) {
    var dueDate=LocalDate.parse(due);
    return new ForecastDataset.Document(UUID.randomUUID(),type,"1","Synthetic contact",dueDate.minusDays(20),dueDate,null,null,new BigDecimal(amount),false,null,List.of(),false);
  }

  /** A synced entity with in-memory saved lines, payments and overrides. */
  private static final class Live {
    final UUID id=UUID.randomUUID();
    final LocalDate today;
    final ForecastAccess access=mock(ForecastAccess.class);
    final ForecastDatasetLoader loader=mock(ForecastDatasetLoader.class);
    final ForecastGridRepository store=mock(ForecastGridRepository.class);
    final ForecastAssumptionRepository assumptions=mock(ForecastAssumptionRepository.class);
    final List<ForecastGridRepository.Line> lines=new ArrayList<>(), payments=new ArrayList<>();
    final List<ForecastGridOverrides.Override> overrides=new ArrayList<>();
    final Set<UUID> settledIds=new HashSet<>();
    final CurrentUser user=new CurrentUser(UUID.randomUUID().toString(),Role.DIRECTOR);
    final ForecastGridService service;

    Live(String date) {
      today=LocalDate.parse(date);
      service=new ForecastGridService(access,loader,store,mock(ForecastMonthRepository.class),
          new ForecastCalendar(4,Clock.fixed(Instant.parse(date+"T00:00:00Z"),ZoneOffset.UTC)),assumptions,mock(ForecastNoteRepository.class));
      when(access.requireRead(user,id)).thenReturn(new Entity(id,"Synthetic"));
      when(store.months(eq(id),any(),any())).thenAnswer(call->between(lines,call.getArgument(1),call.getArgument(2)).stream()
          .collect(java.util.stream.Collectors.toMap(ForecastGridRepository.Line::month,line->Instant.EPOCH,(a,b)->a)));
      when(store.lines(eq(id),any(),any())).thenAnswer(call->between(lines,call.getArgument(1),call.getArgument(2)));
      when(store.payments(eq(id),any(),any())).thenAnswer(call->between(payments,call.getArgument(1),call.getArgument(2)));
      when(store.settledDocuments(id)).thenReturn(settledIds);
      when(store.overrides(eq(id),any(),any())).thenReturn(overrides);
    }
    private static List<ForecastGridRepository.Line> between(List<ForecastGridRepository.Line> all,YearMonth from,YearMonth to) {
      return all.stream().filter(l->!l.month().isBefore(from)&&!l.month().isAfter(to)).toList();
    }
    void saved(YearMonth month,UUID document,String amount){lines.add(line(month,document,amount));}
    void paid(YearMonth month,UUID document,String amount){payments.add(line(month,document,amount));}
    private static ForecastGridRepository.Line line(YearMonth month,UUID document,String amount) {
      return new ForecastGridRepository.Line(month,document,null,"IN","Synthetic contact",new BigDecimal(amount),"1");
    }
    void anchor(YearMonth month,String amount) {
      when(assumptions.openingAnchors(id)).thenReturn(Map.of(month,new ForecastAssumptionRepository.OpeningBalance(new BigDecimal(amount),"Bank")));
    }
    void load(ForecastDataset.Document... documents) {
      when(loader.load(any(),any())).thenReturn(new ForecastDataset(id,"Synthetic",YearMonth.from(today),today,null,null,List.of(documents),List.of(),List.of(),
          new ForecastDataset.SyncInfo(Instant.EPOCH,"SUCCEEDED",false)));
    }
    ForecastGridService.Grid grid(YearMonth start,int count,ForecastDataset.Document... documents) {
      load(documents);return service.grid(user,id,start.toString(),count);
    }
    ForecastGridService.Row row(ForecastGridService.Grid grid,UUID document) {
      return grid.rows().stream().filter(r->document.equals(r.documentId())).findFirst().orElseThrow();
    }
    Map<String,String> amounts(ForecastGridService.Grid grid,UUID document){return row(grid,document).amounts();}
  }
}
