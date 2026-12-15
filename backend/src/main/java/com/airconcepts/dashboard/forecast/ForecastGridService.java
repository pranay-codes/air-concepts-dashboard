package com.airconcepts.dashboard.forecast;

import com.airconcepts.dashboard.entities.Entity;
import com.airconcepts.dashboard.forecast.calc.ForecastCalculator;
import com.airconcepts.dashboard.forecast.calc.ForecastDataset;
import com.airconcepts.dashboard.forecast.calc.ForecastResult.Contribution;
import com.airconcepts.dashboard.security.CurrentUser;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ForecastGridService {
  @io.swagger.v3.oas.annotations.media.Schema(requiredProperties={"month","available","generatedAt","moneyIn","moneyOut","staffingExpenses","opening","closing","openingSource","openingNote"})
  public record Month(String month,boolean available,@io.swagger.v3.oas.annotations.media.Schema(types={"string","null"},format="date-time") Instant generatedAt,
      @io.swagger.v3.oas.annotations.media.Schema(types={"string","null"}) String moneyIn,@io.swagger.v3.oas.annotations.media.Schema(types={"string","null"}) String moneyOut,@io.swagger.v3.oas.annotations.media.Schema(types={"string","null"}) String staffingExpenses,
      @io.swagger.v3.oas.annotations.media.Schema(types={"string","null"}) String opening,@io.swagger.v3.oas.annotations.media.Schema(types={"string","null"}) String closing,
      @io.swagger.v3.oas.annotations.media.Schema(types={"string","null"}) String openingSource,@io.swagger.v3.oas.annotations.media.Schema(types={"string","null"}) String openingNote) {}
  /** {@code amounts} include anything paid in that month; {@code paidAmounts} is the paid part of them. */
  @io.swagger.v3.oas.annotations.media.Schema(requiredProperties={"direction","contact","company","amounts","companyAmounts","documentId","note","source","positionBefore","paidAmounts","overdue","settled"})
  public record Row(@io.swagger.v3.oas.annotations.media.Schema(allowableValues={"IN","OUT"}) String direction,String contact,String company,Map<String,String> amounts,Map<String,String> companyAmounts,UUID documentId,@io.swagger.v3.oas.annotations.media.Schema(types={"string","null"}) String note,String source,@io.swagger.v3.oas.annotations.media.Schema(types={"string","null"}) String positionBefore,Map<String,String> paidAmounts,boolean overdue,boolean settled) {
    public Row(String direction,String contact,String company,Map<String,String> amounts,Map<String,String> companyAmounts,UUID documentId,String note,String source,String positionBefore) {
      this(direction,contact,company,amounts,companyAmounts,documentId,note,source,positionBefore,Map.of(),false,false);
    }
  }
  /** {@code highlights} maps a row key to the colour chosen for each month; it is display only. */
  @io.swagger.v3.oas.annotations.media.Schema(requiredProperties={"entityId","months","rows","companyNotes","highlights"})
  public record Grid(UUID entityId,List<Month> months,List<Row> rows,Map<String,String> companyNotes,Map<String,Map<String,String>> highlights) {
    public Grid(UUID entityId,List<Month> months,List<Row> rows,Map<String,String> companyNotes) {this(entityId,months,rows,companyNotes,Map.of());}
  }
  private static final Set<String> COLOURS=Set.of("NONE","RED","YELLOW","GREEN");
  private static final Pattern ROW_KEY=Pattern.compile("OPENING|CLOSING|STAFFING|TOTAL:(IN|OUT)|COMPANY:(IN|OUT):(?<company>.+)|(?<source>DOCUMENT|MANUAL):(IN|OUT):(?<item>[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12})",Pattern.DOTALL);
  private final ForecastAccess access; private final ForecastDatasetLoader loader; private final ForecastGridRepository store;
  private final ForecastMonthRepository legacy; private final ForecastCalendar calendar; private final ForecastAssumptionRepository assumptions; private final ForecastNoteRepository notes;
  public ForecastGridService(ForecastAccess access,ForecastDatasetLoader loader,ForecastGridRepository store,ForecastMonthRepository legacy,ForecastCalendar calendar,ForecastAssumptionRepository assumptions,ForecastNoteRepository notes){this.access=access;this.loader=loader;this.store=store;this.legacy=legacy;this.calendar=calendar;this.assumptions=assumptions;this.notes=notes;}

  @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public Grid grid(CurrentUser user,UUID id,String startValue,int count){
    var entity=access.requireRead(user,id); var start=ForecastMonths.parse(startValue);
    if(count<1||count>24) throw ForecastValidation.invalid("monthCount","Choose between 1 and 24 months.");
    var end=start.plusMonths(count-1);var records=assumptions.openingAnchors(id);var anchors=ForecastResolver.anchorValues(records);
    var currentMonth=calendar.currentMonth();
    var anchored=anchors.keySet().stream().filter(m->!m.isAfter(start)).max(Comparator.naturalOrder()).orElse(start);
    var chainStart=anchored.isAfter(currentMonth)?currentMonth:anchored;
    // Current and future months are calculated from the latest synced documents whenever the grid is read.
    var data=loader.load(entity,currentMonth);
    boolean live=synced(data);
    var calculated=live?documentLines(data):List.<Contribution>of();
    var timestamps=store.months(id,chainStart,end); var old=legacy.generated(id); var oldLines=legacy.lines(id,chainStart,end);
    var all=new ArrayList<>(store.lines(id,chainStart,end));
    for(var entry:oldLines.entrySet()) if(!timestamps.containsKey(entry.getKey())) for(var c:entry.getValue()) if("DOCUMENT".equals(c.source())) all.add(new ForecastGridRepository.Line(c.bucket(),c.sourceId(),c.splitSequence(),c.direction(),c.label()==null?"Unknown contact":c.label(),c.amount(),c.number()));
    var overrides=new ArrayList<>(store.overrides(id,chainStart,end));
    if(live) {
      all.removeIf(line->!line.month().isBefore(currentMonth));
      for(var c:calculated) if(!c.bucket().isBefore(chainStart)&&!c.bucket().isAfter(end)) all.add(line(c));
      var open=calculated.stream().map(c->c.sourceId().toString()).collect(java.util.stream.Collectors.toSet());
      // A paid or excluded document is no longer forecast, so its amount edit must not bring it back.
      overrides.removeIf(change->"DOCUMENT".equals(change.scope())&&!change.month().isBefore(currentMonth)&&!open.contains(change.key()));
    }
    var payments=store.payments(id,chainStart,end);
    for(var change:overrides) if("DOCUMENT".equals(change.scope()) && all.stream().noneMatch(line->line.documentId()!=null&&line.documentId().toString().equals(change.key())&&line.direction().equals(change.direction()))) {
      var template=store.documentTemplate(id,UUID.fromString(change.key()),change.direction(),change.month());
      if(template!=null) all.add(template);
    }
    var adjusted=ForecastGridOverrides.apply(all,overrides);
    all=new ArrayList<>(adjusted.rows());
    var available=new HashSet<>(timestamps.keySet());available.addAll(old.keySet());
    for(var payment:payments) available.add(payment.month());
    if(live) for(var month=currentMonth;!month.isAfter(end);month=month.plusMonths(1)) available.add(month);
    var staff=assumptions.staffing(id,false);Map<YearMonth,BigDecimal> staffingTotals=new HashMap<>();
    var savedStaffing=store.staffingTotals(id,chainStart,end);
    for(var month=chainStart;!month.isAfter(end);month=month.plusMonths(1)) {
      var saved=month.isBefore(currentMonth)?savedStaffing.get(month):null;
      staffingTotals.put(month,saved!=null?saved:staffingTotal(staff,month));
    }
    var manualItems=assumptions.manualItems(id,false);
    var positions=assumptions.manualPositions(id);
    var savedManual=store.manualLines(id,chainStart,end).stream().filter(line->line.month().isBefore(currentMonth)).toList();
    var balanceLines=new ArrayList<>(adjusted.balances());
    var manualBalanceLines=new ArrayList<ForecastGridRepository.Line>();
    for(var line:savedManual) manualBalanceLines.add(new ForecastGridRepository.Line(line.month(),line.itemId(),null,line.direction(),line.description(),line.amount()));
    for(var item:manualItems) if(item.active()) for(var month=chainStart;!month.isAfter(end);month=month.plusMonths(1)) {
      if(!month.isBefore(currentMonth) && ForecastCalculator.active(month,item.startMonth(),item.endMonth()) && (!"ONE_OFF".equals(item.recurrence()) || month.equals(item.startMonth())))
        manualBalanceLines.add(new ForecastGridRepository.Line(month,item.id(),null,item.direction(),item.description(),item.amount()));
    }
    for(var change:overrides) if("MANUAL".equals(change.scope()) && (change.month().isBefore(currentMonth) || manualItems.stream().anyMatch(item->item.active()&&item.id().toString().equals(change.key())&&item.direction().equals(change.direction())))) {
      manualBalanceLines.removeIf(line->line.month().equals(change.month())&&line.direction().equals(change.direction())&&line.documentId()!=null&&line.documentId().toString().equals(change.key()));
      manualBalanceLines.add(new ForecastGridRepository.Line(change.month(),UUID.fromString(change.key()),null,change.direction(),"Manual override",change.amount()));
    }
    balanceLines.addAll(manualBalanceLines);
    staffingTotals.forEach((month,total)->balanceLines.add(new ForecastGridRepository.Line(month,null,null,"OUT","Staffing Expenses",total)));
    balanceLines.addAll(payments);
    var carry=live?Map.of(currentMonth,neverMoved(data,adjusted.rows(),payments,anchors,currentMonth).negate()):Map.<YearMonth,BigDecimal>of();
    var balances=ForecastGridBalances.calculate(chainStart,end,available,balanceLines,anchors,carry);
    List<Month> months=new ArrayList<>(); for(int i=0;i<count;i++){var m=start.plusMonths(i);var ts=timestamps.get(m);var prior=old.get(m);var b=balances.get(m);var anchor=records.get(m);months.add(new Month(m.toString(),available.contains(m),ts!=null?ts:prior==null?null:prior.generatedAt(),decimal(b.moneyIn()),decimal(b.moneyOut()),b.moneyOut()==null?null:decimal(staffingTotals.get(m)),decimal(b.opening()),decimal(b.closing()),anchor!=null?"ENTERED":b.opening()!=null?"CARRIED_FORWARD":null,anchor==null?null:anchor.source()));}
    record RowKey(String direction,String contact,String number,UUID documentId) {}
    Map<RowKey,Map<String,BigDecimal>> groups=new HashMap<>();
    for(var line:all) if(!line.month().isBefore(start)) {
      var key=new RowKey(line.direction(),line.contact(),line.number(),line.documentId());
      groups.computeIfAbsent(key,k->new TreeMap<>()).merge(line.month().toString(),line.amount(),BigDecimal::add);
    }
    Map<UUID,String> documentNotes=new HashMap<>(), manualNotes=new HashMap<>();
    for(var note:notes.notes(id)) {
      if("DOCUMENT".equals(note.source())) documentNotes.put(note.sourceId(),note.note());
      if("MANUAL".equals(note.source())) manualNotes.put(note.sourceId(),note.note());
    }
    record CompanyKey(String direction,String contact) {}
    Map<CompanyKey,Map<String,BigDecimal>> companyTotals=new HashMap<>();
    groups.forEach((key,values)->values.forEach((month,amount)->companyTotals.computeIfAbsent(new CompanyKey(key.direction(),key.contact()),k->new TreeMap<>()).merge(month,amount,BigDecimal::add)));
    for(var change:overrides) if("COMPANY".equals(change.scope())) companyTotals.computeIfAbsent(new CompanyKey(change.direction(),change.key()),k->new TreeMap<>()).put(change.month().toString(),change.amount());
    // Paid money stays in its month on top of whatever is still expected.
    Map<RowKey,Map<String,BigDecimal>> paid=new HashMap<>();
    for(var payment:payments) if(!payment.month().isBefore(start)) {
      var key=groups.keySet().stream().filter(k->k.direction().equals(payment.direction())&&Objects.equals(k.documentId(),payment.documentId())).findFirst()
          .orElseGet(()->new RowKey(payment.direction(),payment.contact(),payment.number(),payment.documentId()));
      var month=payment.month().toString();
      groups.computeIfAbsent(key,k->new TreeMap<>()).merge(month,payment.amount(),BigDecimal::add);
      paid.computeIfAbsent(key,k->new TreeMap<>()).merge(month,payment.amount(),BigDecimal::add);
      companyTotals.computeIfAbsent(new CompanyKey(key.direction(),key.contact()),k->new TreeMap<>()).merge(month,payment.amount(),BigDecimal::add);
    }
    var overdue=calculated.stream().filter(Contribution::overdue).map(Contribution::sourceId).collect(java.util.stream.Collectors.toSet());
    var settled=store.settledDocuments(id);
    List<Row> rows=new ArrayList<>();
    groups.entrySet().stream().sorted(Comparator.comparing((Map.Entry<RowKey,Map<String,BigDecimal>> e)->e.getKey().direction())
        .thenComparing(e->e.getKey().contact()).thenComparing(e->Objects.toString(e.getKey().number(),""))
        .thenComparing(e->Objects.toString(e.getKey().documentId(),""))).forEach(entry->{
      var key=entry.getKey();Map<String,String> values=new TreeMap<>();entry.getValue().forEach((m,amount)->values.put(m,amount.toPlainString()));
      Map<String,String> totals=new TreeMap<>();companyTotals.getOrDefault(new CompanyKey(key.direction(),key.contact()),Map.of()).forEach((m,amount)->totals.put(m,amount.toPlainString()));
      rows.add(new Row(key.direction(),key.contact()+" - "+(key.number()==null||key.number().isBlank()?"Number unavailable":key.number()),key.contact(),values,totals,key.documentId(),documentNotes.get(key.documentId()),"DOCUMENT",null,text(paid.getOrDefault(key,Map.of())),overdue.contains(key.documentId()),settled.contains(key.documentId())));
    });
    // Keep an independently edited company visible if later refreshes leave fewer than two documents.
    overrides.stream().filter(change->"COMPANY".equals(change.scope())&&!change.month().isBefore(start))
        .map(change->new CompanyKey(change.direction(),change.key())).distinct().forEach(company->{
          long documentCount=groups.keySet().stream().filter(row->row.direction().equals(company.direction())&&row.contact().equals(company.contact())).count();
          if(documentCount>=2) return;
          Map<String,String> values=new TreeMap<>();companyTotals.getOrDefault(company,Map.of()).forEach((m,amount)->values.put(m,amount.toPlainString()));
          var synthetic=UUID.nameUUIDFromBytes((id+":"+company.direction()+":"+company.contact()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
          rows.add(new Row(company.direction(),company.contact(),company.contact(),Map.of(),values,synthetic,null,"COMPANY",null));
        });
    record ManualKey(UUID id,String direction,String description) {}
    Map<ManualKey,Map<String,String>> manualGroups=new LinkedHashMap<>();
    for(var line:savedManual) if(!line.month().isBefore(start)) manualGroups.computeIfAbsent(new ManualKey(line.itemId(),line.direction(),line.description()),k->new TreeMap<>()).put(line.month().toString(),line.amount().toPlainString());
    for(var item:manualItems) if(item.active()) for(var m=start;!m.isAfter(end);m=m.plusMonths(1))
      if(!m.isBefore(currentMonth) && ForecastCalculator.active(m,item.startMonth(),item.endMonth()) && (!"ONE_OFF".equals(item.recurrence()) || m.equals(item.startMonth())))
        manualGroups.computeIfAbsent(new ManualKey(item.id(),item.direction(),item.description()),k->new TreeMap<>()).put(m.toString(),item.amount().toPlainString());
    for(var change:overrides) if("MANUAL".equals(change.scope())&&!change.month().isBefore(start) && (change.month().isBefore(currentMonth) || manualItems.stream().anyMatch(item->item.active()&&item.id().toString().equals(change.key())&&item.direction().equals(change.direction())))) {
      var key=manualGroups.entrySet().stream().filter(entry->entry.getKey().id().toString().equals(change.key())&&entry.getKey().direction().equals(change.direction())&&entry.getValue().containsKey(change.month().toString())).map(Map.Entry::getKey).findFirst().orElse(null);
      if(key==null) key=manualItems.stream().filter(item->item.id().toString().equals(change.key())&&item.direction().equals(change.direction())).map(item->new ManualKey(item.id(),item.direction(),item.description())).findFirst().orElse(null);
      if(key==null) key=assumptions.manualItems(id,true).stream().filter(item->item.id().toString().equals(change.key())&&item.direction().equals(change.direction())).map(item->new ManualKey(item.id(),item.direction(),item.description())).findFirst().orElse(null);
      if(key!=null) manualGroups.computeIfAbsent(key,k->new TreeMap<>()).put(change.month().toString(),change.amount().toPlainString());
    }
    manualGroups.forEach((key,values)->rows.add(new Row(key.direction(),key.description(),key.description(),values,Map.of(),key.id(),manualNotes.get(key.id()),"MANUAL",positions.get(key.id()))));
    Map<String,String> companyNotes=new HashMap<>(); for(var note:notes.companyNotes(id)) companyNotes.put(note.company(),note.note());
    Map<String,Map<String,String>> highlights=new HashMap<>();
    for(var mark:store.highlights(id,start,end)) highlights.computeIfAbsent(mark.rowKey(),k->new TreeMap<>()).put(mark.month().toString(),mark.colour());
    return new Grid(id,List.copyOf(months),List.copyOf(rows),Map.copyOf(companyNotes),Map.copyOf(highlights));
  }
  private static String decimal(BigDecimal amount){return amount==null?null:amount.toPlainString();}
  private static Map<String,String> text(Map<String,BigDecimal> values){
    Map<String,String> result=new TreeMap<>();values.forEach((month,amount)->result.put(month,amount.toPlainString()));return result;
  }
  private static boolean synced(ForecastDataset data){return data.sync()!=null&&data.sync().lastSuccessfulSyncAt()!=null;}
  private static List<Contribution> documentLines(ForecastDataset data){
    return new ForecastCalculator().calculate(data).contributions().stream().filter(c->"DOCUMENT".equals(c.source())).toList();
  }
  private static ForecastGridRepository.Line line(Contribution c){
    return new ForecastGridRepository.Line(c.bucket(),c.sourceId(),c.splitSequence(),c.direction(),c.label()==null?"Unknown contact":c.label(),c.amount(),c.number());
  }
  private static BigDecimal staffingTotal(List<ForecastDataset.StaffingLine> staff,YearMonth month){
    BigDecimal total=BigDecimal.ZERO.setScale(2);
    for(var item:staff) if(item.active()&&ForecastCalculator.active(month,item.startMonth(),item.endMonth()))
      total=total.add(item.paymentFrequency()==null?item.monthlyCost():StaffingSchedule.monthly(item.hourlyRate(),item.weeklyHours(),item.paymentFrequency(),item.firstPayday(),item.employmentStart(),item.employmentEnd(),month));
    return total;
  }
  /**
   * Net amount that finished months listed but that did not move in them: still unpaid, or paid in a later month.
   * The carried balance drops it so it is counted once, in the month where it is now shown.
   */
  private static BigDecimal neverMoved(ForecastDataset data,List<ForecastGridRepository.Line> saved,List<ForecastGridRepository.Line> payments,
      Map<YearMonth,BigDecimal> anchors,YearMonth now){
    var outstanding=data.documents().stream().map(ForecastDataset.Document::id).collect(java.util.stream.Collectors.toSet());
    var since=anchors.keySet().stream().filter(m->!m.isAfter(now)).max(Comparator.naturalOrder()).orElse(YearMonth.of(1,1));
    BigDecimal net=BigDecimal.ZERO.setScale(2);
    for(var line:saved) {
      if(line.documentId()==null||!line.month().isBefore(now)||line.month().isBefore(since)) continue;
      boolean later=payments.stream().anyMatch(p->p.documentId().equals(line.documentId())&&p.month().isAfter(line.month()));
      if(!later&&!outstanding.contains(line.documentId())) continue;
      net="IN".equals(line.direction())?net.add(line.amount()):net.subtract(line.amount());
    }
    return net;
  }

  /**
   * Saves what the current month expects after a successful sync, so it is still there once the month is finished.
   * Only the current month is written; finished months are never rewritten. {@code actor} is null for a scheduled sync.
   */
  @Transactional
  public void record(UUID id,UUID actor){
    legacy.lockEntity(id);var now=calendar.currentMonth();
    var data=loader.load(new Entity(id,""),now);
    if(!synced(data)) return;
    var lines=documentLines(data).stream().filter(c->c.bucket().equals(now)).toList();
    var staffing=staffingTotal(assumptions.staffing(id,false),now);
    var saved=store.staffingTotals(id,now,now).get(now);
    boolean unchanged=store.months(id,now,now).containsKey(now)&&saved!=null&&saved.compareTo(staffing)==0
        &&signature(store.lines(id,now,now)).equals(signature(lines.stream().map(ForecastGridService::line).toList()));
    if(!unchanged) store.append(id,now,actor,lines,staffing);
    assumptions.captureManualMonth(id,now);
  }
  private static List<String> signature(List<ForecastGridRepository.Line> lines){
    return lines.stream().map(l->l.documentId()+"|"+l.splitSequence()+"|"+l.direction()+"|"+l.contact()+"|"+l.amount().stripTrailingZeros().toPlainString()).sorted().toList();
  }

  /** Colours one grid number. Display only, so finished months may be highlighted too. */
  @Transactional
  public void saveHighlight(CurrentUser user,UUID id,String monthValue,String rowKey,String colour) {
    access.requireWrite(user,id);
    var month=ForecastMonths.parse(monthValue);
    if(colour==null||!COLOURS.contains(colour)) throw ForecastValidation.invalid("colour","Choose red, yellow, green or no colour.");
    var matched=rowKey==null||rowKey.length()>600?null:ROW_KEY.matcher(rowKey);
    if(matched==null||!matched.matches()) throw ForecastValidation.invalid("rowKey","Choose a valid forecast row.");
    if(matched.group("company")!=null&&!notes.companyExists(id,matched.group("company"))) throw ForecastValidation.missing();
    if(matched.group("item")!=null&&!notes.targetExists(id,matched.group("source"),UUID.fromString(matched.group("item")))) throw ForecastValidation.missing();
    store.saveHighlight(id,UUID.fromString(user.subject()),month,rowKey,colour);
  }

  @Transactional
  public void saveAmount(CurrentUser user,UUID id,String monthValue,String direction,String scope,String key,BigDecimal amount) {
    access.requireWrite(user,id);
    var month=ForecastMonths.parse(monthValue);
    if(month.isBefore(calendar.currentMonth())) throw ForecastValidation.invalid("month","Past months cannot be edited.");
    if(direction==null||scope==null||!Set.of("IN","OUT").contains(direction)||!Set.of("COMPANY","DOCUMENT","MANUAL").contains(scope)) throw ForecastValidation.invalid("scope","Choose a valid forecast row.");
    var value=amount==null?null:ForecastValidation.money("amount",amount,false);
    if(value!=null&&value.signum()<0) throw ForecastValidation.invalid("amount","Enter zero or a positive amount.");
    var validatedKey=ForecastValidation.text("key",key,500);
    if(key.length()>500) throw ForecastValidation.invalid("key","Choose a valid forecast row.");
    if(!"COMPANY".equals(scope)) key=validatedKey;
    boolean exists;
    ForecastGridRepository.Line documentTemplate=null;
    UUID documentId=null;
    if("COMPANY".equals(scope)) {
      var companyKey=key;
      exists=store.companyExists(id,key,direction)||store.overrides(id,month,month).stream().anyMatch(item->item.scope().equals("COMPANY")&&item.direction().equals(direction)&&item.key().equals(companyKey));
    }
    else {
      UUID sourceId;
      try {sourceId=UUID.fromString(key);} catch(IllegalArgumentException failure) {throw ForecastValidation.invalid("key","Choose a valid forecast row.");}
      key=sourceId.toString();
      if("DOCUMENT".equals(scope)) {documentId=sourceId;documentTemplate=store.documentTemplate(id,sourceId,direction,month);exists=documentTemplate!=null;}
      else exists=assumptions.manualItems(id,false).stream().anyMatch(item->item.active()&&item.id().equals(sourceId)&&item.direction().equals(direction));
    }
    if(!exists) throw ForecastValidation.missing();
    legacy.lockEntity(id);
    if(month.isBefore(calendar.currentMonth())) throw ForecastValidation.invalid("month","Past months cannot be edited.");
    if(documentId!=null&&value!=null&&month.isAfter(calendar.currentMonth())&&!store.documentEligible(id,documentId)) throw ForecastValidation.missing();
    var change=new ForecastGridOverrides.Override(month,direction,scope,key,value,documentTemplate==null?null:documentTemplate.contact(),documentTemplate==null?null:documentTemplate.number());
    var changeKey=key;
    var old=store.overrides(id,month,month).stream().filter(item->item.scope().equals(scope)&&item.direction().equals(direction)&&item.key().equals(changeKey)).findFirst();
    var actor=UUID.fromString(user.subject());
    if(value==null) {
      if(old.isPresent()) {
        store.deactivateOverride(id,actor,old.get());
        legacy.audit(id,actor,month,"UPDATE",Map.of("amount",old.get().amount().toPlainString()),Map.of("scope",scope,"key",key,"direction",direction,"active",false));
      }
      return;
    }
    if(old.isPresent()&&"DOCUMENT".equals(scope)&&old.get().company()!=null) change=new ForecastGridOverrides.Override(month,direction,scope,key,value,old.get().company(),old.get().number());
    store.saveOverride(id,actor,change);
    legacy.audit(id,actor,month,"UPDATE",old.<Map<String,Object>>map(item->Map.of("amount",item.amount().toPlainString())).orElse(Map.of()),Map.of("scope",scope,"key",key,"direction",direction,"amount",value.toPlainString()));
  }
}
