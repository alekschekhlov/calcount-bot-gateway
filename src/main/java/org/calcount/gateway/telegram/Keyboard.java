package org.calcount.gateway.telegram;

import java.util.List;

/** An inline keyboard: rows of buttons that send callback_data (at most 64 bytes) when tapped. */
public record Keyboard(List<List<Button>> rows) {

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
