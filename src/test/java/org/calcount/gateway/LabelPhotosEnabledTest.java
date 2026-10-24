package org.calcount.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** With the label photo flow on, "Not this product" asks for a photo and the photo becomes a label_photo request. */
@TestPropertySource(properties = "gateway.label-photos-enabled=true")
class LabelPhotosEnabledTest extends GatewayTestBase {

    @BeforeEach
    void englishUser() {
        Stubs.identity(wiremock, Stubs.USER_JSON.replace("\"language\":\"es\"", "\"language\":\"en\""));
    }

    @Test
    void notThisProductAsksForAPhotoOfTheLabel() {
        webhook(Updates.callback(600, "ba:" + Updates.BARCODE));

        assertThat(sentMessages()).hasSize(1);
        var sent = body(sentMessages().get(0));
        assertThat(sent.get("text").asString()).contains("No data for " + Updates.BARCODE).contains("[override]");
        assertThat(sent.get("reply_markup").get("force_reply").asBoolean()).isTrue();
        assertThat(sent.get("reply_parameters").get("message_id").asLong()).isEqualTo(600);
    }

    @Test
    void aPhotoSentAsTheReplyBecomesAPersonalLabelPhoto() {
        String prompt = "No data for " + Updates.BARCODE + ". Reply with a photo of the nutrition table.\n[override]";

        webhook(replyWithPhoto(610, prompt));

        var request = published(610);
        assertThat(request.get("kind").asString()).isEqualTo("label_photo");
        assertThat(request.get("barcode").asString()).isEqualTo(Updates.BARCODE);
        assertThat(request.get("photo_ref").asString()).isEqualTo("large");
        assertThat(request.get("override").asBoolean()).isTrue();
    }

    @Test
    void aPhotoForAnUnknownBarcodeIsNotAnOverride() {
        String prompt = "No data for " + Updates.BARCODE + ". Reply with a photo of the nutrition table.";

        webhook(replyWithPhoto(611, prompt));

        var request = published(611);
        assertThat(request.get("kind").asString()).isEqualTo("label_photo");
        assertThat(request.get("override").asBoolean()).isFalse();
    }

    private static String replyWithPhoto(long messageId, String botText) {
        return """
                {"update_id":%d,"message":{"message_id":%d,"from":{"id":777,"is_bot":false,"language_code":"en"},
                 "chat":{"id":777,"type":"private"},"date":1760000000,
                 "photo":[{"file_id":"small","file_size":100},{"file_id":"large","file_size":5000}],
                 "reply_to_message":{"message_id":900,"from":{"id":1,"is_bot":true},"chat":{"id":777,"type":"private"},
                                     "text":%s}}}"""
                .formatted(messageId + 1000, messageId, "\"" + botText.replace("\n", "\\n") + "\"");
    }
}
