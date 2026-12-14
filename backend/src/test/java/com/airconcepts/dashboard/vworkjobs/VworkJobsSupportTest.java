package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.security.Role;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.airconcepts.dashboard.config.VworkJobsConfig;
import com.airconcepts.dashboard.workitems.sync.InvoiceStatusRefresh;
import com.airconcepts.dashboard.xero.XeroConnectionService;
import com.airconcepts.dashboard.xero.DraftInvoice;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

/** Small supporting pieces: links, invoicing status, billing drafts, email senders and the background tick. */
class VworkJobsSupportTest {
  @Test void glvj08_eachInvoicingStatusMapsToItsRequiredNextAction() {
    assertThat(InvoicingStatus.READY_TO_INVOICE.nextAction()).isEqualTo("READY_TO_INVOICE");
    assertThat(InvoicingStatus.INVOICE_CREATED.nextAction()).isEqualTo("REVIEW_AND_SEND");
    assertThat(InvoicingStatus.NEEDS_REVIEW.nextAction()).isEqualTo("REVIEW_INVOICE_MATCH");
    for (var done : new InvoicingStatus[]{InvoicingStatus.NOT_COMPLETED, InvoicingStatus.INVOICED, InvoicingStatus.NO_INVOICE_NEEDED}) {
      assertThat(done.nextAction()).isNull();
      assertThat(done.outstanding()).isFalse();
    }
  }

  @Test void def007_aVworkJobLinkIsShownByDefaultAndCanBeTurnedOffOrReplaced() throws java.io.IOException {
    assertThat(configuredLinks(null).vworkJob("53573969")).isEqualTo("https://go.vworkapp.com/html_client/jobs/53573969");
    assertThat(configuredLinks("").vworkJob("53573969")).isNull();
    assertThat(configuredLinks("https://vwork.example.invalid/{id}").vworkJob("5")).isEqualTo("https://vwork.example.invalid/5");
  }

  /** The links as application.yml configures them, without reading this machine's environment. */
  private static ExternalLinks configuredLinks(String override) throws java.io.IOException {
    var sources = new org.springframework.core.env.MutablePropertySources();
    if (override != null) sources.addLast(new org.springframework.core.env.MapPropertySource("environment",
        java.util.Map.of("VWORK_JOB_URL_TEMPLATE", override)));
    new org.springframework.boot.env.YamlPropertySourceLoader()
        .load("application", new org.springframework.core.io.FileSystemResource("src/main/resources/application.yml"))
        .forEach(sources::addLast);
    return new ExternalLinks(new org.springframework.core.env.PropertySourcesPropertyResolver(sources)
        .getProperty("dashboard.vwork.job-url-template"));
  }

  @Test void glvj07_linksAreOnlyBuiltFromSafeValues() {
    var invoice = UUID.randomUUID();
    var links = new ExternalLinks("https://vwork.example.invalid/jobs/{id}");
    // DEF-011, DEF-012: links open the edit page, and only a Director or Financial Admin may edit an invoice.
    for (var role : new Role[] {Role.DIRECTOR, Role.FINANCIAL_ADMIN}) {
      assertThat(links.xeroInvoice(invoice, role)).isEqualTo("https://go.xero.com/app/invoicing/edit/" + invoice);
      assertThat(links.xeroInvoice("!abc12", invoice, role))
          .isEqualTo("https://go.xero.com/app/!abc12/invoicing/edit/" + invoice);
      assertThat(links.xeroQuote("!abc12", invoice, role))
          .isEqualTo("https://go.xero.com/app/!abc12/quotes/edit/" + invoice);
    }
    assertThat(links.xeroInvoice(invoice, Role.STANDARD_USER)).isNull();
    assertThat(links.xeroInvoice("!abc12", invoice, Role.STANDARD_USER)).isNull();
    assertThat(links.xeroInvoice(invoice, null)).isNull();
    assertThat(links.xeroInvoice("../evil.example", invoice, Role.DIRECTOR))
        .isEqualTo("https://go.xero.com/app/invoicing/edit/" + invoice);
    assertThat(links.xeroQuote(invoice)).isEqualTo("https://go.xero.com/app/quotes/edit/" + invoice);
    assertThat(links.xeroInvoice(null, Role.DIRECTOR)).isNull();
    assertThat(links.vworkJob("8621412")).isEqualTo("https://vwork.example.invalid/jobs/8621412");
    assertThat(links.vworkJob("5/../../x")).isNull();
    assertThat(links.vworkJob(null)).isNull();
  }

