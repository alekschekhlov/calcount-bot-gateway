package org.calcount.gateway;

/** Telegram Update bodies, as the Bot API sends them. */
public final class Updates {

    public static final long USER = 777;
    public static final long CHAT = 777;
    /** A GS1-valid EAN-13. */
    public static final String BARCODE = "8410000000009";

    private Updates() {}

    private static String quote(String value) {
        return value == null ? "null" : "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    public static String text(long messageId, String text) {
        return text(messageId, text, "es");
    }

    public static String text(long messageId, String text, String languageCode) {
        return """
                {"update_id":%d,"message":{"message_id":%d,"from":{"id":%d,"is_bot":false,"language_code":%s},
                 "chat":{"id":%d,"type":"private"},"date":1760000000,"text":%s}}"""
                .formatted(messageId + 1000, messageId, USER, quote(languageCode), CHAT, quote(text));
    }

    /** A photo with three sizes, smallest first; caption may be null. */
    public static String photo(long messageId, String caption) {
        return """
                {"update_id":%d,"message":{"message_id":%d,"from":{"id":%d,"is_bot":false,"language_code":"es"},
                 "chat":{"id":%d,"type":"private"},"date":1760000000,"caption":%s,
                 "photo":[{"file_id":"small","file_size":100},{"file_id":"medium","file_size":1000},
                          {"file_id":"large","file_size":5000}]}}"""
                .formatted(messageId + 1000, messageId, USER, CHAT, quote(caption));
    }

    /** A message that answers one of the bot's messages. */
    public static String reply(long messageId, String text, String botMessageText) {
        return """
                {"update_id":%d,"message":{"message_id":%d,"from":{"id":%d,"is_bot":false,"language_code":"es"},
                 "chat":{"id":%d,"type":"private"},"date":1760000000,"text":%s,
                 "reply_to_message":{"message_id":900,"from":{"id":1,"is_bot":true},"chat":{"id":%d,"type":"private"},
                                     "text":%s}}}"""
                .formatted(messageId + 1000, messageId, USER, CHAT, quote(text), CHAT, quote(botMessageText));
    }

    public static String callback(long messageId, String data) {
        return """
                {"update_id":%d,"callback_query":{"id":"cb-%d","from":{"id":%d,"is_bot":false,"language_code":"es"},
                 "message":{"message_id":%d,"from":{"id":1,"is_bot":true},"chat":{"id":%d,"type":"private"},
                            "date":1760000000,"text":"Found for ..."},"chat_instance":"x","data":%s}}"""
                .formatted(messageId + 1000, messageId, USER, messageId, CHAT, quote(data));
    }

    public static String inGroup(long messageId, String text) {
        return """
                {"update_id":%d,"message":{"message_id":%d,"from":{"id":%d,"is_bot":false},
                 "chat":{"id":-100123,"type":"supergroup"},"date":1760000000,"text":%s}}"""
                .formatted(messageId + 1000, messageId, USER, quote(text));
    }

    public static String edited(long messageId, String text) {
        return """
                {"update_id":%d,"edited_message":{"message_id":%d,"from":{"id":%d,"is_bot":false},
                 "chat":{"id":%d,"type":"private"},"date":1760000000,"text":%s}}"""
                .formatted(messageId + 1000, messageId, USER, CHAT, quote(text));
    }
}
