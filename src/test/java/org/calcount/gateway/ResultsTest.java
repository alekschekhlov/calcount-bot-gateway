package org.calcount.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.github.tomakehurst.wiremock.stubbing.Scenario;
import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import org.calcount.messages.Topics;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** A result on meals.results.v1 reaches Telegram exactly once. */
class ResultsTest extends GatewayTestBase {

    private static ObjectNode example(String name) throws IOException {
        try (var in = ResultsTest.class.getResourceAsStream("/contract-examples/results/" + name + ".json")) {
            return (ObjectNode) JSON.readTree(in);
        }
    }

    /** The shipped example, with its own request id and the chat of these tests. */
    private ObjectNode result(String example, UUID requestId) throws IOException {
        ObjectNode json = example(example);
        json.put("request_id", requestId.toString());
        json.put("language", "en");
        ((ObjectNode) json.get("client")).put("chat_id", String.valueOf(Updates.CHAT));
        return json;
    }

    private void publish(JsonNode result) {
        probe.send(Topics.MEALS_RESULTS, "42", result.toString());
    }

    @Test
    void aSavedResultIsSentAsAReplyToTheOriginalMessage() throws IOException {
        UUID id = UUID.randomUUID();

        publish(result("saved", id));

        await().atMost(WAIT).until(() -> sentMessages().size() == 1);
        var sent = body(sentMessages().get(0));
        assertThat(sent.get("chat_id").asLong()).isEqualTo(Updates.CHAT);
        assertThat(sent.get("text").asString()).startsWith("Saved:").contains("#9812 Plátano, 150 g");
        assertThat(sent.get("reply_parameters").get("message_id").asLong()).isEqualTo(4567);
        assertThat(sent.has("reply_markup")).isFalse();
    }

    @Test
    void theReplyIsMarkedAsSentSoARedeliveryDoesNotSendItAgain() throws IOException {
        UUID id = UUID.randomUUID();

        publish(result("saved", id));

        await().atMost(WAIT).until(() -> replyMarks().size() == 1);
        assertThat(replyMarks().get(0).getUrl()).isEqualTo("/replies/" + id);
        wiremock.verify(1, com.github.tomakehurst.wiremock.client.WireMock
                .getRequestedFor(urlPathEqualTo("/replies/" + id)));
    }

    @Test
    void aReplyThatWasAlreadySentIsNotSentAgain() throws IOException {
        UUID done = UUID.randomUUID();
        UUID fresh = UUID.randomUUID();
        wiremock.stubFor(get(urlPathEqualTo("/replies/" + done))
                .willReturn(okJson("{\"requestId\":\"" + done + "\",\"sent\":true,\"sentAt\":\"2026-10-24T10:00:00Z\"}")));

        publish(result("saved", done));
        publish(result("saved", fresh));    // processed after the first: when it is out, the first was skipped

        await().atMost(WAIT).until(() -> sentMessages().size() == 1);
        assertThat(replyMarks()).extracting(r -> r.getUrl()).containsExactly("/replies/" + fresh);
    }

    @Test
    void aProductChoiceCarriesItsButtons() throws IOException {
        publish(result("choose_product", UUID.randomUUID()));

        await().atMost(WAIT).until(() -> sentMessages().size() == 1);
        var sent = body(sentMessages().get(0));
        assertThat(sent.get("text").asString()).contains("Found for 8410000000000").contains("Yogur natural");
        var keyboard = sent.get("reply_markup").get("inline_keyboard");
        assertThat(keyboard.get(0).get(0).get("callback_data").asString()).isEqualTo("bp:77");
        assertThat(keyboard.get(keyboard.size() - 1).get(0).get("callback_data").asString())
                .isEqualTo("ba:8410000000000");
    }

    @Test
    void aMissingLabelPhotoOpensAReply() throws IOException {
        publish(result("needs_label_photo", UUID.randomUUID()));

        await().atMost(WAIT).until(() -> sentMessages().size() == 1);
        assertThat(body(sentMessages().get(0)).get("reply_markup").get("force_reply").asBoolean()).isTrue();
    }

    @Test
    void aFailedResultIsExplainedInTheUsersLanguageWithoutDetail() throws IOException {
        ObjectNode json = result("failed", UUID.randomUUID());
        json.put("language", "ru");

        publish(json);

        await().atMost(WAIT).until(() -> sentMessages().size() == 1);
        assertThat(body(sentMessages().get(0)).get("text").asString()).contains("Попробуйте позже")
                .doesNotContain("anthropic");
    }

    @Test
    void ifTheUserBlockedTheBotTheReplyIsDroppedNotRetriedForEver() throws IOException {
        UUID id = UUID.randomUUID();
        wiremock.stubFor(post(urlPathEqualTo("/bot" + Stubs.TOKEN + "/sendMessage")).willReturn(aResponse().withStatus(403)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"ok\":false,\"error_code\":403,\"description\":\"Forbidden: bot was blocked by the user\"}")));

        publish(result("saved", id));

        await().atMost(WAIT).until(() -> replyMarks().size() == 1);
        assertThat(sentMessages()).as("one attempt, no retries").hasSize(1);
    }

    @Test
    void aTelegramOutageIsRetriedAndTheReplyIsSentOnce() throws IOException {
        UUID id = UUID.randomUUID();
        wiremock.stubFor(post(urlPathEqualTo("/bot" + Stubs.TOKEN + "/sendMessage")).inScenario("flaky")
                .whenScenarioStateIs(Scenario.STARTED).willReturn(aResponse().withStatus(502)).willSetStateTo("up"));
        wiremock.stubFor(post(urlPathEqualTo("/bot" + Stubs.TOKEN + "/sendMessage")).inScenario("flaky")
                .whenScenarioStateIs("up").willReturn(okJson("{\"ok\":true,\"result\":{\"message_id\":902}}")));

        publish(result("saved", id));

        await().atMost(WAIT).until(() -> replyMarks().size() == 1);
        assertThat(sentMessages()).as("the failed attempt and the successful one").hasSize(2);
    }

    @Test
    void aResultThatCannotBeReadDoesNotBlockTheOnesBehindIt() throws IOException {
        UUID id = UUID.randomUUID();

        probe.send(Topics.MEALS_RESULTS, "42", "this is not a result");
        publish(result("saved", id));

        await().atMost(WAIT).until(() -> sentMessages().size() == 1);
        assertThat(replyMarks().get(0).getUrl()).isEqualTo("/replies/" + id);
    }
}
