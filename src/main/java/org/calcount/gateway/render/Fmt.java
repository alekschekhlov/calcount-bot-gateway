package org.calcount.gateway.render;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Number formatting for replies: calories are whole numbers, macros of one entry keep one decimal. */
public final class Fmt {

    private Fmt() {}

    /** 133.5 -> 134 */
    public static String whole(BigDecimal value) {
        return value == null ? "0" : value.setScale(0, RoundingMode.HALF_UP).toPlainString();
    }

    /** 1.66 -> 1.7, 34.0 -> 34 */
    public static String one(BigDecimal value) {
        return value == null ? "0" : value.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    /** Grams: 150.0 -> 150, 87.5 -> 87.5 */
    public static String grams(BigDecimal value) {
        return one(value);
    }
}
