package org.calcount.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.UUID;
import org.calcount.messages.RequestIds;
import org.calcount.messages.Topics;
import org.junit.jupiter.api.Test;

class InboundTest extends GatewayTestBase {

    private static byte[] barcodePng(String contents) throws Exception {
        var matrix = new MultiFormatWriter().encode(contents, BarcodeFormat.EAN_13, 400, 160);
        var out = new ByteArrayOutputStream();
        MatrixToImageWriter.writeToStream(matrix, "PNG", out);
        return out.toByteArray();
    }

    @Test
    void anUpdateWithoutTheRightSecretIsRefused() {
        assertThat(webhook(Updates.text(1, "banana"), null)).isEqualTo(403);
        assertThat(webhook(Updates.text(1, "banana"), "wrong")).isEqualTo(403);
        assertThat(identityCalls()).isEmpty();
        assertThat(sentMessages()).isEmpty();
    }

    @Test
    void aTextMessageIsPublishedForTheWorker() {
        assertThat(webhook(Updates.text(11, "plátano 150 g y un café"))).isEqualTo(200);

        var request = published(11);
        assertThat(request.get("kind").asString()).isEqualTo("text");
        assertThat(request.get("text").asString()).isEqualTo("plátano 150 g y un café");
        assertThat(request.get("barcode").isNull()).isTrue();
        assertThat(request.get("photo_ref").isNull()).isTrue();
        // The user, resolved through food-service (internal id), and the client block to route the reply.
        assertThat(request.get("user").get("id").asLong()).isEqualTo(42);
        assertThat(request.get("user").get("language").asString()).isEqualTo("es");
        assertThat(request.get("user").get("country").asString()).isEqualTo("ES");
        assertThat(request.get("client").get("provider").asString()).isEqualTo("telegram");
        assertThat(request.get("client").get("chat_id").asString()).isEqualTo("777");
        assertThat(request.get("client").get("message_id").asString()).isEqualTo("11");
        assertThat(request.get("request_id").asString())
                .isEqualTo(RequestIds.forMessage("telegram", "777", "11").toString());
        assertThat(request.get("schema_version").asInt()).isEqualTo(1);
    }

    @Test
    void callsToTelegramCarryAContentLengthAndAreNotChunked() {
        webhook(Updates.text(16, "/help"));
        org.awaitility.Awaitility.await().atMost(WAIT).until(() -> !sentMessages().isEmpty());

        var request = sentMessages().get(0);
        assertThat(request.getHeader("Content-Length")).isNotNull();
        assertThat(request.getHeader("Transfer-Encoding")).isNull();
        assertThat(request.getHeader("Content-Type")).startsWith("application/json");
    }

    @Test
    void theRequestIsKeyedByTheUserAndCarriesItsHeaders() {
        webhook(Updates.text(12, "banana"));
        UUID id = RequestIds.forMessage("telegram", "777", "12");

        var seen = probe.await(Topics.MEALS_REQUESTS, id, WAIT);

        assertThat(seen.key()).isEqualTo("42");
        assertThat(seen.headers()).containsEntry("request_id", id.toString()).containsEntry("schema_version", "1");
    }

    @Test
    void theBotShowsTypingAndResolvesTheUserWithTheirTelegramLanguage() {
        webhook(Updates.text(13, "banana", "es-ES"));
        published(13);

        wiremock.verify(1, com.github.tomakehurst.wiremock.client.WireMock
                .postRequestedFor(urlPathEqualTo("/bot" + Stubs.TOKEN + "/sendChatAction")));
        var identity = identityCalls();
        assertThat(identity).hasSize(1);
        assertThat(identity.get(0).getUrl()).endsWith("/identities/telegram/777");
        assertThat(body(identity.get(0)).get("language").asString()).isEqualTo("es");
    }

    @Test
    void aLanguageTheBotDoesNotSpeakStartsAsRussian() {
        webhook(Updates.text(14, "banana", "de"));
        published(14);

        assertThat(body(identityCalls().get(0)).get("language").asString()).isEqualTo("ru");
    }

    @Test
    void aMessageWithNoLanguageStartsAsRussian() {
        webhook(Updates.text(15, "banana", null));
        published(15);

        assertThat(body(identityCalls().get(0)).get("language").asString()).isEqualTo("ru");
    }

    @Test
    void aBarcodeOnItsOwnIsPublishedAsABarcodeWithNoText() {
        webhook(Updates.text(21, Updates.BARCODE));

        var request = published(21);
        assertThat(request.get("kind").asString()).isEqualTo("barcode");
        assertThat(request.get("barcode").asString()).isEqualTo(Updates.BARCODE);
        assertThat(request.get("text").isNull()).isTrue();
    }

