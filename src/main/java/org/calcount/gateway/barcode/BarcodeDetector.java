package org.calcount.gateway.barcode;

import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds a product barcode in a message. A number counts only if its length is a GS1 length and its
 * check digit is right, so a phone number or a date in a food message is not mistaken for a barcode.
 */
public final class BarcodeDetector {

    /**
     * What was found.
     *
     * @param barcode the digits
     * @param rest    the rest of the message (a quantity, other words, or empty), never null
     */
    public record Found(String barcode, String rest) {}

    private static final Pattern NUMBER = Pattern.compile("(?<!\\d)\\d{8,14}(?!\\d)");
    private static final Set<Integer> LENGTHS = Set.of(8, 12, 13, 14);

    private BarcodeDetector() {}

    /**
     * The first valid barcode in the text, with everything else as the rest. Only a standalone run of 8 to
     * 14 digits is a candidate (a longer number is not cut up); candidates that fail {@link #isValid} are
     * skipped.
     *
     * @param text the message or caption, may be null
     * @return the barcode and the rest of the text (whitespace collapsed, edge punctuation trimmed, maybe
     *         empty), or empty if there is none
     */
    public static Optional<Found> find(String text) {
        if (text == null) {
            return Optional.empty();
        }
        Matcher matcher = NUMBER.matcher(text);
        while (matcher.find()) {
            if (isValid(matcher.group())) {
                String rest = text.substring(0, matcher.start()) + " " + text.substring(matcher.end());
                return Optional.of(new Found(matcher.group(), tidy(rest)));
            }
        }
        return Optional.empty();
    }

    /**
     * Whether the string is an EAN-8, UPC-A (12), EAN-13 or GTIN-14: digits only, one of those lengths and a
     * correct GS1 mod-10 check digit.
     *
     * @param digits the candidate, may be null
     * @return true if valid; false otherwise (never throws)
     */
    public static boolean isValid(String digits) {
        if (digits == null || !LENGTHS.contains(digits.length()) || !digits.chars().allMatch(Character::isDigit)) {
            return false;
        }
        int sum = 0;
        // From the digit next to the check digit, weights alternate 3, 1, 3, 1...
        for (int i = digits.length() - 2, weight = 3; i >= 0; i--, weight = 4 - weight) {
            sum += (digits.charAt(i) - '0') * weight;
        }
        return (10 - sum % 10) % 10 == digits.charAt(digits.length() - 1) - '0';
    }

    private static String tidy(String rest) {
        return rest.replaceAll("\\s+", " ").replaceAll("^[\\s,;:-]+|[\\s,;:-]+$", "");
    }
}
