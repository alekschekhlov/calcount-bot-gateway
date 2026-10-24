package org.calcount.gateway.telegram;

import org.calcount.gateway.food.Dtos.UserInfo;

/** Who wrote, where, and which message is being answered. */
public record Ctx(UserInfo user, long chatId, long messageId) {

    public String lang() {
        return user.language();
    }
}
