package org.calcount.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.calcount.messages.RequestIds;
import org.calcount.messages.Topics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Commands are answered at once through food-service: no Kafka, no Claude. */
class CommandsTest extends GatewayTestBase {

    private static final String EN_USER = Stubs.USER_JSON.replace("\"language\":\"es\"", "\"language\":\"en\"");
    private static final String TODAY = LocalDate.now(ZoneId.of("Europe/Madrid")).toString();

    @BeforeEach
    void englishUser() {
        Stubs.identity(wiremock, EN_USER);
    }

    private String command(long messageId, String text) {
        assertThat(webhook(Updates.text(messageId, text))).isEqualTo(200);
        return lastReply();
    }

    @Test
    void startGreetsAndTellsTheTimeZone() {
        assertThat(command(1, "/start")).contains("food diary").contains("Europe/Madrid").contains("/tz");
    }

    @Test
    void helpListsTheCommands() {
        assertThat(command(2, "/help")).contains("/today", "/undo", "/edit", "/tz", "/lang", "/country");
    }

    @Test
    void commandsAreNotSentToKafka() {
        command(3, "/help");

        UUID id = RequestIds.forMessage("telegram", "777", "3");
        assertThat(probe.none(Topics.MEALS_REQUESTS, id, Duration.ofSeconds(2))).isTrue();
    }

    @Test
    void aCommandAddressedToTheBotByNameWorks() {
        assertThat(command(4, "/help@CalorieBot")).contains("/today");
    }

    @Test
    void tzChangesTheZoneAndLetsFoodServiceDeriveTheCountry() {
        wiremock.stubFor(put(urlPathEqualTo("/users/42")).willReturn(okJson(
                EN_USER.replace("Europe/Madrid", "Atlantic/Canary"))));

        String reply = command(5, "/tz Atlantic/Canary");

        assertThat(reply).contains("Atlantic/Canary").contains("ES");
        wiremock.verify(1, putRequestedFor(urlPathEqualTo("/users/42"))
                .withRequestBody(matchingJsonPath("$.timezone", equalTo("Atlantic/Canary")))
                .withRequestBody(matchingJsonPath("$.country", com.github.tomakehurst.wiremock.client.WireMock.absent()))
                .withRequestBody(matchingJsonPath("$.language", equalTo("en"))));
    }

    @Test
    void anUnknownTimeZoneIsExplained() {
        wiremock.stubFor(put(urlPathEqualTo("/users/42")).willReturn(aResponse().withStatus(400)));

        assertThat(command(6, "/tz Mars/Base")).contains("Mars/Base").contains("/tz Europe/Madrid");
        assertThat(command(7, "/tz")).contains("/tz Europe/Madrid");
    }

    @Test
    void langChangesTheReplyLanguageAndAnswersInIt() {
        wiremock.stubFor(put(urlPathEqualTo("/users/42")).willReturn(okJson(
                EN_USER.replace("\"language\":\"en\"", "\"language\":\"ru\""))));

        assertThat(command(8, "/lang ru")).isEqualTo("Язык ответов: русский.");
        wiremock.verify(1, putRequestedFor(urlPathEqualTo("/users/42"))
                .withRequestBody(matchingJsonPath("$.language", equalTo("ru"))));
        assertThat(command(9, "/lang fr")).contains("/lang ru");
    }

    @Test
    void countrySetsTheCountry() {
        wiremock.stubFor(put(urlPathEqualTo("/users/42")).willReturn(okJson(
                EN_USER.replace("\"country\":\"ES\"", "\"country\":\"PT\""))));

        assertThat(command(10, "/country pt")).isEqualTo("Country: PT.");
        wiremock.verify(1, putRequestedFor(urlPathEqualTo("/users/42"))
                .withRequestBody(matchingJsonPath("$.country", equalTo("PT"))));
        assertThat(command(11, "/country spain")).contains("/country ES");
        assertThat(command(12, "/country")).contains("/country ES");
    }

    @Test
    void todayListsTheEntriesAndTheTotals() {
        wiremock.stubFor(get(urlPathEqualTo("/stats/day")).willReturn(okJson("""
                {"date":"%s","entries":[
                  {"id":9812,"displayName":"Banana","grams":150.0,"kcal":133.5,"protein":1.7,"fat":0.5,"carbs":34.2,"source":"reference"},
                  {"id":9813,"displayName":"Coffee","grams":200.0,"kcal":58.0,"protein":3.0,"fat":3.0,"carbs":4.6,"source":"llm_estimate"}],
                 "totals":{"date":"%s","entries":2,"kcal":191.5,"protein":4.7,"fat":3.5,"carbs":38.8}}""".formatted(TODAY, TODAY))));

        String reply = command(13, "/today");

        assertThat(reply).contains("Today, " + TODAY)
                .contains("#9812 Banana, 150 g - 134 kcal (P 1.7 / F 0.5 / C 34.2)")
                .contains("#9813 Coffee, 200 g - 58 kcal (P 3 / F 3 / C 4.6)")
                .contains("Total: 192 kcal · P 5 / F 4 / C 39 · 2 entries");
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/stats/day")).withQueryParam("userId", equalTo("42")));
    }

