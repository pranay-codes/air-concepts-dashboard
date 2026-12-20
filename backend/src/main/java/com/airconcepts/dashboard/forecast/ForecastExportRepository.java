package com.airconcepts.dashboard.forecast;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
@Repository
public class ForecastExportRepository {
  private final JdbcTemplate jdbc;
  public ForecastExportRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
  public String entityCode(UUID entity){
    var code=jdbc.query("select code from public.entities where id=? and archived_at is null",(r,n)->r.getString(1),entity).stream().findFirst().orElseThrow(ForecastValidation::missing);
    if(!code.matches("[a-z0-9][a-z0-9_-]{0,79}"))throw ForecastValidation.invalid("entity","Entity code is invalid for export.");return code;
  }
  public void recordGrid(UUID entity,UUID actor,YearMonth start,ForecastGridService.Grid grid,Instant generated){
    BigDecimal receipts=grid.months().stream().map(ForecastGridService.Month::moneyIn).filter(Objects::nonNull).map(BigDecimal::new).reduce(BigDecimal.ZERO,BigDecimal::add);
    BigDecimal payments=grid.months().stream().map(ForecastGridService.Month::moneyOut).filter(Objects::nonNull).map(BigDecimal::new).reduce(BigDecimal.ZERO,BigDecimal::add);
    var closing=grid.months().getLast().closing();
    int inserted=jdbc.update("insert into public.forecast_exports(id,entity_id,start_month,generated_by,generated_at,template_version,receipts_total,payments_total,closing_total,reconciled,warnings) "
        +"select ?,?,?,?,?,'grid-v2',?,?,?,true,'[]'::jsonb where exists(select 1 from public.entities where id=? and archived_at is null) "
        +"and exists(select 1 from public.staff_users where id=? and active and role in ('DIRECTOR','ADMIN','FINANCIAL_ADMIN'))",UUID.randomUUID(),entity,start.atDay(1),actor,Timestamp.from(generated),receipts,payments,closing==null?null:new BigDecimal(closing),entity,actor);
    if(inserted!=1)throw ForecastValidation.missing();
  }
}
