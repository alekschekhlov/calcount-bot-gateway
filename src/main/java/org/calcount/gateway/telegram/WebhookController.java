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
 * The only public endpoint. Telegram sends the secret_token given to setWebhook in a header: a mismatch is
 * 403. 200 means handled (or deliberately ignored); 500 means Kafka did not acknowledge, so Telegram
 * delivers the update again and the deterministic request_id prevents duplicates.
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

    @ExceptionHandler(PublishFailedException.class)
    ResponseEntity<Void> kafkaDown(PublishFailedException e) {
        log.error("Answering 500 so Telegram retries: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
    }
}
