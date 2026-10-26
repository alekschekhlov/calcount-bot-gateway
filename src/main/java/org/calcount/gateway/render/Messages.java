package org.calcount.gateway.render;

import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

/** All user-facing text, in the user's language (ru, es, en). Messages between services carry codes only. */
@Component
public class Messages {

    private final MessageSource source;

    Messages(MessageSource source) {
        this.source = source;
    }

    /**
     * Looks up a message and formats it. Numbers are turned into plain text before formatting: MessageFormat would otherwise group them by
     * locale ("#9,812"), and an entry id the user copies into /edit must be exactly what is stored.
     *
     * @param language ru, es or en; null or an unknown language gives English (messages.properties)
     * @param key      the message key
     * @param args     {@link java.text.MessageFormat} arguments
     * @return the formatted text
     * @throws org.springframework.context.NoSuchMessageException if the key is missing
     */
    public String get(String language, String key, Object... args) {
        Object[] plain = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            plain[i] = args[i] instanceof java.math.BigDecimal decimal ? decimal.toPlainString()
                    : args[i] instanceof Number number ? String.valueOf(number) : args[i];
        }
        return source.getMessage(key, plain, Locale.forLanguageTag(language == null ? "en" : language));
    }
}