    @Test
    void todayShowsTheGoalWhenThereIsOne() {
        Stubs.identity(wiremock, EN_USER.replace("\"dailyGoalKcal\":null", "\"dailyGoalKcal\":2000"));
        wiremock.stubFor(get(urlPathEqualTo("/stats/day")).willReturn(okJson("""
                {"date":"%s","entries":[{"id":1,"displayName":"Rice","grams":100.0,"kcal":130.0,"protein":2.7,"fat":0.3,"carbs":28.0,"source":"reference"}],
                 "totals":{"date":"%s","entries":1,"kcal":130.0,"protein":2.7,"fat":0.3,"carbs":28.0}}""".formatted(TODAY, TODAY))));

        assertThat(command(14, "/today")).contains("Goal: 2000 kcal, left: 1870");
    }

    @Test
    void todayWithNothingSaysSo() {
        wiremock.stubFor(get(urlPathEqualTo("/stats/day")).willReturn(okJson("""
                {"date":"%s","entries":[],"totals":{"date":"%s","entries":0,"kcal":0,"protein":0,"fat":0,"carbs":0}}"""
                .formatted(TODAY, TODAY))));

        assertThat(command(15, "/today")).isEqualTo("Nothing logged today yet.");
    }

    @Test
    void todayIsAnsweredInTheUsersLanguage() {
        Stubs.identity(wiremock, Stubs.USER_JSON.replace("\"language\":\"es\"", "\"language\":\"ru\""));
        wiremock.stubFor(get(urlPathEqualTo("/stats/day")).willReturn(okJson("""
                {"date":"%s","entries":[{"id":1,"displayName":"Рис","grams":100.0,"kcal":130.0,"protein":2.7,"fat":0.3,"carbs":28.0,"source":"reference"}],
                 "totals":{"date":"%s","entries":1,"kcal":130.0,"protein":2.7,"fat":0.3,"carbs":28.0}}""".formatted(TODAY, TODAY))));

        assertThat(command(16, "/today")).contains("Сегодня").contains("ккал (Б 2.7 / Ж 0.3 / У 28)").contains("Итого");
    }

