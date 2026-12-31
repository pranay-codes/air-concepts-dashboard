package com.airconcepts.dashboard.web;

import com.airconcepts.dashboard.addresses.AddressLookup;
import com.airconcepts.dashboard.security.CurrentUserResolver;
import com.airconcepts.dashboard.security.Role;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.List;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** SR-ADDR-01. The register is public and belongs to no entity, so access follows the role and the Requests module. */
@RestController
@SecurityRequirement(name = "bearerAuth")
@RequestMapping(value = "/api/v1/service-requests/addresses", produces = MediaType.APPLICATION_JSON_VALUE)
public class AddressController {
  private final CurrentUserResolver users;
  private final AddressLookup addresses;
  public AddressController(CurrentUserResolver users, AddressLookup addresses) { this.users = users; this.addresses = addresses; }

  @GetMapping
  @Operation(operationId = "searchAddresses", summary = "Suggest up to 8 New Zealand addresses from the LINZ register")
  public ResponseEntity<List<String>> search(@AuthenticationPrincipal Jwt jwt, @RequestParam String search) {
    users.from(jwt).requireRole(Role.DIRECTOR, Role.FINANCIAL_ADMIN, Role.STANDARD_USER);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(addresses.search(search));
  }
}
