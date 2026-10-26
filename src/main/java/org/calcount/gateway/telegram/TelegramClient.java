package org.calcount.gateway.telegram;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.calcount.gateway.GatewayProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/**
 * The Telegram Bot API over RestClient: the few methods the bot needs, no library. Telegram has no
 * idempotency key, so duplicates are contained in the callers (see ResultSender).
 *
 * <p>Errors: no answer, a 5xx or a 429 throw {@link TelegramUnavailableException} (worth retrying); any
 * other 4xx throws {@link TelegramRejectedException}. Calls time out after 10 seconds (connect 3 s);
 * {@code getUpdates} after 40.
 */
@Component
public class TelegramClient {

    private static final int POLL_SLACK_SECONDS = 10;
    private static final tools.jackson.databind.json.JsonMapper MAPPER = tools.jackson.databind.json.JsonMapper.builder().build();

    private final RestClient client;
    private final String token;
    private final RestClient longPollClient;

    TelegramClient(GatewayProperties properties) {
        var telegram = properties.telegram();
        this.token = telegram.botToken();
        this.client = build(telegram.baseUrl(), Duration.ofSeconds(10));
        this.longPollClient = build(telegram.baseUrl(), Duration.ofSeconds(30 + POLL_SLACK_SECONDS));
    }

    private static RestClient build(String baseUrl, Duration readTimeout) {
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    /** Shows a status such as {@code typing} in the chat for a few seconds. */
    public void sendChatAction(long chatId, String action) {
        call("sendChatAction", Map.of("chat_id", chatId, "action", action));
    }

    /**
     * Sends a text message, as a reply when {@code replyToMessageId} is set (it is sent even if the original is
     * gone), with the keyboard or the ForceReply markup if any.
     *
     * @return the id of the sent message
     */
    public long sendMessage(OutgoingMessage message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("chat_id", message.chatId());
        body.put("text", message.text());
        if (message.replyToMessageId() != null) {
            body.put("reply_parameters", Map.of("message_id", message.replyToMessageId(),
                    "allow_sending_without_reply", true));
        }
        markup(body, message.keyboard(), message.forceReply());
        JsonNode response = call("sendMessage", body);
        return response.path("result").path("message_id").asLong();
    }

    /** Replaces the text of a bot message; a null keyboard removes its buttons. */
    public void editMessageText(long chatId, long messageId, String text, Keyboard keyboard) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("chat_id", chatId);
        body.put("message_id", messageId);
        body.put("text", text);
        markup(body, keyboard, false);
        call("editMessageText", body);
    }

    /** Acknowledges a button tap; {@code text} (nullable) is shown to the user as a short notice. */
    public void answerCallbackQuery(String callbackQueryId, String text) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("callback_query_id", callbackQueryId);
        if (text != null) {
            body.put("text", text);
        }
        call("answerCallbackQuery", body);
    }

    /**
     * Downloads a file the user sent: {@code getFile}, then the file from the Bot API file endpoint.
     *
     * @return the bytes, or empty when Telegram does not have the file
     * @throws TelegramUnavailableException on timeout, 5xx or 429
     */
    public Optional<byte[]> downloadFile(String fileId) {
        JsonNode file = call("getFile", Map.of("file_id", fileId));
        String path = file.path("result").path("file_path").asString("");
        if (path.isBlank()) {
            return Optional.empty();
        }
        try {
            // file_path is "photos/file_1.jpg": build it from segments so the slash is kept, not encoded.
            byte[] bytes = client.get().uri(uri -> {
                uri.pathSegment("file", "bot" + token);
                for (String segment : path.split("/")) {
                    uri.pathSegment(segment);
                }
                return uri.build();
            }).retrieve().body(byte[].class);
            return Optional.ofNullable(bytes);
        } catch (ResourceAccessException | HttpServerErrorException e) {
            throw new TelegramUnavailableException("Could not download the file: " + why(e), e);
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() == 429) {
                throw new TelegramUnavailableException("Telegram asked to slow down", e);
            }
            return Optional.empty();
        }
    }

    /** Registers {@code url} with {@code secret} as the secret token; only message and callback_query updates are sent. */
    public void setWebhook(String url, String secret) {
        call("setWebhook", Map.of("url", url, "secret_token", secret,
                "allowed_updates", List.of("message", "callback_query")));
    }

    /** Removes the webhook, keeping pending updates; needed before {@code getUpdates} works. */
    public void deleteWebhook() {
        call("deleteWebhook", Map.of("drop_pending_updates", false));
    }

    /**
     * Long polling, for the local profile: waits up to {@code timeoutSeconds} for new updates.
     *
     * @param offset id of the first update wanted (last handled update_id + 1); confirms the earlier ones
     * @return the raw Updates, empty after a quiet poll
     */
    public List<JsonNode> getUpdates(long offset, int timeoutSeconds) {
        JsonNode response = post(longPollClient, "getUpdates", Map.of("offset", offset, "timeout", timeoutSeconds,
                "allowed_updates", List.of("message", "callback_query")));
        List<JsonNode> updates = new ArrayList<>();
        response.path("result").forEach(updates::add);
        return updates;
    }

    /** Adds {@code reply_markup}: inline buttons, else force_reply, else none. */
    private static void markup(Map<String, Object> body, Keyboard keyboard, boolean forceReply) {
        if (keyboard != null) {
            List<List<Map<String, String>>> rows = new ArrayList<>();
            for (List<Keyboard.Button> row : keyboard.rows()) {
                rows.add(row.stream().map(b -> Map.of("text", b.text(), "callback_data", b.callbackData())).toList());
            }
            body.put("reply_markup", Map.of("inline_keyboard", rows));
        } else if (forceReply) {
            body.put("reply_markup", Map.of("force_reply", true));
        }
    }

    /** What went wrong, for logs: the status or the root cause, with the bot token (part of every URL) hidden. */
    private String why(Exception e) {
        if (e instanceof HttpServerErrorException server) {
            return server.getStatusCode().toString();
        }
        Throwable root = e;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        String text = root.getClass().getSimpleName() + ": " + root.getMessage();
        return token == null || token.isBlank() ? text : text.replace(token, "***");
    }

    private JsonNode call(String method, Map<String, Object> body) {
        return post(client, method, body);
    }

    private JsonNode post(RestClient http, String method, Map<String, Object> body) {
        try {
            // Serialized here so the request has a Content-Length instead of being sent chunked.
            JsonNode response = http.post().uri(uri -> uri.pathSegment("bot" + token, method).build())
                    .contentType(MediaType.APPLICATION_JSON).body(MAPPER.writeValueAsBytes(body))
                    .retrieve().body(JsonNode.class);
            return response == null ? MAPPER.createObjectNode() : response;
        } catch (ResourceAccessException | HttpServerErrorException e) {
            throw new TelegramUnavailableException("Telegram " + method + " did not answer: " + why(e), e);
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() == 429) {
                throw new TelegramUnavailableException("Telegram asked to slow down on " + method, e);
            }
            throw new TelegramRejectedException("Telegram refused " + method + ": " + e.getStatusCode(), e);
        }
    }
}
