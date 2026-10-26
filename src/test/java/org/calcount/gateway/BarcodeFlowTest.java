package org.calcount.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import org.calcount.messages.RequestIds;
import org.calcount.messages.Topics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Pick the product, then the weight: state lives in the buttons and in the bot's own messages. */
class BarcodeFlowTest extends GatewayTestBase {

    private static final String EN_USER = Stubs.USER_JSON.replace("\"language\":\"es\"", "\"language\":\"en\"");
    private static final String YOGURT = """
            {"id":77,"name":"Yogur natural","brand":"Hacendado","per100g":{"kcal":61,"protein":3.5,"fat":3.3,"carbs":4.7},
             "servingG":125,"kind":"product","pieces":null,"verification":"verified","source":"off","matchType":"direct","score":null}""";

    @BeforeEach
    void setUp() {
        Stubs.identity(wiremock, EN_USER);
        wiremock.stubFor(get(urlPathEqualTo("/foods/77")).willReturn(okJson(YOGURT)));
    }

    @Test
    void pickingAProductAsksHowMuchWithTheServingAndOneHundredGrams() {
        assertThat(webhook(Updates.callback(500, "bp:77"))).isEqualTo(200);

        assertThat(callbackAnswers()).hasSize(1);
        assertThat(body(callbackAnswers().get(0)).get("callback_query_id").asString()).isEqualTo("cb-500");
        assertThat(edits()).hasSize(1);
        var edit = body(edits().get(0));
        assertThat(edit.get("chat_id").asLong()).isEqualTo(Updates.CHAT);
        assertThat(edit.get("message_id").asLong()).isEqualTo(500);
        // The product marker is the only state: a typed reply to this message finds it again.
        assertThat(edit.get("text").asString()).contains("Yogur natural (Hacendado)").contains("How much did you eat?")
                .contains("Product #77");
        var buttons = edit.get("reply_markup").get("inline_keyboard").get(0);
        assertThat(buttons.get(0).get("text").asString()).isEqualTo("1 serving (125 g)");
        assertThat(buttons.get(0).get("callback_data").asString()).isEqualTo("bw:77:125");
        assertThat(buttons.get(1).get("text").asString()).isEqualTo("100 g");
        assertThat(buttons.get(1).get("callback_data").asString()).isEqualTo("bw:77:100");
        var other = edit.get("reply_markup").get("inline_keyboard").get(1).get(0);
        assertThat(other.get("text").asString()).isEqualTo("Other weight");
        assertThat(other.get("callback_data").asString()).isEqualTo("bo:77");
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/foods/77")).withQueryParam("userId", equalTo("42")));
    }

    @Test
    void otherWeightOpensATypingPromptThatTheTypedReplyAnswers() {
        assertThat(webhook(Updates.callback(505, "bo:77"))).isEqualTo(200);

        assertThat(sentMessages()).hasSize(1);
        var prompt = body(sentMessages().get(0));
        assertThat(prompt.get("text").asString()).contains("Yogur natural (Hacendado)").contains("Product #77")
                .contains("Type the weight in grams");
        assertThat(prompt.get("reply_markup").get("force_reply").asBoolean()).isTrue();
        assertThat(prompt.get("reply_parameters").get("message_id").asLong()).isEqualTo(505);
        // The user types in the reply box Telegram opened: that reply is a weight for product 77.
        webhook(Updates.reply(506, "35", prompt.get("text").asString()));
        assertThat(published(506).get("food_id").asLong()).isEqualTo(77);
        assertThat(published(506).get("grams").asDouble()).isEqualTo(35.0);
    }

    @Test
    void theProductMarkerIsRecognisedInEveryLanguage() {
        webhook(Updates.reply(507, "40 g", "Yogur\nПродукт #77\nНапишите вес"));
        webhook(Updates.reply(508, "41 g", "Yogur\nProducto #77\nEscribe el peso"));

        assertThat(published(507).get("grams").asDouble()).isEqualTo(40.0);
        assertThat(published(508).get("grams").asDouble()).isEqualTo(41.0);
    }

