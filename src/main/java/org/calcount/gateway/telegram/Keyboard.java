package org.calcount.gateway.telegram;

import java.util.List;

/** An inline keyboard: rows of buttons that send callback_data (at most 64 bytes) when tapped. */
public record Keyboard(List<List<Button>> rows) {

    /**
     * One button.
     *
     * @param text         label
     * @param callbackData sent back on a tap; the constructor throws {@link IllegalArgumentException} if it
     *                     is over 64 bytes in UTF-8 (formats: {@code bp:<food_id>}, {@code bw:<food_id>:<grams>},
     *                     {@code ba:<barcode>})
     */
    public record Button(String text, String callbackData) {
        public Button {
            if (callbackData.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 64) {
                throw new IllegalArgumentException("callback_data is longer than 64 bytes: " + callbackData);
            }
        }
    }

    public static Keyboard ofRows(List<Button>... rows) {
        return new Keyboard(List.of(rows));
    }
}
