package org.calcount.gateway.barcode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads a weight in grams that a user typed ("150", "150 g", "87,5 г"); anything else is not a weight. */
public final class WeightText {

    private static final Pattern GRAMS = Pattern.compile(
            "^(\\d{1,4}(?:[.,]\\d{1,2})?)\\s*(?:g|gr|gram|grams|gramo|gramos|г|гр|грамм\\p{L}*)?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final BigDecimal MAX_GRAMS = new BigDecimal("5000");

    private WeightText() {}

    /**
     * Accepts a number of up to 4 digits and 2 decimals (dot or comma), optionally followed by a unit
     * (g, gr, gram(s), gramo(s), г, гр, грамм...). Surrounding punctuation is ignored.
     *
     * @param text the typed text, may be null
     * @return the grams rounded to one decimal (more than 0, at most 5000), or null if it is not a weight
     */
    public static BigDecimal parse(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim().replaceAll("^[\\s,;:.–—-]+|[\\s,;:.–—-]+$", "");
        Matcher matcher = GRAMS.matcher(trimmed);
        if (!matcher.matches()) {
            return null;
        }
        BigDecimal grams = new BigDecimal(matcher.group(1).replace(',', '.')).setScale(1, RoundingMode.HALF_UP);
        return grams.signum() > 0 && grams.compareTo(MAX_GRAMS) <= 0 ? grams : null;
    }
}
