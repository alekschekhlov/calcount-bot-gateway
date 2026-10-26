package org.calcount.gateway.telegram;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.calcount.gateway.GatewayProperties;
import org.calcount.gateway.flow.UpdateHandler;
import org.calcount.gateway.kafka.PublishFailedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * The only public endpoint: {@code POST /telegram/webhook}, called by Telegram with an Update as the JSON
 * body. Active in every profile, but Telegram only calls it after {@code WebhookRegistrar} (profile
 * {@code !local}) has registered it with {@code setWebhook}.
 *
 * <p>Authentication: Telegram echoes the {@code secret_token} given to {@code setWebhook} in the
 * {@code X-Telegram-Bot-Api-Secret-Token} header. It is compared in constant time.
 *
 * <p>Responses (no body):
 * <ul>
 *   <li>{@code 200}: handled, or deliberately ignored (a group chat, a bot, an update type the bot does
 *       not use). Also when food-service or Telegram failed and the user was sent an apology: retrying
 *       would not help.</li>
 *   <li>{@code 403}: the header is missing or differs from the configured secret, or no secret is
 *       configured (empty secret refuses everything).</li>
 *   <li>{@code 500}: Kafka did not acknowledge the request ({@link PublishFailedException}). Telegram
 *       treats a non-2xx answer as a failed delivery and sends the update again; the deterministic
 *       {@code request_id} makes the redelivery produce no duplicate. Answering 200 here would lose the
 *       message.</li>
 * </ul>
 */
@RestController
class WebhookController {

    private static final Logger log = LoggerFactory.getLogger(WebhookController.class);
    static final String SECRET_HEADER = "X-Telegram-Bot-Api-Secret-Token";

    private final UpdateHandler handler;
    private final byte[] secret;

    WebhookController(UpdateHandler handler, GatewayProperties properties) {
        this.handler = handler;
        this.secret = properties.telegram().webhookSecret().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Receives one Update.
     *
     * @param token  value of the secret header, may be absent
     * @param update the Telegram Update JSON
     * @return 200 when handled or ignored; 403 on a missing, wrong or unconfigured secret
     */
    @PostMapping("/telegram/webhook")
    ResponseEntity<Void> receive(@RequestHeader(name = SECRET_HEADER, required = false) String token,
            @RequestBody JsonNode update) {
        // No configured secret means nobody can be trusted: refuse everything.
        if (secret.length == 0 || token == null
                || !MessageDigest.isEqual(secret, token.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        handler.handle(update);
        return ResponseEntity.ok().build();
    }

    /** Maps a failed publish to 500 so that Telegram redelivers the update. */
    @ExceptionHandler(PublishFailedException.class)
    ResponseEntity<Void> kafkaDown(PublishFailedException e) {
        log.error("Answering 500 so Telegram retries: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
    }
}
