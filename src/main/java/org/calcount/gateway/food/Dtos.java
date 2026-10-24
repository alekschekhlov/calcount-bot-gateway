package org.calcount.gateway.food;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** The food-service responses the gateway reads. Unknown fields are ignored. */
public final class Dtos {

    private Dtos() {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record UserInfo(long id, String timezone, String language, String country, Integer dailyGoalKcal,
            boolean shareOff) {}

    /** The full mutable state of a user, as PUT /users/{id} wants it; a null country is derived from the zone. */
    public record UserUpdate(String timezone, String language, String country, Integer dailyGoalKcal, boolean shareOff) {

        public static UserUpdate of(UserInfo user) {
            return new UserUpdate(user.timezone(), user.language(), user.country(), user.dailyGoalKcal(),
                    user.shareOff());
        }

        public UserUpdate withTimezone(String zone) {
            return new UserUpdate(zone, language, null, dailyGoalKcal, shareOff);
        }

        public UserUpdate withLanguage(String lang) {
            return new UserUpdate(timezone, lang, country, dailyGoalKcal, shareOff);
        }

        public UserUpdate withCountry(String iso) {
            return new UserUpdate(timezone, language, iso, dailyGoalKcal, shareOff);
        }
    }

    public record IdentityRequest(String timezone, String language) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Totals(LocalDate date, int entries, BigDecimal kcal, BigDecimal protein, BigDecimal fat,
            BigDecimal carbs) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entry(long id, String displayName, BigDecimal grams, BigDecimal kcal, BigDecimal protein,
            BigDecimal fat, BigDecimal carbs, String source) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Day(LocalDate date, List<Entry> entries, Totals totals) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Change(Entry entry, Totals dayTotals) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record UsageRow(LocalDate date, String model, int requests, long inputTokens, long outputTokens,
            long cacheReadTokens, long cacheWriteTokens) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Per100g(BigDecimal kcal, BigDecimal protein, BigDecimal fat, BigDecimal carbs) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Food(long id, String name, String brand, Per100g per100g, BigDecimal servingG) {}

    public record EditRequest(long userId, BigDecimal grams) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ReplyStatus(boolean sent) {}
}
