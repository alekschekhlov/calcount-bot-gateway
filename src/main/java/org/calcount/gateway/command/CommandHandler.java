package org.calcount.gateway.command;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.calcount.gateway.barcode.WeightText;
import org.calcount.gateway.food.Dtos.Change;
import org.calcount.gateway.food.Dtos.Day;
import org.calcount.gateway.food.Dtos.Entry;
import org.calcount.gateway.food.Dtos.Totals;
import org.calcount.gateway.food.Dtos.UsageRow;
import org.calcount.gateway.food.Dtos.UserInfo;
import org.calcount.gateway.food.Dtos.UserUpdate;
import org.calcount.gateway.food.FoodServiceClient;
import org.calcount.gateway.food.FoodServiceRejectedException;
import org.calcount.gateway.render.Fmt;
import org.calcount.gateway.render.Messages;
import org.calcount.gateway.telegram.Ctx;
import org.calcount.gateway.telegram.Responder;
import org.springframework.stereotype.Component;

/**
 * Commands are answered at once, through food-service, without Kafka and without Claude.
 * PUT and DELETE are idempotent by method; /undo and /edit carry the message as their Idempotency-Key.
 *
 * <p>Commands: /start /help /tz /lang /country /today /stats /usage /del /undo /edit. The recipe,
 * override, admin and sharing commands answer "not available yet" until those flows exist.
 */
@Component
public class CommandHandler {

    private static final Set<String> LANGUAGES = Set.of("ru", "es", "en");
    private static final int DEFAULT_DAYS = 7;
    private static final int MAX_DAYS = 31;

    private final FoodServiceClient food;
    private final Responder responder;
    private final Messages messages;

    CommandHandler(FoodServiceClient food, Responder responder, Messages messages) {
        this.food = food;
        this.responder = responder;
        this.messages = messages;
    }

    /**
     * Runs one command. A {@code @botname} suffix is dropped and the name is case-insensitive; arguments
     * are the rest of the line. Bad arguments are answered with the usage text. A 404 from food-service
     * on /undo or /edit is answered as "nothing to undo" or "not found".
     *
     * @param ctx  who wrote and where
     * @param text the whole message, starting with "/"
     * @throws org.calcount.gateway.food.FoodServiceRejectedException for a rejection that is not a
     *         not-found of /undo or /edit
     * @throws org.calcount.gateway.food.FoodServiceUnavailableException if food-service is down
     */
    public void handle(Ctx ctx, String text) {
        String[] parts = text.trim().split("\\s+", 2);
        String command = parts[0].substring(1).toLowerCase(Locale.ROOT);
        int at = command.indexOf('@');
        if (at >= 0) {
            command = command.substring(0, at);
        }
        String args = parts.length > 1 ? parts[1].trim() : "";
        switch (command) {
            case "start" -> responder.reply(ctx, "start", ctx.user().timezone());
            case "help" -> responder.reply(ctx, "help");
            case "tz" -> timeZone(ctx, args);
            case "lang" -> language(ctx, args);
            case "country" -> country(ctx, args);
            case "today" -> today(ctx);
            case "stats" -> stats(ctx, args);
            case "usage" -> usage(ctx);
            case "del" -> delete(ctx, args);
            case "undo" -> undo(ctx);
            case "edit" -> edit(ctx, args);
            // Needs flows that are not built yet (recipes, label photos, admin, sharing with Open Food Facts).
            case "recipe", "recipes", "recipe_show", "recipe_weight", "recipe_pieces", "recipe_del", "override",
                    "admin_resolve", "share_off" -> responder.reply(ctx, "unsupported");
            default -> responder.reply(ctx, "unknown.command");
        }
    }

    private void timeZone(Ctx ctx, String zone) {
        if (zone.isEmpty()) {
            responder.reply(ctx, "tz.usage");
            return;
        }
        try {
            // A null country makes food-service derive it from the zone (never from the Telegram language).
            UserInfo updated = food.updateUser(ctx.user().id(), UserUpdate.of(ctx.user()).withTimezone(zone));
            responder.reply(ctx, "tz.ok", updated.timezone(), updated.country() == null ? "-" : updated.country());
        } catch (FoodServiceRejectedException e) {
            responder.reply(ctx, "tz.invalid", zone);
        }
    }

    private void language(Ctx ctx, String lang) {
        String code = lang.toLowerCase(Locale.ROOT);
        if (!LANGUAGES.contains(code)) {
            responder.reply(ctx, "lang.usage");
            return;
        }
        UserInfo updated = food.updateUser(ctx.user().id(), UserUpdate.of(ctx.user()).withLanguage(code));
        // The confirmation is already in the new language.
        responder.replyText(ctx, messages.get(updated.language(), "lang.ok"));
    }

    /** /country XX: two letters, upper-cased. */
    private void country(Ctx ctx, String iso) {
        String code = iso.toUpperCase(Locale.ROOT);
        if (iso.isEmpty()) {
            responder.reply(ctx, "country.usage");
            return;
        }
        if (!code.matches("^[A-Z]{2}$")) {
            responder.reply(ctx, "country.invalid");
            return;
        }
        UserInfo updated = food.updateUser(ctx.user().id(), UserUpdate.of(ctx.user()).withCountry(code));
        responder.reply(ctx, "country.ok", updated.country());
    }

