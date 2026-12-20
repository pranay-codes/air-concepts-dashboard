package com.airconcepts.dashboard.security;

/** Application roles. Always looked up on the server through {@link RoleLookup}, never read from a token. */
public enum Role {
  DIRECTOR,
  FINANCIAL_ADMIN,
  STANDARD_USER,
  /** Fixed unrestricted access. Not configurable on the Permissions page and never a schedulable resource. */
  ADMIN;

  /** Unrestricted access to every module and administrative function, independent of configurable permissions. */
  public boolean fullAccess() { return this == DIRECTOR || this == ADMIN; }

  /** Whether the person may be assigned appointments, jobs or other work. */
  public boolean schedulable() { return this != ADMIN; }
}
