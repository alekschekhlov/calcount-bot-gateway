package org.calcount.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;

import com.github.tomakehurst.wiremock.WireMockServer;

/** Canned Telegram Bot API and food-service responses. */
public final class Stubs {

    public static final String TOKEN = "TESTTOKEN";

    public static final String USER_JSON = """
            {"id":42,"timezone":"Europe/Madrid","language":"es","country":"ES","dailyGoalKcal":null,"shareOff":false}""";

    private Stubs() {}

    /** The Telegram methods the bot calls, all answering ok. */
    public static void telegramOk(WireMockServer server) {
        server.stubFor(post(urlPathMatching("/bot" + TOKEN + "/(sendChatAction|answerCallbackQuery|editMessageText)"))
                .willReturn(okJson("{\"ok\":true,\"result\":true}")));
        server.stubFor(post(urlPathEqualTo("/bot" + TOKEN + "/sendMessage"))
                .willReturn(okJson("{\"ok\":true,\"result\":{\"message_id\":901}}")));
    }

    public static void identity(WireMockServer server, String userJson) {
        server.stubFor(put(urlPathMatching("/identities/telegram/\\d+")).willReturn(okJson(userJson)));
    }

    /** Telegram serves a photo: getFile points at a path, the path serves the bytes. */
    public static void telegramFile(WireMockServer server, String fileId, byte[] bytes) {
        server.stubFor(post(urlPathEqualTo("/bot" + TOKEN + "/getFile"))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath("$.file_id",
                        com.github.tomakehurst.wiremock.client.WireMock.equalTo(fileId)))
                .willReturn(okJson("{\"ok\":true,\"result\":{\"file_id\":\"" + fileId
                        + "\",\"file_path\":\"photos/" + fileId + ".jpg\"}}")));
        server.stubFor(get(urlPathEqualTo("/file/bot" + TOKEN + "/photos/" + fileId + ".jpg"))
                .willReturn(aResponse().withBody(bytes)));
    }

    public static void repliesNotSent(WireMockServer server) {
        server.stubFor(get(urlPathMatching("/replies/.*")).willReturn(okJson("{\"requestId\":\"x\",\"sent\":false,\"sentAt\":null}")));
        server.stubFor(put(urlPathMatching("/replies/.*")).willReturn(aResponse().withStatus(204)));
    }
}