    @Test
    void statsAsksForTheLastNDaysInTheUsersTimeZone() {
        wiremock.stubFor(get(urlPathEqualTo("/stats/range")).willReturn(okJson("""
                [{"date":"%s","entries":2,"kcal":1240.0,"protein":61.2,"fat":40.3,"carbs":150.8}]""".formatted(TODAY))));

        String reply = command(17, "/stats 3");

        assertThat(reply).contains("Last 3 days").contains(TODAY + ": 1240 kcal · P 61 / F 40 / C 151 · 2 entries");
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/stats/range"))
                .withQueryParam("from", equalTo(LocalDate.parse(TODAY).minusDays(2).toString()))
                .withQueryParam("to", equalTo(TODAY)));
    }

    @Test
    void statsDefaultsToAWeekAndIsCappedAtAMonth() {
        wiremock.stubFor(get(urlPathEqualTo("/stats/range")).willReturn(okJson("[]")));

        command(18, "/stats");
        command(19, "/stats 400");

        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/stats/range"))
                .withQueryParam("from", equalTo(LocalDate.parse(TODAY).minusDays(6).toString())));
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/stats/range"))
                .withQueryParam("from", equalTo(LocalDate.parse(TODAY).minusDays(30).toString())));
        assertThat(command(20, "/stats abc")).contains("/stats 7");
        assertThat(command(21, "/stats 0")).contains("/stats 7");
    }

    @Test
    void usageSumsTodayAndTheMonth() {
        wiremock.stubFor(get(urlPathEqualTo("/users/42/usage")).willReturn(okJson("""
                [{"date":"%s","model":"claude-haiku-5-5","requests":2,"inputTokens":1500,"outputTokens":300,"cacheReadTokens":0,"cacheWriteTokens":0},
                 {"date":"2000-01-01","model":"claude-haiku-5-5","requests":3,"inputTokens":4000,"outputTokens":900,"cacheReadTokens":0,"cacheWriteTokens":0}]"""
                .formatted(TODAY))));

        String reply = command(22, "/usage");

        assertThat(reply).contains("Today: 2 requests, 1500 in / 300 out")
                .contains("This month: 5 requests, 5500 in / 1200 out");
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/users/42/usage"))
                .withQueryParam("from", equalTo(LocalDate.parse(TODAY).withDayOfMonth(1).toString()))
                .withQueryParam("to", equalTo(TODAY)));
    }

    @Test
    void delDeletesAnEntryOfTheUser() {
        wiremock.stubFor(delete(urlPathEqualTo("/entries/9812")).willReturn(aResponse().withStatus(204)));

        assertThat(command(23, "/del 9812")).isEqualTo("Deleted #9812.");
        wiremock.verify(1, deleteRequestedFor(urlPathEqualTo("/entries/9812")).withQueryParam("userId", equalTo("42")));
        assertThat(command(24, "/del")).contains("/del 9812");
        assertThat(command(25, "/del abc")).contains("/del 9812");
    }

    @Test
    void undoUsesTheMessageAsItsIdempotencyKey() {
        wiremock.stubFor(post(urlPathEqualTo("/entries/undo")).willReturn(okJson("""
                {"entry":{"id":9813,"displayName":"Coffee","grams":200.0,"kcal":58.0,"protein":3.0,"fat":3.0,"carbs":4.6,"source":"reference"},
                 "dayTotals":{"date":"%s","entries":1,"kcal":133.5,"protein":1.7,"fat":0.5,"carbs":34.2}}""".formatted(TODAY))));

        assertThat(command(26, "/undo")).isEqualTo("Deleted #9813: Coffee.");
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/entries/undo"))
                .withQueryParam("userId", equalTo("42")).withHeader("Idempotency-Key", equalTo("telegram:777:26")));
    }

    @Test
    void undoWithNothingToUndo() {
        wiremock.stubFor(post(urlPathEqualTo("/entries/undo")).willReturn(aResponse().withStatus(404)));

        assertThat(command(27, "/undo")).isEqualTo("There is nothing to undo.");
    }

    @Test
    void editCorrectsTheWeight() {
        wiremock.stubFor(patch(urlPathEqualTo("/entries/9812")).willReturn(okJson("""
                {"entry":{"id":9812,"displayName":"Banana","grams":180.0,"kcal":160.2,"protein":2.0,"fat":0.5,"carbs":41.0,"source":"reference"},
                 "dayTotals":{"date":"%s","entries":1,"kcal":160.2,"protein":2.0,"fat":0.5,"carbs":41.0}}""".formatted(TODAY))));

        assertThat(command(28, "/edit 9812 180")).isEqualTo("#9812 is now 180 g - 160 kcal.");
        wiremock.verify(1, patchRequestedFor(urlPathEqualTo("/entries/9812"))
                .withHeader("Idempotency-Key", equalTo("telegram:777:28"))
                .withRequestBody(matchingJsonPath("$.userId", equalTo("42")))
                .withRequestBody(matchingJsonPath("$.grams", equalTo("180.0"))));
        wiremock.verify(1, patchRequestedFor(urlPathEqualTo("/entries/9812")));
    }

    @Test
    void editAcceptsACommaAndAUnit() {
        wiremock.stubFor(patch(urlPathEqualTo("/entries/5")).willReturn(okJson("""
                {"entry":{"id":5,"displayName":"Rice","grams":87.5,"kcal":113.8,"protein":2.0,"fat":0.2,"carbs":24.0,"source":"reference"},
                 "dayTotals":{"date":"%s","entries":1,"kcal":113.8,"protein":2.0,"fat":0.2,"carbs":24.0}}""".formatted(TODAY))));

        assertThat(command(29, "/edit 5 87,5 g")).contains("87.5 g");
    }

    @Test
    void editRejectsWhatCannotBeRight() {
        assertThat(command(30, "/edit 9812")).contains("/edit 9812 180");
        assertThat(command(31, "/edit abc 100")).contains("/edit 9812 180");
        assertThat(command(32, "/edit 9812 0")).contains("5000");
        assertThat(command(33, "/edit 9812 9000")).contains("5000");
        wiremock.verify(0, patchRequestedFor(urlPathEqualTo("/entries/9812")));
    }

    @Test
    void editOfAnEntryThatIsNotTheUsers() {
        wiremock.stubFor(patch(urlPathEqualTo("/entries/777")).willReturn(aResponse().withStatus(404)));

        assertThat(command(34, "/edit 777 100")).isEqualTo("I did not find entry #777.");
    }

    @Test
    void featuresThatAreNotBuiltYetSaySo() {
        for (String text : new String[] {"/recipe my syrniki: eggs 2", "/recipes", "/override " + Updates.BARCODE,
                "/share_off on", "/admin_resolve " + Updates.BARCODE + " 1"}) {
            assertThat(command(40, text)).as(text).isEqualTo("This is not available yet.");
        }
    }

    @Test
    void anUnknownCommandPointsToHelp() {
        assertThat(command(41, "/dance")).contains("/help");
    }

    @Test
    void whenFoodServiceFailsInTheMiddleOfACommandTheUserIsTold() {
        wiremock.stubFor(get(urlPathEqualTo("/stats/day")).willReturn(aResponse().withStatus(503)));

        assertThat(command(42, "/today")).contains("busy");
    }
}
