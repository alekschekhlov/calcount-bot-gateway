package org.calcount.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * The webhook is registered at start (setWebhook is idempotent). Nothing is stubbed here on purpose:
 * Telegram "answers" 404 during start-up, and the application must still come up.
 */
@IntegrationTest
@TestPropertySource(properties = "gateway.telegram.webhook-url=https://bot.example.com/telegram/webhook")
class WebhookRegistrationTest {

    @Autowired
    WireMockServer wiremock;

    @Test
    void theWebhookIsRegisteredWithTheSecretAndOnlyTheUpdatesTheBotUses() {
        var calls = wiremock.findAll(postRequestedFor(urlPathEqualTo("/bot" + Stubs.TOKEN + "/setWebhook")));

        assertThat(calls).hasSize(1);
        var body = GatewayTestBase.JSON.readTree(calls.get(0).getBodyAsString());
        assertThat(body.get("url").asString()).isEqualTo("https://bot.example.com/telegram/webhook");
        assertThat(body.get("secret_token").asString()).isEqualTo("test-secret");
        assertThat(body.get("allowed_updates")).extracting(n -> n.asString()).containsExactly("message", "callback_query");
    }
}
