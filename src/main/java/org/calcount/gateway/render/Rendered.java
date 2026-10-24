package org.calcount.gateway.render;

import org.calcount.gateway.telegram.Keyboard;

/** What to send for a result: text, optionally buttons, or an open reply prompt. */
public record Rendered(String text, Keyboard keyboard, boolean forceReply) {

    static Rendered text(String text) {
        return new Rendered(text, null, false);
    }
}
