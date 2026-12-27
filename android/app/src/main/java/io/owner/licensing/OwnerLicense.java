package io.owner.licensing;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.*;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.regex.*;

/** Offline verifier for SRS-compatible owner-issued licenses. Only the public key is shipped. */
public final class OwnerLicense {
    private OwnerLicense() {}
    public enum Status { VALID, INVALID, EXPIRED, WRONG_APP, WRONG_INSTALL, CLOCK_ROLLBACK, STORAGE_ERROR, NOT_ACTIVATED }
    // These claims are ASCII by construction, so reject escaped, nested, duplicate or extra fields.
    private static final Pattern FIELD = Pattern.compile("\\s*\"([A-Za-z]+)\"\\s*:\\s*\"([A-Za-z0-9_.:+-]+)\"\\s*");
    private static final Pattern UUID_D = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern UTC = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\\.[0-9]{1,9})?(?:Z|\\+00:00)");
    private static final Set<String> KEYS = new HashSet<>(Arrays.asList("Product", "Device", "ExpiresUtc", "LicenseId", "IssuedUtc", "Version", "Nonce"));
    private static final UUID EMPTY = new UUID(0L, 0L);
    private static final PSSParameterSpec PSS = new PSSParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, 32, 1);

    public static String deviceId(String product, UUID installId) {
        if (product == null || product.isEmpty() || installId == null || EMPTY.equals(installId)) throw new IllegalArgumentException();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest((product + ":" + installId).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest) hex.append(String.format(Locale.ROOT, "%02X", b & 0xff));
            return hex.toString();
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
    public static RSAPublicKey readPublicKey(String pem) throws GeneralSecurityException {
        String prefix = "-----BEGIN PUBLIC KEY-----", suffix = "-----END PUBLIC KEY-----";
        if (pem == null || pem.length() > 8192) throw new InvalidKeyException();
        String trimmed = pem.trim();
        if (!trimmed.startsWith(prefix) || !trimmed.endsWith(suffix)) throw new InvalidKeyException();
        byte[] der;
        try { der = Base64.getDecoder().decode(trimmed.substring(prefix.length(), trimmed.length()-suffix.length()).replaceAll("\\s", "")); }
        catch (IllegalArgumentException e) { throw new InvalidKeyException(); }
        PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
        if (!(key instanceof RSAPublicKey) || ((RSAPublicKey) key).getModulus().bitLength() < 3072) throw new InvalidKeyException();
        return (RSAPublicKey) key;
    }
    public static Status verify(String token, RSAPublicKey key, String product, String expectedDevice, String nonce, long elapsed) {
        if (token == null || token.trim().isEmpty()) return Status.NOT_ACTIVATED;
        if (token.length() > 8192 || key == null || key.getModulus().bitLength() < 3072 || product == null ||
            expectedDevice == null || !expectedDevice.matches("[0-9A-F]{64}") || nonce == null) return Status.INVALID;
        try {
            String[] parts = token.trim().split("\\.", -1);
            if (parts.length != 2) return Status.INVALID;
            byte[] payload = strictBase64(parts[0]), signature = strictBase64(parts[1]);
            if (payload.length == 0 || payload.length > 4096 || signature.length != (key.getModulus().bitLength() + 7) / 8) return Status.INVALID;
            Signature verifier;
            try { verifier = Signature.getInstance("SHA256withRSA/PSS"); }
            catch (NoSuchAlgorithmException e) { verifier = Signature.getInstance("RSASSA-PSS"); }
            verifier.initVerify(key);
            verifier.setParameter(PSS);
            verifier.update(payload);
            if (!verifier.verify(signature)) return Status.INVALID;
            // Signature authenticates exact bytes. Reject ambiguous/non-ASCII encodings.
            for (byte b : payload) if (b < 0 || (b < 32 && b != 9 && b != 10 && b != 13)) return Status.INVALID;
            Map<String, String> claims = parse(new String(payload, StandardCharsets.UTF_8));
            if (claims == null || !claims.get("Device").matches("[0-9A-F]{64}") ||
                !UUID_D.matcher(claims.get("LicenseId")).matches() || EMPTY.equals(UUID.fromString(claims.get("LicenseId"))) ||
                !UTC.matcher(claims.get("ExpiresUtc")).matches()) return Status.INVALID;
            Instant expiry = OffsetDateTime.parse(claims.get("ExpiresUtc")).toInstant();
            if (!product.equals(claims.get("Product"))) return Status.WRONG_APP;
            if (!MessageDigest.isEqual(expectedDevice.getBytes(StandardCharsets.US_ASCII), claims.get("Device").getBytes(StandardCharsets.US_ASCII))) return Status.WRONG_INSTALL;
            if (!"2".equals(claims.get("Version")) || !nonce.equals(claims.get("Nonce")) ||
                !UTC.matcher(claims.get("IssuedUtc")).matches() || elapsed < 0) return Status.INVALID;
            Instant issued=Instant.parse(claims.get("IssuedUtc"));
            if (!expiry.isAfter(issued) || expiry.isAfter(issued.plusSeconds(8760L*3600))) return Status.INVALID;
            return issued.plusMillis(elapsed).isBefore(expiry) ? Status.VALID : Status.EXPIRED;
        } catch (GeneralSecurityException | RuntimeException e) { return Status.INVALID; }
    }
    private static byte[] strictBase64(String value) {
        byte[] decoded = Base64.getDecoder().decode(value);
        if (!Base64.getEncoder().encodeToString(decoded).equals(value)) throw new IllegalArgumentException();
        return decoded;
    }
    private static Map<String,String> parse(String json) {
        String s = json.trim();
        if (s.length()<2 || s.charAt(0)!='{' || s.charAt(s.length()-1)!='}') return null;
        String[] fields = s.substring(1,s.length()-1).split(",", -1);
        if (fields.length != KEYS.size()) return null;
        Map<String,String> result = new HashMap<>();
        for (String field : fields) {
            Matcher m = FIELD.matcher(field);
            if (!m.matches() || !KEYS.contains(m.group(1)) || result.put(m.group(1),m.group(2)) != null) return null;
        }
        return result.keySet().equals(KEYS) ? result : null;
    }
}
