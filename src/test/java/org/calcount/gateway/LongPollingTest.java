package org.calcount.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import java.time.Duration;
import org.calcount.messages.RequestIds;
import org.calcount.messages.Topics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.kafka.KafkaContainer;

/** The local profile has no public HTTPS address for a webhook: long polling feeds the same handler. */
@IntegrationTest
@ActiveProfiles({"test", "local"})
class LongPollingTest {

    @Autowired
    WireMockServer wiremock;

    @Autowired
    KafkaContainer kafka;

    @Test
    void updatesFromGetUpdatesAreHandledAndAcknowledgedByOffset() {
        String path = "/bot" + Stubs.TOKEN + "/getUpdates";
        // This context has its own WireMock; no reset, the journal also holds the calls made at start-up.
        Stubs.telegramOk(wiremock);
        Stubs.identity(wiremock, Stubs.USER_JSON);
        wiremock.stubFor(post(urlPathEqualTo("/bot" + Stubs.TOKEN + "/deleteWebhook")).willReturn(okJson("{\"ok\":true,\"result\":true}")));
        wiremock.stubFor(post(urlPathEqualTo(path)).inScenario("poll").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(okJson("{\"ok\":true,\"result\":[" + Updates.text(81, "plátano 150 g") + "]}"))
                .willSetStateTo("drained"));
        wiremock.stubFor(post(urlPathEqualTo(path)).inScenario("poll").whenScenarioStateIs("drained")
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"ok\":true,\"result\":[]}").withFixedDelay(300)));

        var probe = new KafkaProbe(kafka.getBootstrapServers());
        var seen = probe.await(Topics.MEALS_REQUESTS, RequestIds.forMessage("telegram", "777", "81"), Duration.ofSeconds(30));

        assertThat(seen.json().get("kind").asString()).isEqualTo("text");
        // The next poll asks only for what is newer than the update just handled (update_id 1081 -> offset 1082).
        await().atMost(Duration.ofSeconds(15)).until(() -> wiremock.findAll(postRequestedFor(urlPathEqualTo(path))).stream()
                .anyMatch(r -> r.getBodyAsString().contains("\"offset\":1082")));
        // A webhook and getUpdates exclude each other, so the webhook is removed before the first poll.
        var urls = wiremock.getAllServeEvents().reversed().stream().map(e -> e.getRequest().getUrl()).toList();
        assertThat(urls.indexOf("/bot" + Stubs.TOKEN + "/deleteWebhook")).isGreaterThanOrEqualTo(0)
                .isLessThan(urls.indexOf("/bot" + Stubs.TOKEN + "/getUpdates"));
    }
}
