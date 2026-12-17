package com.airconcepts.dashboard.security;

/** Effective access to a dashboard module. */
public enum ModulePermission {
  NO_ACCESS, READ_ONLY, READ_WRITE;

  public boolean allowsRead() { return this != NO_ACCESS; }
  public boolean allowsWrite() { return this == READ_WRITE; }
}
