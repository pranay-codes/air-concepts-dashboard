package com.airconcepts.dashboard.vworkjobs;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Authenticates a vWork webhook (GL-VJ-09). vWork documents an HMAC-SHA-256 hex digest in the
 * X-Vwork-Webhook-Signature-Hmac-Sha-256 header, keyed with the API key, over the body with line breaks and whitespace
 * removed. Because the docs also describe the "raw" body, either form is accepted. The comparison takes constant time.
 */
public final class VworkWebhookVerifier {
  public static final String HEADER = "X-Vwork-Webhook-Signature-Hmac-Sha-256";
  private VworkWebhookVerifier() {}

  public static boolean verify(byte[] key, byte[] body, String header) {
    if (key == null || key.length == 0 || body == null || header == null) return false;
    String presented = header.strip().toLowerCase(java.util.Locale.ROOT);
    if (!presented.matches("[0-9a-f]{64}")) return false;
    byte[] expectedRaw = hmac(key, body);
    byte[] expectedStripped = hmac(key, stripWhitespace(body));
    byte[] actual = HexFormat.of().parseHex(presented);
    // Both comparisons always run, so timing does not reveal which form matched.
    boolean raw = MessageDigest.isEqual(expectedRaw, actual);
    boolean stripped = MessageDigest.isEqual(expectedStripped, actual);
    return raw | stripped;
  }

  static String sign(byte[] key, byte[] body) { return HexFormat.of().formatHex(hmac(key, body)); }

  static byte[] stripWhitespace(byte[] body) {
    var out = new java.io.ByteArrayOutputStream(body.length);
    for (byte b : body) if (b != ' ' && b != '\t' && b != '\r' && b != '\n') out.write(b);
    return out.toByteArray();
  }

  private static byte[] hmac(byte[] key, byte[] body) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(key, "HmacSHA256"));
      return mac.doFinal(body);
    } catch (NoSuchAlgorithmException | InvalidKeyException impossible) { throw new IllegalStateException("HMAC-SHA-256 unavailable", impossible); }
  }

  static String sha256(byte[] body) {
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body)); }
    catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
  }
  @SuppressWarnings("unused") private static final java.nio.charset.Charset UTF8 = StandardCharsets.UTF_8;
}
