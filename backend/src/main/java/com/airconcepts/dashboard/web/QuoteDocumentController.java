package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.security.CurrentUserResolver;
import com.airconcepts.dashboard.security.Role;
import com.airconcepts.dashboard.workitems.QuoteDocumentService;
import com.airconcepts.dashboard.workitems.QuoteDocumentViews.QuoteDocument;
import com.airconcepts.dashboard.workitems.QuoteDocumentViews.QuoteDocumentSave;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** QV-03 and QV-04: one quote read from and written to Xero. The service checks module, entity and tenant. */
@RestController
@SecurityRequirement(name = "bearerAuth")
@RequestMapping(value = "/api/v1/entities/{entityId}/work-items/{itemId}/quote-document",
    produces = MediaType.APPLICATION_JSON_VALUE)
public class QuoteDocumentController {
  private final CurrentUserResolver users;
  private final QuoteDocumentService documents;

  public QuoteDocumentController(CurrentUserResolver users, QuoteDocumentService documents) {
    this.users = users;
    this.documents = documents;
  }

  private CurrentUser current(Jwt jwt) {
    var user = users.from(jwt);
    user.requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    return user;
  }

  @GetMapping
  @Operation(operationId = "getQuoteDocument", summary = "Read a quote and its lines from Xero")
  public ResponseEntity<QuoteDocument> get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId,
      @PathVariable UUID itemId) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(documents.get(current(jwt), entityId, itemId));
  }

  @PutMapping
  @Operation(operationId = "saveQuoteDocument", summary = "Change the lines and expiry date of a draft quote in Xero")
  public ResponseEntity<QuoteDocument> save(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID entityId,
      @PathVariable UUID itemId, @Valid @RequestBody QuoteDocumentSave body) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(documents.save(current(jwt), entityId, itemId, body));
  }
}
