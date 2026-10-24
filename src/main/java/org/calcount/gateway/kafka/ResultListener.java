package org.calcount.gateway.kafka;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.calcount.messages.MealResult;
import org.calcount.messages.Topics;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads meals.results.v1 (consumer group bot-gateway). Any replica can answer: sending through the Bot API
 * does not depend on which pod received the request.
 */
@Component
class ResultListener {

    private final ResultSender sender;
    private final JsonMapper mapper;

    ResultListener(ResultSender sender, JsonMapper mapper) {
        this.sender = sender;
        this.mapper = mapper;
    }

    @KafkaListener(topics = Topics.MEALS_RESULTS, groupId = "bot-gateway")
    void onResult(ConsumerRecord<String, String> record) {
        MealResult result = mapper.readValue(record.value(), MealResult.class);
        MDC.put("request_id", String.valueOf(result.requestId()));
        try {
            sender.send(result);
        } finally {
            MDC.clear();
        }
    }
}
