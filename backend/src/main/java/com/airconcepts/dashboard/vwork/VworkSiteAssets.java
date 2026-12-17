package com.airconcepts.dashboard.vwork;

import java.math.BigInteger;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * DEF-085: resolves the vWork asset for a site address, reusing before creating. One asset per site within the entity's
 * vWork group. vWork documents no asset search and no idempotency, so the whole list is read, and a lock per group and
 * address stops this (single) API instance creating the same site twice.
 */
public final class VworkSiteAssets {
  /** The only matching asset is disabled in vWork, which cannot take jobs. */
  public static final class Disabled extends RuntimeException {
    Disabled() { super("The vWork asset for this site is disabled. Enable it in vWork, then retry."); }
  }
  private static final int MAX_NAME = 500;
  private final Object[] locks = new Object[64];
  public VworkSiteAssets() { for (int i = 0; i < locks.length; i++) locks[i] = new Object(); }

  public String resolve(VworkClient client, VworkCredential credential, String groupId, String customerId,
      String address, Supplier<String> entityName) {
    if (!SiteAddress.valid(address)) throw new IllegalArgumentException(SiteAddress.INVALID);
    String site = address.strip(), key = SiteAddress.key(site);
    synchronized (locks[Math.floorMod((groupId + '\n' + key).hashCode(), locks.length)]) {
      var assets = client.assets(credential);
      var existing = match(assets, key, groupId, customerId);
      if (existing != null) return existing;
      String name = limit(site);
      if (assets.stream().anyMatch(asset -> asset.name().strip().equalsIgnoreCase(limit(site))))
        name = limit(site, " (" + entityName.get() + ")");
      try {
        return client.createAsset(credential, name, site, groupId).id();
      } catch (VworkFailure rejected) {
        // Someone else may have added the site between the read and the write (names are unique in vWork).
        if (rejected.upstreamStatus() < 400 || rejected.upstreamStatus() >= 500) throw rejected;
        var added = match(client.assets(credential), key, groupId, customerId);
        if (added == null) throw rejected;
        return added;
      }
    }
  }

  private static String match(List<VworkClient.Asset> assets, String key, String groupId, String customerId) {
    var matches = assets.stream()
        .filter(asset -> key.equals(SiteAddress.key(asset.address() == null || asset.address().isBlank() ? asset.name() : asset.address())))
        .filter(asset -> usable(asset, groupId, customerId))
        .sorted(Comparator.comparing(asset -> new BigInteger(asset.id())))
        .toList();
    if (matches.isEmpty()) return null;
    return matches.stream().filter(VworkClient.Asset::enabled).findFirst().orElseThrow(Disabled::new).id();
  }

  /** Another entity's assets are never used; an ungrouped asset only when it belongs to this job's customer. */
  private static boolean usable(VworkClient.Asset asset, String groupId, String customerId) {
    return asset.groupIds().isEmpty() ? customerId != null && customerId.equals(asset.customerId())
        : Set.of(groupId).equals(asset.groupIds());
  }

  private static String limit(String value) { return value.length() <= MAX_NAME ? value : value.substring(0, MAX_NAME).strip(); }
  private static String limit(String value, String suffix) {
    return (value.length() + suffix.length() <= MAX_NAME ? value : value.substring(0, MAX_NAME - suffix.length()).strip()) + suffix;
  }
}
