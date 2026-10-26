package org.calcount.gateway.telegram;

import org.calcount.gateway.food.Dtos.UserInfo;

/**
 * Who wrote, where, and which message is being answered. {@code messageId} is the source of the
 * {@code request_id} and the message replies are attached to.
 */
public record Ctx(UserInfo user, long chatId, long messageId) {

    /** The user's reply language. */
    public String lang() {
        return user.language();
    }
}
