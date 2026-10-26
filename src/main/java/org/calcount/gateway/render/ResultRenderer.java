package org.calcount.gateway.render;

import java.util.ArrayList;
import java.util.List;
import org.calcount.gateway.telegram.Keyboard;
import org.calcount.gateway.telegram.Keyboard.Button;
import org.calcount.messages.Choice;
import org.calcount.messages.DayTotals;
import org.calcount.messages.FoodKind;
import org.calcount.messages.ItemStatus;
import org.calcount.messages.MealResult;
import org.calcount.messages.NotFoundReason;
import org.calcount.messages.ProductChoice;
import org.calcount.messages.ResultItem;
import org.calcount.messages.Source;
import org.calcount.messages.Verification;
import org.springframework.stereotype.Component;

/**
 * Turns a meals.results.v1 message (codes only) into text in the user's language. Items from an
 * estimate, or from a label that is not confirmed, are marked with an approximation sign.
 */
@Component
public class ResultRenderer {

    private static final String APPROX = "≈ ";
    private static final int BUTTON_TEXT_MAX = 40;

    private final Messages messages;

    ResultRenderer(Messages messages) {
        this.messages = messages;
    }

    /**
     * Renders by {@code status}: saved and partial list the items and day totals; failed maps the error
     * code to a message; choose_product and label_saved list the products with one button each
     * ({@code bp:<food_id>}, plus {@code ba:<barcode>} "Not this product"); needs_label_photo asks for a
     * label photo with ForceReply. Any other status is "unsupported" (recipe_draft) or a generic error.
     *
     * @param result the result; its {@code language} picks the language
     * @return text, optional buttons and the ForceReply flag
     */
    public Rendered render(MealResult result) {
        String lang = result.language();
        return switch (result.status()) {
            case SAVED, PARTIAL -> Rendered.text(saved(lang, result));
            case FAILED -> Rendered.text(failed(lang, result));
            case CHOOSE_PRODUCT -> choose(lang, result.productChoice(), null);
            case LABEL_SAVED -> choose(lang, result.productChoice(),
                    messages.get(lang, "label.saved", result.label() == null ? "" : result.label().productName()));
            case NEEDS_LABEL_PHOTO -> new Rendered(
                    messages.get(lang, "label.prompt", result.labelRequest().barcode()), null, true);
            default -> Rendered.text(messages.get(lang, result.status().wire().equals("recipe_draft")
                    ? "unsupported" : "generic.error"));
        };
    }

    /** One line per item (an entry, or "not found"), a hint about /edit for the first assumed weight, then the day totals. */
    private String saved(String lang, MealResult result) {
        StringBuilder text = new StringBuilder(messages.get(lang, "saved.title"));
        Long firstAssumed = null;
        for (ResultItem item : result.items()) {
            text.append('\n');
            if (item.status() == ItemStatus.NOT_FOUND) {
                String key = item.notFoundReason() == NotFoundReason.ESTIMATE_REJECTED ? "saved.rejected" : "saved.notfound";
                text.append(messages.get(lang, key, item.rawText() != null ? item.rawText() : item.name()));
                continue;
            }
            if (item.assumedGrams() && firstAssumed == null) {
                firstAssumed = item.entryId();
            }
            text.append(messages.get(lang, "saved.line", item.entryId(), label(lang, item), Fmt.grams(item.grams()),
                    item.assumedGrams() ? "*" : "", Fmt.whole(item.kcal()), Fmt.one(item.protein()),
                    Fmt.one(item.fat()), Fmt.one(item.carbs()), note(lang, item.verification())));
        }
        if (firstAssumed != null) {
            text.append('\n').append(messages.get(lang, "saved.assumed", firstAssumed));
        }
        DayTotals totals = result.dayTotals();
        if (totals != null) {
            text.append("\n\n").append(messages.get(lang, "saved.today", Fmt.whole(totals.kcal()),
                    Fmt.whole(totals.protein()), Fmt.whole(totals.fat()), Fmt.whole(totals.carbs()), totals.entries()));
        }
        return text.toString();
    }

    /** "≈ " for an estimate or an unconfirmed label, "(your recipe)" for a personal recipe. */
    private String label(String lang, ResultItem item) {
        boolean approximate = item.source() == Source.LLM_ESTIMATE || item.verification() == Verification.UNVERIFIED
                || item.verification() == Verification.DISPUTED;
        return (approximate ? APPROX : "") + item.name()
                + (item.kind() == FoodKind.RECIPE ? " " + messages.get(lang, "saved.recipe") : "");
    }

    private String note(String lang, Verification verification) {
        if (verification == Verification.UNVERIFIED) {
            return " " + messages.get(lang, "saved.unverified");
        }
        return verification == Verification.DISPUTED ? " " + messages.get(lang, "saved.disputed") : "";
    }

    private String failed(String lang, MealResult result) {
        String code = result.error() == null ? "internal" : result.error().code().wire();
        return messages.get(lang, "error." + ("unknown".equals(code) ? "internal" : code));
    }

    /**
     * The product(s) found for a barcode, one button each ({@code bp:<food_id>}, name clipped to 40
     * characters because the button is narrow) and a last "Not this product" button
     * ({@code ba:<barcode>}); nothing is logged until a weight is picked.
     */
    private Rendered choose(String lang, ProductChoice choice, String intro) {
        StringBuilder text = new StringBuilder();
        if (intro != null) {
            text.append(intro).append("\n\n");
        }
        text.append(messages.get(lang, "choose.title", choice.barcode()));
        List<List<Button>> rows = new ArrayList<>();
        int number = 1;
        for (Choice product : choice.choices()) {
            String name = product.brand() == null ? product.name() : product.name() + " (" + product.brand() + ")";
            boolean approximate = product.verification() == Verification.UNVERIFIED
                    || product.verification() == Verification.DISPUTED;
            String serving = product.servingG() == null ? ""
                    : messages.get(lang, "choose.serving", Fmt.grams(product.servingG()));
            text.append('\n').append(messages.get(lang, "choose.line", number, name,
                    Fmt.whole(product.per100g().kcal()), Fmt.one(product.per100g().protein()),
                    Fmt.one(product.per100g().fat()), Fmt.one(product.per100g().carbs()), serving,
                    approximate ? "\n   " + messages.get(lang, "choose.unverified") : ""));
            rows.add(List.of(new Button(clip(number + ". " + product.name()), "bp:" + product.foodId())));
            number++;
        }
        text.append("\n\n").append(messages.get(lang, "choose.pick"));
        rows.add(List.of(new Button(messages.get(lang, "choose.notthis"), "ba:" + choice.barcode())));
        return new Rendered(text.toString(), new Keyboard(rows), false);
    }

    private static String clip(String text) {
        return text.length() <= BUTTON_TEXT_MAX ? text : text.substring(0, BUTTON_TEXT_MAX - 1) + "…";
    }
}
