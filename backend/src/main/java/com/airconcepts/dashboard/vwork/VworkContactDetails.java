package com.airconcepts.dashboard.vwork;

import jakarta.validation.constraints.Size;

/** Contact values are text throughout; extra people and typed values remain readable in notes. */
@io.swagger.v3.oas.annotations.media.Schema(name = "VworkContactDetails")
public record VworkContactDetails(
    @Size(max=500) String firstName, @Size(max=500) String lastName,
    @Size(max=1000) String email, @Size(max=40) String mobile, @Size(max=40) String fax,
    @Size(max=2000) String billingAddress, @Size(max=2000) String deliveryAddress,
    @Size(max=5000) String additionalDetails) {
  @Override public String toString() { return "VworkContactDetails[redacted]"; }
}
