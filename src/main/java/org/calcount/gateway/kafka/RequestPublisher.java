package org.calcount.gateway.kafka;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.calcount.messages.Headers;
import org.calcount.messages.MealRequest;
import org.calcount.messages.Topics;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publishes meals.requests.v1 and waits for the broker's acknowledgement (acks=all, idempotent producer).
 * The key is the internal user id, so all messages of one user stay in order. Because request_id is
 * deterministic, a redelivered Telegram update produces the same request and no duplicate effect.
 */
@Component
public class RequestPublisher {

    private static final long TIMEOUT_SECONDS = 10;

    private final KafkaTemplate<String, String> template;
    private final JsonMapper mapper;

    RequestPublisher(KafkaTemplate<String, String> template, JsonMapper mapper) {
        this.template = template;
        this.mapper = mapper;
    }

    /**
     * Sends the request to {@code meals.requests.v1} with the {@code request_id} and schema-version headers,
     * and blocks up to 10 seconds for the broker's acknowledgement.
     *
     * @param request the request; its user id is the record key
     * @throws PublishFailedException if the broker did not acknowledge in time, the send failed, or the
     *                                thread was interrupted (interrupt flag is restored)
     */
    public void publish(MealRequest request) {
        var record = new ProducerRecord<>(Topics.MEALS_REQUESTS, String.valueOf(request.user().id()),
                mapper.writeValueAsString(request));
        record.headers().add(Headers.REQUEST_ID, request.requestId().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add(Headers.SCHEMA_VERSION, String.valueOf(request.schemaVersion()).getBytes(StandardCharsets.UTF_8));
        try {
            template.send(record).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PublishFailedException("Interrupted while publishing " + request.requestId(), e);
        } catch (ExecutionException | TimeoutException e) {
            throw new PublishFailedException("Kafka did not acknowledge " + request.requestId(), e);
        }
    }
}