  @Test void glvj07_aVworkLinkIsOmittedUnlessAnHttpsTemplateWithAnIdIsConfigured() {
    assertThat(ExternalLinks.withoutVwork().vworkJob("5")).isNull();
    assertThat(new ExternalLinks("http://insecure.example.invalid/{id}").vworkJob("5")).isNull();
    assertThat(new ExternalLinks("https://no-placeholder.example.invalid/jobs").vworkJob("5")).isNull();
    assertThat(new ExternalLinks("javascript:alert({id})").vworkJob("5")).isNull();
  }

  @Test void glvj05_aBillingDraftUsesOnlyWhatTheUserSuppliedAndSumsTheLines() {
    var contact = UUID.randomUUID();
    var draft = DraftInvoice.fromBilling(contact, " Acme ", " J-55 ", LocalDate.of(2026, 12, 2), "nzd", "Exclusive", List.of(
        new DraftInvoice.Line("Callout", new BigDecimal("2"), new BigDecimal("50.00"), null, "200", "OUTPUT2", null, List.of()),
        new DraftInvoice.Line("Parts", BigDecimal.ONE, new BigDecimal("12.50"), null, "200", "OUTPUT2", null, List.of())));
    assertThat(draft.customer()).isEqualTo("Acme");
    assertThat(draft.reference()).isEqualTo("J-55");
    assertThat(draft.currency()).isEqualTo("NZD");
    assertThat(draft.quoteNumber()).isNull();
    assertThat(draft.quoteTotal()).isEqualByComparingTo("112.50");
    assertThat(draft.fingerprint()).matches("[0-9a-f]{64}");
  }