    @Test
    void aProductWithoutAServingSizeOnlyOffersOneHundredGrams() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/77")).willReturn(okJson(
                YOGURT.replace("\"servingG\":125", "\"servingG\":null"))));

        webhook(Updates.callback(501, "bp:77"));

        var buttons = body(edits().get(0)).get("reply_markup").get("inline_keyboard").get(0);
        assertThat(buttons).hasSize(1);
        assertThat(buttons.get(0).get("callback_data").asString()).isEqualTo("bw:77:100");
    }

    @Test
    void aProductThatIsGoneIsSaidSo() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/77")).willReturn(aResponse().withStatus(404)));

        webhook(Updates.callback(502, "bp:77"));

        assertThat(body(edits().get(0)).get("text").asString()).isEqualTo("This product is no longer available.");
        assertThat(body(edits().get(0)).has("reply_markup")).isFalse();
    }

    @Test
    void pickingAWeightPublishesLogFoodAndClosesTheButtons() {
        assertThat(webhook(Updates.callback(510, "bw:77:125"))).isEqualTo(200);

        var request = published(510);
        assertThat(request.get("kind").asString()).isEqualTo("log_food");
        assertThat(request.get("food_id").asLong()).isEqualTo(77);
        assertThat(request.get("grams").asDouble()).isEqualTo(125.0);
        assertThat(request.get("barcode").isNull()).isTrue();
        assertThat(request.get("user").get("id").asLong()).isEqualTo(42);
        // The message with the buttons is the one the result will answer.
        assertThat(request.get("client").get("message_id").asString()).isEqualTo("510");
        assertThat(request.get("request_id").asString())
                .isEqualTo(RequestIds.forMessage("telegram", "777", "510").toString());
        assertThat(body(edits().get(0)).get("text").asString()).isEqualTo("Selected weight: 125 g");
        assertThat(body(edits().get(0)).has("reply_markup")).isFalse();
        assertThat(callbackAnswers()).hasSize(1);
    }

    @Test
    void aDoubleTapIsTheSameRequest() {
        webhook(Updates.callback(511, "bw:77:100"));
        webhook(Updates.callback(511, "bw:77:100"));
        UUID id = RequestIds.forMessage("telegram", "777", "511");

        await().atMost(Duration.ofSeconds(30)).until(() -> probe.count(Topics.MEALS_REQUESTS, id) == 2);
    }

    @Test
    void aTypedWeightAnswersTheProductPrompt() {
        String prompt = "Yogur natural (Hacendado)\nHow much did you eat?\nProduct #77\nOr reply to this message...";

        assertThat(webhook(Updates.reply(520, "150 g", prompt))).isEqualTo(200);

        var request = published(520);
        assertThat(request.get("kind").asString()).isEqualTo("log_food");
        assertThat(request.get("food_id").asLong()).isEqualTo(77);
        assertThat(request.get("grams").asDouble()).isEqualTo(150.0);
        assertThat(request.get("client").get("message_id").asString()).as("the user's reply").isEqualTo("520");
        assertThat(sentMessages()).as("no apology, the answer comes from the worker").isEmpty();
    }

    @Test
    void aTypedWeightMayUseACommaOrOtherLanguageUnits() {
        String prompt = "Producto\nProduct #77\n";

        webhook(Updates.reply(521, "87,5 г", prompt));

        assertThat(published(521).get("grams").asDouble()).isEqualTo(87.5);
    }

    @Test
    void aReplyThatIsNotAWeightIsAskedAgainAndNothingIsPublished() {
        String prompt = "Yogur natural\nProduct #77\n";

        webhook(Updates.reply(522, "a lot", prompt));
        webhook(Updates.reply(523, "0", prompt));
        webhook(Updates.reply(524, "9000", prompt));

        assertThat(sentMessages()).hasSize(3);
        sentMessages().forEach(m -> assertThat(body(m).get("text").asString()).isEqualTo("Send the weight in grams, for example 150."));
        UUID id = RequestIds.forMessage("telegram", "777", "522");
        assertThat(probe.none(Topics.MEALS_REQUESTS, id, Duration.ofSeconds(2))).isTrue();
    }

    @Test
    void aReplyToAnyOtherBotMessageIsAnOrdinaryMessage() {
        webhook(Updates.reply(530, "plátano 150 g", "Saved:\n#9812 Banana, 150 g"));

        var request = published(530);
        assertThat(request.get("kind").asString()).isEqualTo("text");
        assertThat(request.get("text").asString()).isEqualTo("plátano 150 g");
    }

    @Test
    void notThisProductExplainsThatAddingProductsIsNotAvailableYet() {
        webhook(Updates.callback(540, "ba:" + Updates.BARCODE));

        assertThat(callbackAnswers()).hasSize(1);
        assertThat(body(callbackAnswers().get(0)).get("text").asString()).isEqualTo("Adding products is not available yet.");
        assertThat(sentMessages()).isEmpty();
    }

    @Test
    void aButtonWithDataTheBotDoesNotUnderstandIsAnsweredAndIgnored() {
        assertThat(webhook(Updates.callback(550, "zz:1"))).isEqualTo(200);
        assertThat(webhook(Updates.callback(551, "bw:abc:def"))).isEqualTo(200);
        assertThat(webhook(Updates.callback(552, "bw:77"))).isEqualTo(200);

        assertThat(callbackAnswers()).hasSize(3);
        UUID id = RequestIds.forMessage("telegram", "777", "551");
        assertThat(probe.none(Topics.MEALS_REQUESTS, id, Duration.ofSeconds(2))).isTrue();
    }

    @Test
    void whenFoodServiceIsDownThePickButtonSaysItIsBusy() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/77")).willReturn(aResponse().withStatus(503)));

        assertThat(webhook(Updates.callback(560, "bp:77"))).isEqualTo(200);

        assertThat(sentMessages()).hasSize(1);
        assertThat(body(sentMessages().get(0)).get("text").asString()).contains("busy");
    }

    private static org.awaitility.core.ConditionFactory await() {
        return org.awaitility.Awaitility.await();
    }
}
