package org.calcount.gateway.render;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.calcount.messages.ErrorCode;
import org.calcount.messages.MealResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.support.ResourceBundleMessageSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class ResultRendererTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private final ResultRenderer renderer = new ResultRenderer(messages());

    private static Messages messages() {
        var source = new ResourceBundleMessageSource();
        source.setBasename("messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        return new Messages(source);
    }

    private static ObjectNode example(String name) throws IOException {
        try (InputStream in = ResultRendererTest.class.getResourceAsStream("/contract-examples/results/" + name + ".json")) {
            return (ObjectNode) MAPPER.readTree(in);
        }
    }

    private Rendered render(ObjectNode json) {
        return renderer.render(MAPPER.treeToValue(json, MealResult.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"saved", "partial", "failed", "recipe_draft", "needs_label_photo", "label_saved",
            "choose_product"})
    void everyMessageShippedInTheContractLibraryCanBeRenderedInEveryLanguage(String name) throws IOException {
        for (String lang : List.of("en", "ru", "es")) {
            ObjectNode json = example(name);
            json.put("language", lang);

            Rendered out = render(json);

            assertThat(out.text()).as(name + "/" + lang).isNotBlank().doesNotContain("??").doesNotContain("{0}");
        }
    }

    @Test
    void aSavedMealListsEachEntryAndTheDayTotals() throws IOException {
        ObjectNode json = example("saved");
        json.put("language", "en");

        String text = render(json).text();

        assertThat(text).startsWith("Saved:")
                .contains("#9812 Plátano, 150 g - 134 kcal (P 1.6 / F 0.5 / C 34.3)")
                .contains("Today: 1240 kcal · P 61 / F 40 / C 151 · 7 entries");
    }

    @Test
    void anEstimateIsMarkedAndAnAssumedPortionAsksForACorrection() throws IOException {
        ObjectNode json = example("saved");
        json.put("language", "en");

        String text = render(json).text();

        // item 2 of the example: source llm_estimate, assumed_grams true
        assertThat(text).contains("#9813 ≈ Café con leche, 200 g* - 58 kcal")
                .contains("* default portion, to correct: /edit 9813 <grams>");
    }

    @Test
    void aFoodThatIsNotConfirmedGetsANote() throws IOException {
        ObjectNode json = example("saved");
        json.put("language", "en");
        ((ObjectNode) json.get("items").get(0)).put("verification", "unverified");

        assertThat(render(json).text()).contains("≈ Plátano").contains("(from a label photo, not confirmed)");
    }

    @Test
    void aPersonalRecipeIsTagged() throws IOException {
        ObjectNode json = example("partial");
        json.put("language", "en");

        assertThat(render(json).text()).contains("Syrniki (your recipe)");
    }

    @Test
    void anItemThatWasNotFoundIsListedWithoutAnEntryNumber() throws IOException {
        ObjectNode json = example("partial");
        json.put("language", "en");

        String text = render(json).text();

        assertThat(text).contains("- zumo misterioso: not found");
        assertThat(text).doesNotContain("#null");
    }

    @Test
    void aRejectedEstimateSaysItCouldNotBeEstimated() throws IOException {
        ObjectNode json = example("partial");
        json.put("language", "en");
        ((ObjectNode) json.get("items").get(1)).put("not_found_reason", "estimate_rejected");

        assertThat(render(json).text()).contains("- zumo misterioso: I could not estimate it.");
    }

    @Test
    void theSameMealIsSavedInRussianAndSpanishWithTheirOwnLabels() throws IOException {
        ObjectNode ru = example("saved");
        ru.put("language", "ru");
        ObjectNode es = example("saved");
        es.put("language", "es");

        assertThat(render(ru).text()).startsWith("Записано:").contains("ккал (Б 1.6 / Ж 0.5 / У 34.3)").contains("Сегодня:");
        assertThat(render(es).text()).startsWith("Anotado:").contains("kcal (P 1.6 / G 0.5 / C 34.3)").contains("Hoy:");
    }

    @Test
    void everyErrorCodeHasAMessageInEveryLanguage() throws IOException {
        for (ErrorCode code : ErrorCode.values()) {
            for (String lang : List.of("en", "ru", "es")) {
                ObjectNode json = example("failed");
                json.put("language", lang);
                ((ObjectNode) json.get("error")).put("code", code.wire());

                assertThat(render(json).text()).as(code + "/" + lang).isNotBlank().doesNotContain("??");
            }
        }
    }

    @Test
    void aFailureShowsNoTechnicalDetail() throws IOException {
        ObjectNode json = example("failed");
        json.put("language", "en");

        assertThat(render(json).text()).doesNotContain("anthropic").doesNotContain("529").doesNotContain("SDK");
    }

    @Test
    void chooseProductListsTheProductsWithOnePickButtonEachAndAWayOut() throws IOException {
        ObjectNode json = example("choose_product");
        json.put("language", "en");

        Rendered out = render(json);

        assertThat(out.text()).contains("Found for 8410000000000:")
                .contains("1. Yogur natural (Hacendado) - 61 kcal per 100 g (P 3.5 / F 3.3 / C 4.7), serving 125 g")
                .contains("Pick the product:");
        var rows = out.keyboard().rows();
        assertThat(rows.get(0).get(0).callbackData()).isEqualTo("bp:77");
        assertThat(rows.get(0).get(0).text()).isEqualTo("1. Yogur natural");
        assertThat(rows.get(rows.size() - 1).get(0).callbackData()).isEqualTo("ba:8410000000000");
        assertThat(out.forceReply()).isFalse();
    }

    @Test
    void anUnconfirmedProductIsFlaggedInTheChoice() throws IOException {
        ObjectNode json = example("choose_product");
        json.put("language", "en");
        ((ObjectNode) json.get("product_choice").get("choices").get(0)).put("verification", "unverified");

        assertThat(render(json).text()).contains("≈ from a label photo, not confirmed");
    }

    @Test
    void aSavedLabelOffersTheSameButtonsAsAChoice() throws IOException {
        ObjectNode json = example("label_saved");
        json.put("language", "en");

        Rendered out = render(json);

        assertThat(out.text()).contains("Saved the product from the label: Yogur natural.").contains("≈ from a label photo");
        assertThat(out.keyboard().rows().get(0).get(0).callbackData()).isEqualTo("bp:512");
    }

    @Test
    void aMissingLabelPhotoOpensAReplyToTheMessage() throws IOException {
        ObjectNode json = example("needs_label_photo");
        json.put("language", "en");

        Rendered out = render(json);

        assertThat(out.text()).isEqualTo("No data for 8410000000000. Reply with a photo of the nutrition table.");
        assertThat(out.forceReply()).isTrue();
        assertThat(out.keyboard()).isNull();
    }

    @Test
    void aVeryLongProductNameDoesNotBreakTheButton() throws IOException {
        ObjectNode json = example("choose_product");
        json.put("language", "en");
        ((ObjectNode) json.get("product_choice").get("choices").get(0)).put("name", "x".repeat(200));

        assertThat(render(json).keyboard().rows().get(0).get(0).text()).hasSizeLessThanOrEqualTo(40);
    }

    @Test
    void theExamplesCarryTheStatusesTheRendererSwitchesOn() throws IOException {
        JsonNode saved = example("saved");
        assertThat(saved.get("status").asString()).isEqualTo("saved");
    }
}
