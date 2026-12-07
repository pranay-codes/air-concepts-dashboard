package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.invoices.AttachmentViews;
import com.airconcepts.dashboard.vwork.*;
import com.airconcepts.dashboard.web.ProviderFailure;
import com.airconcepts.dashboard.xero.*;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JobSheetDeliveryTest {
  private static final byte[] PDF = "%PDF-1.7".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
  private final JobSheetRepository sheets = mock(JobSheetRepository.class);
  private final VworkGroupsRepository groups = mock(VworkGroupsRepository.class);
  private final VworkConnectionService vwork = mock(VworkConnectionService.class);
  private final VworkClient provider = mock(VworkClient.class);
  private final XeroConnectionService xero = mock(XeroConnectionService.class);
  private final XeroAttachmentClient attachments = mock(XeroAttachmentClient.class);
  private final JobSheetPdf pdf = mock(JobSheetPdf.class);
  private final Clock clock = Clock.fixed(Instant.parse("2026-12-07T00:00:00Z"), ZoneOffset.UTC);
  private final JobSheetDelivery worker = new JobSheetDelivery(sheets, groups, vwork, xero, attachments, pdf, clock);
  private final UUID entity = UUID.randomUUID(), tenant = UUID.randomUUID(), invoice = UUID.randomUUID(), job = UUID.randomUUID();
  private final UUID delivery = UUID.randomUUID(), attachment = UUID.randomUUID();
  private final TenantAccess access = new TenantAccess(entity, tenant, UUID.randomUUID(), "synthetic", Set.of(XeroScopes.ATTACHMENTS_WRITE));
  private final VworkCredential credential = new VworkCredential("synthetic");
  private final String name = "job-sheet-123.pdf";
  private final VworkJobSheet report = new VworkJobSheet("123", List.of(), List.of());

  @Test void attachesOnePdfUsingTheConfirmedDraftAndOrganisation() throws IOException {
    var first = attempt(1, false);
    inputs();
    when(pdf.render(report, clock.instant())).thenReturn(PDF);
    when(sheets.startUpload(first, PDF.length, JobSheetDelivery.digest(PDF))).thenReturn(true);
    when(attachments.uploadPdf(access, invoice, name, PDF)).thenReturn(attachment);
    worker.deliver(first);
    var order = inOrder(sheets, attachments);
    order.verify(attachments).list(access, invoice);
    order.verify(sheets).startUpload(first, PDF.length, JobSheetDelivery.digest(PDF));
    order.verify(attachments).uploadPdf(access, invoice, name, PDF);
    order.verify(sheets).attached(first, attachment);
  }

  @Test void reconcilesAnUnknownUploadWithTheActualContentBeforeRetrying() {
    var retry = attempt(2, true);
    when(xero.systemAccess(entity)).thenReturn(access);
    when(attachments.list(access, invoice)).thenReturn(List.of(
        new AttachmentViews.Attachment(attachment, name, "application/pdf", PDF.length, true)));
    when(attachments.file(access, invoice, attachment)).thenReturn(new AttachmentViews.File(name, "application/pdf", PDF, true));
    worker.deliver(retry);
    verify(sheets).attached(retry, attachment);
    verify(attachments, never()).uploadPdf(any(), any(), any(), any());
    verifyNoInteractions(vwork, pdf);
  }

  @Test void uploadTimeoutAndRateLimitKeepTheSameInvoiceAndScheduleARecheck() throws IOException {
    var first = attempt(1, false);
    inputs();
    when(pdf.render(report, clock.instant())).thenReturn(PDF);
    when(sheets.startUpload(first, PDF.length, JobSheetDelivery.digest(PDF))).thenReturn(true);
    when(attachments.uploadPdf(access, invoice, name, PDF))
        .thenThrow(new ProviderFailure("XERO_UNAVAILABLE", "safe", 0))
        .thenThrow(new ProviderFailure("XERO_RATE_LIMITED", "safe", 429, 600));
    worker.deliver(first);
    worker.deliver(first);
    verify(sheets).failed(eq(first), eq(true), eq("XERO_UNAVAILABLE"), eq(0), notNull());
    verify(sheets).failed(eq(first), eq(false), eq("XERO_RATE_LIMITED"), eq(429),
        argThat(time -> !time.isBefore(clock.instant().plusSeconds(600))));
  }

  @Test void aRateLimitedReconciliationLeavesTheEarlierWriteUnconfirmed() {
    var retry = attempt(2, true);
    when(xero.systemAccess(entity)).thenReturn(access);
    when(attachments.list(access, invoice)).thenThrow(new ProviderFailure("XERO_RATE_LIMITED", "safe", 429, 600));
    worker.deliver(retry);
    verify(sheets).failed(eq(retry), eq(true), eq("XERO_RATE_LIMITED"), eq(429), notNull());
    verify(attachments, never()).uploadPdf(any(), any(), any(), any());
  }

  @Test void providerAndPdfFailuresRemainVisibleWithoutUploading() throws IOException {
    var first = attempt(1, false);
    inputs();
    when(pdf.render(report, clock.instant())).thenThrow(new JobSheetPdf.TooLarge(), new IOException("bad image"));
    worker.deliver(first);
    worker.deliver(first);
    when(provider.jobSheet(eq(credential), eq("123"), any()))
        .thenThrow(new VworkFailure("VWORK_JOB_NOT_FOUND", "safe", 404, null));
    worker.deliver(first);
    verify(sheets).failed(first, false, "JOB_SHEET_TOO_LARGE", null, null);
    verify(sheets).failed(first, false, "JOB_SHEET_PDF_FAILED", null, null);
    verify(sheets).failed(first, false, "VWORK_JOB_NOT_FOUND", 404, null);
    verify(attachments, never()).uploadPdf(any(), any(), any(), any());
  }

  @Test void glVjRecreatesOnlyThePreviouslyConfirmedAttachment() throws IOException {
    var replacement = new JobSheetRepository.Delivery(delivery, entity, job, tenant, invoice, "123", 1,
        null, null, UUID.randomUUID(), attachment);
    inputs();
    when(attachments.list(access, invoice)).thenReturn(List.of(
        new AttachmentViews.Attachment(attachment, name, "application/pdf", 4, true)));
    when(pdf.render(report, clock.instant())).thenReturn(PDF);
    when(sheets.startUpload(replacement, PDF.length, JobSheetDelivery.digest(PDF))).thenReturn(true);
    when(attachments.uploadPdf(access, invoice, name, PDF)).thenReturn(attachment);
    worker.deliver(replacement);
    verify(attachments).uploadPdf(access, invoice, name, PDF);
    verify(sheets).attached(replacement, attachment);
  }

  @Test void glVjDoesNotReplaceAnUnrelatedSameNameFile() {
    var replacement = new JobSheetRepository.Delivery(delivery, entity, job, tenant, invoice, "123", 1,
        null, null, UUID.randomUUID(), attachment);
    when(xero.systemAccess(entity)).thenReturn(access);
    when(attachments.list(access, invoice)).thenReturn(List.of(
        new AttachmentViews.Attachment(UUID.randomUUID(), name, "application/pdf", 4, true)));
    worker.deliver(replacement);
    verify(sheets).failed(replacement, false, "JOB_SHEET_FILENAME_IN_USE", null, null);
    verify(attachments, never()).uploadPdf(any(), any(), any(), any());
  }

  @Test void glVjReconcilesAndRetriesWhenTheRecordedOldAttachmentRemains() throws IOException {
    var replacement = new JobSheetRepository.Delivery(delivery, entity, job, tenant, invoice, "123", 2,
        PDF.length, JobSheetDelivery.digest(PDF), UUID.randomUUID(), attachment);
    inputs();
    when(attachments.list(access, invoice)).thenReturn(List.of(
        new AttachmentViews.Attachment(attachment, name, "application/pdf", 4, true)));
    when(pdf.render(report, clock.instant())).thenReturn(PDF);
    when(sheets.startUpload(replacement, PDF.length, JobSheetDelivery.digest(PDF))).thenReturn(true);
    when(attachments.uploadPdf(access, invoice, name, PDF)).thenReturn(attachment);
    worker.deliver(replacement);
    verify(attachments).uploadPdf(access, invoice, name, PDF);
    verify(sheets).attached(replacement, attachment);
  }

  @Test void aReconnectedOrganisationCannotReceiveAnotherTenantsPdf() {
    var first = attempt(1, false);
    when(xero.systemAccess(entity)).thenReturn(new TenantAccess(entity, UUID.randomUUID(), UUID.randomUUID(), "synthetic"));
    worker.deliver(first);
    verify(sheets).failed(first, false, "JOB_SHEET_XERO_ORGANISATION_CHANGED", null, null);
    verifyNoInteractions(vwork, attachments);
  }

  private JobSheetRepository.Delivery attempt(int number, boolean uploaded) {
    return new JobSheetRepository.Delivery(delivery, entity, job, tenant, invoice, "123", number,
        uploaded ? PDF.length : null, uploaded ? JobSheetDelivery.digest(PDF) : null, UUID.randomUUID(), null);
  }

  private void inputs() {
    assertThat(access.tenantId()).isEqualTo(tenant);
    when(xero.systemAccess(entity)).thenReturn(access);
    when(attachments.list(access, invoice)).thenReturn(List.of());
    when(vwork.syncAccess()).thenReturn(new VworkConnectionService.Access("1", credential, provider, false));
    when(provider.jobSheet(eq(credential), eq("123"), any())).thenReturn(report);
  }
}
