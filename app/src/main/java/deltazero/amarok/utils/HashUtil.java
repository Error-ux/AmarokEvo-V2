package deltazero.amarok.utils;

import android.util.Base64;
import android.util.Log;

import androidx.annotation.Nullable;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.KeySpec;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Password hashing utility using salted PBKDF2-HMAC-SHA256 for new passcodes while
 * preserving transparent backward-compatible verification for legacy MD5 hashes.
 */
public class HashUtil {
    private static final String TAG = "HashUtil";
    private static final String PBKDF2_PREFIX = "pbkdf2_sha256$";
    private static final int PBKDF2_ITERATIONS = 100_000;
    private static final int PBKDF2_KEY_BITS = 256;
    private static final int SALT_BYTES = 16;

    /**
     * Produces a salted PBKDF2-HMAC-SHA256 hash safe for arbitrary UTF-8/Unicode passcodes.
     */
    public static String calculateHash(String s) {
        if (s == null) return "";
        try {
            byte[] salt = new byte[SALT_BYTES];
            new SecureRandom().nextBytes(salt);
            byte[] derived = derivePbkdf2(s.toCharArray(), salt, PBKDF2_ITERATIONS);
            String saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP);
            String hashB64 = Base64.encodeToString(derived, Base64.NO_WRAP);
            return PBKDF2_PREFIX + PBKDF2_ITERATIONS + "$" + saltB64 + "$" + hashB64;
        } catch (Exception e) {
            Log.w(TAG, "PBKDF2 unavailable, falling back to SHA-256", e);
            return calculateSha256(s);
        }
    }

    /**
     * Verifies a plaintext passcode against either a modern PBKDF2 hash, SHA-256 fallback,
     * or a legacy MD5 hash stored by earlier Amarok versions.
     */
    public static boolean verifyHash(@Nullable String plain, @Nullable String storedHash) {
        if (plain == null || storedHash == null || storedHash.isEmpty()) return false;

        if (storedHash.startsWith(PBKDF2_PREFIX)) {
            String[] parts = storedHash.split("\\$");
            if (parts.length != 4) return false;
            try {
                int iterations = Integer.parseInt(parts[1]);
                byte[] salt = Base64.decode(parts[2], Base64.NO_WRAP);
                byte[] expected = Base64.decode(parts[3], Base64.NO_WRAP);
                byte[] actual = derivePbkdf2(plain.toCharArray(), salt, iterations);
                return MessageDigest.isEqual(expected, actual);
            } catch (Exception e) {
                Log.w(TAG, "Failed verifying PBKDF2 hash", e);
                return false;
            }
        }

        if (storedHash.startsWith("sha256$")) {
            return MessageDigest.isEqual(
                    storedHash.getBytes(StandardCharsets.UTF_8),
                    calculateSha256(plain).getBytes(StandardCharsets.UTF_8)
            );
        }

        // Legacy MD5 verification (UTF-8 safe + ASCII fallback for legacy hashes)
        String legacyUtf8 = calculateLegacyMd5(plain.getBytes(StandardCharsets.UTF_8));
        if (MessageDigest.isEqual(
                storedHash.getBytes(StandardCharsets.UTF_8),
                legacyUtf8.getBytes(StandardCharsets.UTF_8))) {
            return true;
        }
        String legacyAscii = calculateLegacyMd5(plain.getBytes(StandardCharsets.US_ASCII));
        return MessageDigest.isEqual(
                storedHash.getBytes(StandardCharsets.UTF_8),
                legacyAscii.getBytes(StandardCharsets.UTF_8));
    }

    public static boolean isLegacyHash(@Nullable String storedHash) {
        return storedHash != null && !storedHash.startsWith(PBKDF2_PREFIX);
    }

    private static byte[] derivePbkdf2(char[] password, byte[] salt, int iterations) throws Exception {
        KeySpec spec = new PBEKeySpec(password, salt, iterations, PBKDF2_KEY_BITS);
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        return factory.generateSecret(spec).getEncoded();
    }

    private static String calculateSha256(String s) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(s.getBytes(StandardCharsets.UTF_8));
            return "sha256$" + Base64.encodeToString(bytes, Base64.NO_WRAP);
        } catch (NoSuchAlgorithmException e) {
            return calculateLegacyMd5(s.getBytes(StandardCharsets.UTF_8));
        }
    }

    static String calculateLegacyMd5(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            digest.update(bytes, 0, bytes.length);
            byte[] magnitude = digest.digest();
            BigInteger bi = new BigInteger(1, magnitude);
            return String.format("%0" + (magnitude.length << 1) + "x", bi);
        } catch (NoSuchAlgorithmException e) {
            Log.w(TAG, "Failed to calculate MD5", e);
            return "";
        }
    }
}