    private void today(Ctx ctx) {
        Day day = food.day(ctx.user().id());
        if (day.entries().isEmpty()) {
            responder.reply(ctx, "today.empty");
            return;
        }
        StringBuilder text = new StringBuilder(messages.get(ctx.lang(), "today.title", day.date())).append('\n');
        for (Entry e : day.entries()) {
            text.append(messages.get(ctx.lang(), "today.entry", e.id(), e.displayName(), Fmt.grams(e.grams()),
                    Fmt.whole(e.kcal()), Fmt.one(e.protein()), Fmt.one(e.fat()), Fmt.one(e.carbs()))).append('\n');
        }
        Totals t = day.totals();
        text.append('\n').append(messages.get(ctx.lang(), "today.total", Fmt.whole(t.kcal()), Fmt.whole(t.protein()),
                Fmt.whole(t.fat()), Fmt.whole(t.carbs()), t.entries()));
        Integer goal = ctx.user().dailyGoalKcal();
        if (goal != null) {
            long left = goal - t.kcal().setScale(0, java.math.RoundingMode.HALF_UP).longValue();
            text.append('\n').append(messages.get(ctx.lang(), "today.goal", goal, left));
        }
        responder.replyText(ctx, text.toString());
    }

    /** /stats N: daily totals of the last N days (default 7, at most 31) in the user's time zone. */
    private void stats(Ctx ctx, String args) {
        int days = DEFAULT_DAYS;
        if (!args.isEmpty()) {
            try {
                days = Integer.parseInt(args);
            } catch (NumberFormatException e) {
                responder.reply(ctx, "stats.usage");
                return;
            }
            if (days < 1) {
                responder.reply(ctx, "stats.usage");
                return;
            }
            days = Math.min(days, MAX_DAYS);
        }
        LocalDate today = LocalDate.now(ZoneId.of(ctx.user().timezone()));
        List<Totals> range = food.range(ctx.user().id(), today.minusDays(days - 1L), today);
        StringBuilder text = new StringBuilder(messages.get(ctx.lang(), "stats.title", days));
        for (Totals t : range) {
            text.append('\n').append(messages.get(ctx.lang(), "stats.line", t.date(), Fmt.whole(t.kcal()),
                    Fmt.whole(t.protein()), Fmt.whole(t.fat()), Fmt.whole(t.carbs()), t.entries()));
        }
        responder.replyText(ctx, text.toString());
    }

    /** /usage: Claude requests and tokens today and this month (in the user's time zone). */
    private void usage(Ctx ctx) {
        LocalDate today = LocalDate.now(ZoneId.of(ctx.user().timezone()));
        List<UsageRow> rows = food.usage(ctx.user().id(), today.withDayOfMonth(1), today);
        long[] day = new long[3];
        long[] month = new long[3];
        for (UsageRow row : rows) {
            add(month, row);
            if (row.date().equals(today)) {
                add(day, row);
            }
        }
        responder.replyText(ctx, messages.get(ctx.lang(), "usage.title") + "\n"
                + messages.get(ctx.lang(), "usage.today", day[0], day[1], day[2]) + "\n"
                + messages.get(ctx.lang(), "usage.month", month[0], month[1], month[2]));
    }

    private static void add(long[] sum, UsageRow row) {
        sum[0] += row.requests();
        sum[1] += row.inputTokens();
        sum[2] += row.outputTokens();
    }

    private void delete(Ctx ctx, String args) {
        Long id = parseId(args);
        if (id == null) {
            responder.reply(ctx, "del.usage");
            return;
        }
        food.deleteEntry(id, ctx.user().id());
        responder.reply(ctx, "del.ok", id);
    }

    private void undo(Ctx ctx) {
        try {
            Change change = food.undo(ctx.user().id(), key(ctx));
            responder.reply(ctx, "undo.ok", change.entry().id(), change.entry().displayName());
        } catch (FoodServiceRejectedException e) {
            if (!e.isNotFound()) {
                throw e;
            }
            responder.reply(ctx, "undo.none");
        }
    }

    /** /edit id grams: the weight is read as in a typed reply ("180", "180 g"). */
    private void edit(Ctx ctx, String args) {
        String[] parts = args.split("\\s+", 2);
        Long id = parseId(parts[0]);
        String weight = parts.length == 2 ? parts[1] : "";
        if (id == null || weight.isBlank()) {
            responder.reply(ctx, "edit.usage");
            return;
        }
        // The same reading as a typed reply to the weight prompt: "180", "180 g", "87,5 г".
        BigDecimal grams = WeightText.parse(weight);
        if (grams == null) {
            responder.reply(ctx, weight.matches("^\\d.*") ? "edit.invalid" : "edit.usage");
            return;
        }
        try {
            Change change = food.edit(id, ctx.user().id(), grams, key(ctx));
            responder.reply(ctx, "edit.ok", id, Fmt.grams(change.entry().grams()), Fmt.whole(change.entry().kcal()));
        } catch (FoodServiceRejectedException e) {
            if (!e.isNotFound()) {
                throw e;
            }
            responder.reply(ctx, "edit.notfound", id);
        }
    }

    /** The message is the idempotency key: a redelivered /undo or /edit changes nothing twice. */
    private static String key(Ctx ctx) {
        return "telegram:" + ctx.chatId() + ":" + ctx.messageId();
    }

    private static Long parseId(String text) {
        try {
            long id = Long.parseLong(text.replaceFirst("^#", ""));
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