  @Test void glvj05_aBillingDraftMissingAnyRequiredValueIsRefusedNotCompleted() {
    var good = new DraftInvoice.Line("Callout", BigDecimal.ONE, BigDecimal.TEN, null, "200", "OUTPUT2", null, List.of());
    var date = LocalDate.of(2026, 12, 2);
    var contact = UUID.randomUUID();
    assertThatThrownBy(() -> DraftInvoice.fromBilling(null, "Acme", "J-55", date, "NZD", "Exclusive", List.of(good))).isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> DraftInvoice.fromBilling(contact, "Acme", null, date, "NZD", "Exclusive", List.of(good))).isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> DraftInvoice.fromBilling(contact, "Acme", "J-55", date, "NZ", "Exclusive", List.of(good))).isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> DraftInvoice.fromBilling(contact, "Acme", "J-55", date, "NZD", "Other", List.of(good))).isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> DraftInvoice.fromBilling(contact, "Acme", "J-55", date, "NZD", "Exclusive", List.of())).isInstanceOf(RuntimeException.class);
    for (var line : List.of(
        new DraftInvoice.Line(" ", BigDecimal.ONE, BigDecimal.TEN, null, "200", "OUTPUT2", null, List.of()),
        new DraftInvoice.Line("x", BigDecimal.ZERO, BigDecimal.TEN, null, "200", "OUTPUT2", null, List.of()),
        new DraftInvoice.Line("x", BigDecimal.ONE, new BigDecimal("-1"), null, "200", "OUTPUT2", null, List.of()),
        new DraftInvoice.Line("x", BigDecimal.ONE, BigDecimal.TEN, null, null, "OUTPUT2", null, List.of()),
        new DraftInvoice.Line("x", BigDecimal.ONE, BigDecimal.TEN, null, "200", " ", null, List.of())))
      assertThatThrownBy(() -> DraftInvoice.fromBilling(contact, "Acme", "J-55", date, "NZD", "Exclusive", List.of(line))).isInstanceOf(RuntimeException.class);
  }

  @Test void glvj04_theEmailSenderSendsPlainTextFromTheConfiguredAddress() {
    var mail = mock(JavaMailSender.class);
    new SmtpEmailSender(mail, "no-reply@example.invalid").send("finance@example.invalid", "Ready to Invoice: J-55", "Body");
    var captor = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
    verify(mail).send(captor.capture());
    assertThat(captor.getValue().getFrom()).isEqualTo("no-reply@example.invalid");
    assertThat(captor.getValue().getTo()).containsExactly("finance@example.invalid");
    assertThat(captor.getValue().getSubject()).isEqualTo("Ready to Invoice: J-55");
  }

  @SuppressWarnings("unchecked")
  @Test void glvj04_emailStaysOffUnlessEnabledWithAHostAndASender() {
    ObjectProvider<JavaMailSender> none = mock(ObjectProvider.class);
    ObjectProvider<JavaMailSender> some = mock(ObjectProvider.class);
    when(some.getIfAvailable()).thenReturn(mock(JavaMailSender.class));
    var config = new VworkJobsConfig();
    assertThat(config.emailSender(false, "", "", none)).isInstanceOf(LoggingEmailSender.class);
    assertThat(config.emailSender(true, "no-reply@example.invalid", "smtp.example.invalid", some)).isInstanceOf(SmtpEmailSender.class);
    assertThatThrownBy(() -> config.emailSender(true, "", "smtp.example.invalid", some)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> config.emailSender(true, "not-an-address", "smtp.example.invalid", some)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> config.emailSender(true, "no-reply@example.invalid", "", some)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> config.emailSender(true, "no-reply@example.invalid", "smtp.example.invalid", none)).isInstanceOf(IllegalStateException.class);
  }

  @Test void glvj04_theLoggingSenderNeverThrowsAndNeedsNoConfiguration() {
    new LoggingEmailSender().send("someone@example.invalid", "subject", "body");
  }

  @Test void glvj09_aFailingBackgroundTaskNeverStopsTheOthers() {
    var webhooks = mock(VworkWebhookProcessor.class);
    var notes = mock(VworkJobNoteService.class);
    var emails = mock(JobNotificationService.class);
    var repository = mock(VworkJobRepository.class);
    var workflow = mock(AutomaticDraftInvoice.class);
    var inbox = mock(VworkWebhookInbox.class);
    when(webhooks.processDue(anyInt())).thenThrow(new IllegalStateException("database"));
    when(repository.uncheckedCompleted(anyInt())).thenReturn(List.of(new VworkJobRepository.RecheckTarget(UUID.randomUUID(), "55")));
    when(repository.invoiceRefreshDue(any())).thenReturn(List.of());
    var scheduler = new VworkJobsScheduler(webhooks, notes, emails, repository, workflow, inbox, Clock.fixed(Instant.parse("2026-12-02T01:00:00Z"), ZoneOffset.UTC),
        mock(InvoiceStatusRefresh.class), mock(XeroConnectionService.class), 25);
    scheduler.tick();
    verify(notes).retryDue(anyInt());
    verify(emails).dispatchDue(anyInt());
    verify(workflow).evaluate(any(), eq("55"));
    verify(inbox).purge(any());
  }

  @Test void glvj04_theRecheckIsBoundedAndEachJobIsEvaluatedOnce() {
    var repository = mock(VworkJobRepository.class);
    var workflow = mock(AutomaticDraftInvoice.class);
    var entity = UUID.randomUUID();
    var targets = new java.util.ArrayList<VworkJobRepository.RecheckTarget>();
    for (int i = 0; i < 10; i++) targets.add(new VworkJobRepository.RecheckTarget(entity, Integer.toString(i % 4)));
    when(repository.uncheckedCompleted(anyInt())).thenReturn(targets);
    var invoices = mock(InvoiceStatusRefresh.class);
    var scheduler = new VworkJobsScheduler(mock(VworkWebhookProcessor.class), mock(VworkJobNoteService.class), mock(JobNotificationService.class),
        repository, workflow, mock(VworkWebhookInbox.class), Clock.fixed(Instant.parse("2026-12-02T01:00:00Z"), ZoneOffset.UTC),
        invoices, mock(XeroConnectionService.class), 3);
    assertThat(scheduler.recheck()).isEqualTo(3);
    // GL-XB-01: the repository applies each organisation's stored interval, measured from now.
    verify(repository).invoiceRefreshDue(Instant.parse("2026-12-02T01:00:00Z"));
    verify(workflow, times(3)).evaluate(eq(entity), anyString());
    when(workflow.evaluate(eq(entity), eq("0"))).thenThrow(new IllegalStateException("xero"));
    assertThat(scheduler.recheck()).isEqualTo(3);
  }

  @Test void glXb03_eachDueEntityIsRefreshedOnItsOwnAndAFailureDoesNotStopTheRest() {
    var repository = mock(VworkJobRepository.class);
    var invoices = mock(InvoiceStatusRefresh.class);
    UUID first = UUID.randomUUID(), second = UUID.randomUUID();
    when(repository.uncheckedCompleted(anyInt())).thenReturn(List.of());
    when(repository.invoiceRefreshDue(any())).thenReturn(List.of(first, second));
    when(invoices.refresh(eq(first), any())).thenThrow(new IllegalStateException("xero"));
    when(invoices.refresh(eq(second), any())).thenReturn(new InvoiceStatusRefresh.Result(2, 0, 0));
    var scheduler = new VworkJobsScheduler(mock(VworkWebhookProcessor.class), mock(VworkJobNoteService.class), mock(JobNotificationService.class),
        repository, mock(AutomaticDraftInvoice.class), mock(VworkWebhookInbox.class),
        Clock.fixed(Instant.parse("2026-12-02T01:00:00Z"), ZoneOffset.UTC), invoices, mock(XeroConnectionService.class), 3);
    assertThat(scheduler.recheck()).isEqualTo(2);
  }
}
