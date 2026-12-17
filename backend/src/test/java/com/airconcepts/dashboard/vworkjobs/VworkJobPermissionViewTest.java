package com.airconcepts.dashboard.vworkjobs;
import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
class VworkJobPermissionViewTest {
  @Test void def087_jobWithoutQuoteOrInvoiceAccessOmitsTheirDetails() {
    var quote = new VworkJobViews.Quote(UUID.randomUUID(),UUID.randomUUID(),"SECRET-QUOTE","SENT","QUOTED",null);
    var invoice = new VworkJobViews.Invoice(UUID.randomUUID(),"SECRET-INVOICE","PAID",true,"100","0",null,null,null,null,null,Instant.EPOCH);
    var job = new VworkJobViews.Job("1",UUID.randomUUID(),"Entity","Job","Customer","Work","COMPLETED",null,null,null,false,
        quote,invoice,"INVOICED","REVIEW_AND_SEND","reason",null,null,false,null,Instant.EPOCH,0,null);
    var filtered = job.forModules(false,false);
    assertNull(filtered.quote());
    assertNull(filtered.invoice());
    assertEquals("RESTRICTED",filtered.invoicingStatus());
    assertNull(filtered.nextAction());
    assertNull(filtered.reviewReason());
  }
}
