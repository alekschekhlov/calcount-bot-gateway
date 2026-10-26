package org.calcount.gateway.kafka;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;
import tools.jackson.core.JacksonException;

/**
 * A reply that cannot be sent is retried with backoff (Telegram or food-service briefly down), then
 * dropped with an error and a metric: results have no dead letter topic, and the user can send the
 * message again. A result that cannot even be read is dropped at once.
 */
@Configuration
class KafkaConsumerConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConsumerConfig.class);

    /**
     * Error handler of the result listener: exponential backoff from 1 s, doubling, capped at 30 s, at
     * most 5 attempts. When retries run out the result is dropped and counted in
     * {@code gateway.replies{outcome=dropped}}. Unreadable payloads (JSON, illegal argument, number format)
     * are never retried, since retrying cannot fix them.
     */
    @Bean
    DefaultErrorHandler resultErrorHandler(MeterRegistry metrics) {
        var backOff = new ExponentialBackOff(1_000, 2.0);
        backOff.setMaxInterval(30_000);
        backOff.setMaxAttempts(5);
        var handler = new DefaultErrorHandler((record, failure) -> {
            metrics.counter("gateway.replies", "outcome", "dropped").increment();
            log.error("Dropped a result at {}-{}@{} after retries: {}", record.topic(), record.partition(),
                    record.offset(), failure.getMessage());
        }, backOff);
        handler.addNotRetryableExceptions(JacksonException.class, IllegalArgumentException.class,
                NumberFormatException.class);
        return handler;
    }
}