    @Test
    void whatIsWrittenNextToTheBarcodeTravelsAlongAsTheText() {
        webhook(Updates.text(22, Updates.BARCODE + " 150 g"));
        webhook(Updates.text(23, "una taza " + Updates.BARCODE));

        assertThat(published(22).get("text").asString()).isEqualTo("150 g");
        assertThat(published(23).get("text").asString()).isEqualTo("una taza");
        assertThat(published(23).get("kind").asString()).isEqualTo("barcode");
    }

    @Test
    void aNumberWithAWrongCheckDigitIsJustText() {
        webhook(Updates.text(24, "8410000000000"));
        webhook(Updates.text(25, "comí 20261024 pasos"));

        assertThat(published(24).get("kind").asString()).isEqualTo("text");
        assertThat(published(25).get("kind").asString()).isEqualTo("text");
    }

    @Test
    void aPhotoOfABarcodeIsReadWithZxingAndPublishedAsABarcode() throws Exception {
        Stubs.telegramFile(wiremock, "large", barcodePng(Updates.BARCODE));

        webhook(Updates.photo(31, "150 g"));

        var request = published(31);
        assertThat(request.get("kind").asString()).isEqualTo("barcode");
        assertThat(request.get("barcode").asString()).isEqualTo(Updates.BARCODE);
        assertThat(request.get("text").asString()).as("the caption is the quantity").isEqualTo("150 g");
        assertThat(request.get("photo_ref").isNull()).isTrue();
    }

    @Test
    void aPhotoOfFoodIsPublishedWithTheLargestSizeForClaude() {
        Stubs.telegramFile(wiremock, "large", "not a barcode, not even an image".getBytes());

        webhook(Updates.photo(32, "mi comida"));

        var request = published(32);
        assertThat(request.get("kind").asString()).isEqualTo("photo");
        assertThat(request.get("photo_ref").asString()).isEqualTo("large");
        assertThat(request.get("text").asString()).isEqualTo("mi comida");
        assertThat(request.get("barcode").isNull()).isTrue();
    }

    @Test
    void aPhotoTelegramWillNotHandOverIsStillPassedOnAsAFoodPhoto() {
        wiremock.stubFor(post(urlPathEqualTo("/bot" + Stubs.TOKEN + "/getFile")).willReturn(aResponse().withStatus(500)));

        webhook(Updates.photo(33, null));

        var request = published(33);
        assertThat(request.get("kind").asString()).isEqualTo("photo");
        assertThat(request.get("text").isNull()).isTrue();
    }

    @Test
    void aRedeliveredUpdateGetsTheSameRequestId() {
        webhook(Updates.text(41, "banana"));
        webhook(Updates.text(41, "banana"));
        UUID id = RequestIds.forMessage("telegram", "777", "41");

        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(30))
                .until(() -> probe.count(Topics.MEALS_REQUESTS, id) == 2);
    }

    @Test
    void groupChatsBotsAndOtherUpdateKindsAreIgnored() {
        assertThat(webhook(Updates.inGroup(51, "banana"))).isEqualTo(200);
        assertThat(webhook(Updates.edited(52, "banana"))).isEqualTo(200);
        assertThat(webhook("{\"update_id\":1,\"message\":{\"message_id\":53,\"from\":{\"id\":9,\"is_bot\":true},"
                + "\"chat\":{\"id\":9,\"type\":\"private\"},\"text\":\"hi\"}}")).isEqualTo(200);
        assertThat(webhook("{\"hello\":\"world\"}")).isEqualTo(200);

        assertThat(identityCalls()).isEmpty();
        UUID id = RequestIds.forMessage("telegram", "777", "51");
        assertThat(probe.none(Topics.MEALS_REQUESTS, id, Duration.ofSeconds(2))).isTrue();
    }

    @Test
    void aFailingTypingActionDoesNotStopTheMessage() {
        wiremock.stubFor(post(urlPathEqualTo("/bot" + Stubs.TOKEN + "/sendChatAction"))
                .willReturn(aResponse().withStatus(500)));

        assertThat(webhook(Updates.text(61, "banana"))).isEqualTo(200);

        assertThat(published(61).get("kind").asString()).isEqualTo("text");
    }

    @Test
    void whenFoodServiceIsDownTheUserIsToldAndNothingIsPublished() {
        wiremock.stubFor(put(urlPathMatching("/identities/telegram/\\d+")).willReturn(aResponse().withStatus(503)));

        assertThat(webhook(Updates.text(71, "banana"))).as("answered, not retried by Telegram").isEqualTo(200);

        assertThat(lastReply()).contains("ocupado");     // "unavailable" in the Telegram language, Spanish
        UUID id = RequestIds.forMessage("telegram", "777", "71");
        assertThat(probe.none(Topics.MEALS_REQUESTS, id, Duration.ofSeconds(2))).isTrue();
    }
}
