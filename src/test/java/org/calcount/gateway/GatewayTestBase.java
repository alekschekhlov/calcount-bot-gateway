package org.calcount.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.calcount.messages.Topics;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Shared plumbing: post an update to the webhook, read what was published, look at the outgoing calls. */
@IntegrationTest
abstract class GatewayTestBase {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Duration WAIT = Duration.ofSeconds(30);

    @Value("${local.server.port}")
    int port;

    @Autowired
    KafkaContainer kafka;

    @Autowired
    WireMockServer wiremock;

    KafkaProbe probe;

    @BeforeEach
    void resetStubs() {
        wiremock.resetAll();
        probe = new KafkaProbe(kafka.getBootstrapServers());
        Stubs.telegramOk(wiremock);
        Stubs.identity(wiremock, Stubs.USER_JSON);
        Stubs.repliesNotSent(wiremock);
    }

    int webhook(String update) {
        return webhook(update, "test-secret");
    }

    int webhook(String update, String secret) {
        try {
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/telegram/webhook"))
                    .header("Content-Type", "application/json");
            if (secret != null) {
                request.header("X-Telegram-Bot-Api-Secret-Token", secret);
            }
            return HttpClient.newHttpClient().send(request.POST(HttpRequest.BodyPublishers.ofString(update)).build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** The request the gateway published for a given Telegram message. */
    JsonNode published(long messageId) {
        UUID id = org.calcount.messages.RequestIds.forMessage("telegram", String.valueOf(Updates.CHAT),
                String.valueOf(messageId));
        return probe.await(Topics.MEALS_REQUESTS, id, WAIT).json();
    }

    List<LoggedRequest> sentMessages() {
        return wiremock.findAll(postRequestedFor(urlPathEqualTo("/bot" + Stubs.TOKEN + "/sendMessage")));
    }

    List<LoggedRequest> edits() {
        return wiremock.findAll(postRequestedFor(urlPathEqualTo("/bot" + Stubs.TOKEN + "/editMessageText")));
    }

    List<LoggedRequest> callbackAnswers() {
        return wiremock.findAll(postRequestedFor(urlPathEqualTo("/bot" + Stubs.TOKEN + "/answerCallbackQuery")));
    }

    List<LoggedRequest> identityCalls() {
        return wiremock.findAll(com.github.tomakehurst.wiremock.client.WireMock
                .putRequestedFor(urlPathMatching("/identities/telegram/\\d+")));
    }

    List<LoggedRequest> replyMarks() {
        return wiremock.findAll(putRequestedFor(urlPathMatching("/replies/.*")));
    }

    static JsonNode body(LoggedRequest request) {
        return JSON.readTree(request.getBodyAsString());
    }

    /** The text of the last message the bot sent. */
    String lastReply() {
        List<LoggedRequest> sent = sentMessages();
        return body(sent.get(sent.size() - 1)).get("text").asString();
    }
}
