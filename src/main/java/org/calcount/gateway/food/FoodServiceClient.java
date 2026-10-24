package org.calcount.gateway.food;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.calcount.gateway.GatewayProperties;
import org.calcount.gateway.food.Dtos.Change;
import org.calcount.gateway.food.Dtos.Day;
import org.calcount.gateway.food.Dtos.EditRequest;
import org.calcount.gateway.food.Dtos.Food;
import org.calcount.gateway.food.Dtos.IdentityRequest;
import org.calcount.gateway.food.Dtos.ReplyStatus;
import org.calcount.gateway.food.Dtos.Totals;
import org.calcount.gateway.food.Dtos.UsageRow;
import org.calcount.gateway.food.Dtos.UserInfo;
import org.calcount.gateway.food.Dtos.UserUpdate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * How the gateway reaches food-service: users, statistics, entry corrections and reply marks. Every POST
 * and PATCH carries an Idempotency-Key; PUT and DELETE are idempotent by method.
 */
@Component
public class FoodServiceClient {

    private static final String KEY = "Idempotency-Key";

    private final RestClient client;

    FoodServiceClient(GatewayProperties properties) {
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.client = RestClient.builder().baseUrl(properties.foodService().baseUrl()).requestFactory(factory).build();
    }

    /** Get or create the user behind a client account; the language only applies when it is created. */
    public UserInfo resolveIdentity(String provider, String externalId, String language) {
        return call(() -> client.put().uri("/identities/{provider}/{id}", provider, externalId)
                .body(new IdentityRequest(null, language)).retrieve().body(UserInfo.class));
    }

    public UserInfo updateUser(long userId, UserUpdate update) {
        return call(() -> client.put().uri("/users/{id}", userId).body(update).retrieve().body(UserInfo.class));
    }

    public Day day(long userId) {
        return call(() -> client.get().uri("/stats/day?userId={u}", userId).retrieve().body(Day.class));
    }

    public List<Totals> range(long userId, LocalDate from, LocalDate to) {
        return call(() -> client.get().uri("/stats/range?userId={u}&from={f}&to={t}", userId, from, to)
                .retrieve().body(new ParameterizedTypeReference<List<Totals>>() {}));
    }

    public List<UsageRow> usage(long userId, LocalDate from, LocalDate to) {
        return call(() -> client.get().uri("/users/{u}/usage?from={f}&to={t}", userId, from, to)
                .retrieve().body(new ParameterizedTypeReference<List<UsageRow>>() {}));
    }

    public void deleteEntry(long entryId, long userId) {
        call(() -> client.delete().uri("/entries/{id}?userId={u}", entryId, userId).retrieve().toBodilessEntity());
    }

    /** Deletes the last entry once per key: a redelivered /undo message undoes nothing more. */
    public Change undo(long userId, String idempotencyKey) {
        return call(() -> client.post().uri("/entries/undo?userId={u}", userId).header(KEY, idempotencyKey)
                .retrieve().body(Change.class));
    }

    public Change edit(long entryId, long userId, BigDecimal grams, String idempotencyKey) {
        return call(() -> client.patch().uri("/entries/{id}", entryId).header(KEY, idempotencyKey)
                .body(new EditRequest(userId, grams)).retrieve().body(Change.class));
    }

    /** Empty when the food is gone or not visible to the user. */
    public Optional<Food> food(long foodId, long userId, String lang) {
        try {
            return Optional.ofNullable(call(() -> client.get()
                    .uri("/foods/{id}?userId={u}&lang={l}", foodId, userId, lang).retrieve().body(Food.class)));
        } catch (FoodServiceRejectedException e) {
            if (e.isNotFound()) {
                return Optional.empty();
            }
            throw e;
        }
    }

    public boolean replySent(UUID requestId) {
        ReplyStatus status = call(() -> client.get().uri("/replies/{id}", requestId).retrieve().body(ReplyStatus.class));
        return status != null && status.sent();
    }

    public void markReplySent(UUID requestId) {
        call(() -> client.put().uri("/replies/{id}", requestId).retrieve().toBodilessEntity());
    }

    private static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (ResourceAccessException | HttpServerErrorException e) {
            throw new FoodServiceUnavailableException("food-service did not answer: " + e.getMessage(), e);
        } catch (HttpClientErrorException e) {
            int status = e.getStatusCode().value();
            if (status == 409 || status == 429 || status == 408) {
                throw new FoodServiceUnavailableException("food-service asked to retry: " + status, e);
            }
            throw new FoodServiceRejectedException(status, "food-service rejected the request: " + status, e);
        }
    }
}
