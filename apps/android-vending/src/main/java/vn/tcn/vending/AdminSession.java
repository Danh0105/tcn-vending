package vn.tcn.vending;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.UnsupportedEncodingException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

/**
 * In-process admin authentication for the unified kiosk app: PIN storage (salted SHA-256, never
 * plaintext), wrong-attempt lockout, and an idle timeout that re-locks the whole admin area.
 * Authenticated state lives only in static memory — a process restart always requires PIN entry
 * again, never "stays logged in" across app restarts. Public so vn.tcn.admin.* screens (compiled
 * into this same APK, but still their own Java package) can call it.
 */
public final class AdminSession {
    private static final String PREFS = "admin-auth";
    private static final long IDLE_TIMEOUT_MS = 3 * 60 * 1000L;
    private static final int MAX_ATTEMPTS = 5;
    private static final long LOCKOUT_MS = 60 * 1000L;

    private static boolean authenticated;
    private static long lastActivityAt;
    private static int wrongAttempts;
    private static long lockedUntil;

    private AdminSession() {}

    public static boolean hasPin(Context context) {
        return prefs(context).contains("pin_hash");
    }

    public static void setPin(Context context, String pin) {
        byte[] salt = randomSalt();
        prefs(context).edit()
                .putString("pin_salt", toHex(salt))
                .putString("pin_hash", hash(pin, salt))
                .apply();
        wrongAttempts = 0;
        lockedUntil = 0;
    }

    public static boolean isLockedOut() {
        return System.currentTimeMillis() < lockedUntil;
    }

    public static long lockoutRemainingMs() {
        return Math.max(0, lockedUntil - System.currentTimeMillis());
    }

    public static boolean verifyPin(Context context, String pin) {
        if (isLockedOut()) return false;
        SharedPreferences prefs = prefs(context);
        String saltHex = prefs.getString("pin_salt", null);
        String expected = prefs.getString("pin_hash", null);
        if (saltHex == null || expected == null) return false;
        boolean ok = expected.equals(hash(pin, fromHex(saltHex)));
        if (ok) {
            wrongAttempts = 0;
            lockedUntil = 0;
            markAuthenticated();
        } else {
            wrongAttempts++;
            if (wrongAttempts >= MAX_ATTEMPTS) {
                lockedUntil = System.currentTimeMillis() + LOCKOUT_MS;
                wrongAttempts = 0;
            }
        }
        return ok;
    }

    public static int remainingAttempts() {
        return Math.max(0, MAX_ATTEMPTS - wrongAttempts);
    }

    public static void markAuthenticated() {
        authenticated = true;
        lastActivityAt = System.currentTimeMillis();
    }

    public static void touch() {
        lastActivityAt = System.currentTimeMillis();
    }

    public static void lock() {
        authenticated = false;
    }

    /** True once authenticated and not yet idle-timed-out; checked on every admin screen's onResume(). */
    public static boolean isUnlocked() {
        if (!authenticated) return false;
        if (System.currentTimeMillis() - lastActivityAt > IDLE_TIMEOUT_MS) {
            authenticated = false;
            return false;
        }
        return true;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static byte[] randomSalt() {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return salt;
    }

    private static String hash(String pin, byte[] salt) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt);
            digest.update(pin.getBytes("UTF-8"));
            return toHex(digest.digest());
        } catch (NoSuchAlgorithmException | UnsupportedEncodingException impossible) {
            throw new RuntimeException(impossible);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static byte[] fromHex(String hex) {
        byte[] bytes = new byte[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return bytes;
    }
}
