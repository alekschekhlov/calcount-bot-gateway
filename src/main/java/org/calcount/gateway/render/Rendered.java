package org.calcount.gateway.render;

import org.calcount.gateway.telegram.Keyboard;

/**
 * What to send for a result: text, optionally buttons, or an open reply prompt.
 *
 * @param text       message text
 * @param keyboard   inline buttons, or null
 * @param forceReply whether the user's client opens a reply to this message (used to ask for a label photo)
 */
public record Rendered(String text, Keyboard keyboard, boolean forceReply) {

    static Rendered text(String text) {
        return new Rendered(text, null, false);
    }
}
