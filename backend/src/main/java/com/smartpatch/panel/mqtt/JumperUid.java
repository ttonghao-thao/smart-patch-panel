package com.smartpatch.panel.mqtt;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Jumper UID handling for protocol v3 1.2. A reported UID has 16 hex digits: a 4 digit DTU
 * prefix followed by the 12 digit hardware card number. The prefix depends on the reporting
 * DTU, so expected and observed UIDs are compared by card number.
 */
public final class JumperUid {

    public static final int CARD_DIGITS = 12;
    public static final int UID_DIGITS = 16;

    private static final Pattern CARD = Pattern.compile("^[0-9A-F]{12}$");
    private static final Pattern UID = Pattern.compile("^[0-9A-F]{16}$");

    private JumperUid() {
    }

    /** True for a 12 or 16 digit non-zero uppercase hexadecimal UID. */
    public static boolean isValid(String uid) {
        if (uid == null) {
            return false;
        }
        return uid.length() == UID_DIGITS
            ? UID.matcher(uid).matches() && !isZero(uid)
            : uid.length() == CARD_DIGITS && CARD.matcher(uid).matches() && !isZero(uid);
    }

    /** The 12 digit hardware card number, or null when the value is not a valid UID. */
    public static String card(String uid) {
        if (!isValid(uid)) {
            return null;
        }
        return uid.length() == UID_DIGITS ? uid.substring(UID_DIGITS - CARD_DIGITS) : uid;
    }

    /** The upper-cased 12 or 16 digit form of a UID, or null when it is not valid. */
    public static String normalize(String uid) {
        if (uid == null) {
            return null;
        }
        String value = uid.trim().toUpperCase(Locale.ROOT);
        return isValid(value) ? value : null;
    }

    /** True when both UIDs are valid and carry the same hardware card number. */
    public static boolean same(String expected, String observed) {
        String expectedCard = card(expected);
        return expectedCard != null && expectedCard.equals(card(observed));
    }

    private static boolean isZero(String value) {
        return value.chars().allMatch(character -> character == '0');
    }
}
