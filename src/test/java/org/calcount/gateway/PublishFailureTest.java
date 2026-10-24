package org.calcount.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.calcount.gateway.kafka.PublishFailedException;
import org.calcount.gateway.kafka.RequestPublisher;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class PublishFailureTest extends GatewayTestBase {

    @MockitoBean
    RequestPublisher publisher;

    @Test
    void whenKafkaDoesNotAcknowledgeTelegramIsToldToDeliverTheUpdateAgain() {
        Mockito.doThrow(new PublishFailedException("Kafka did not acknowledge", null)).when(publisher).publish(Mockito.any());

        assertThat(webhook(Updates.text(1, "banana"))).as("500 makes Telegram retry").isEqualTo(500);
    }

    @Test
    void aCallbackIsRetriedTheSameWay() {
        Mockito.doThrow(new PublishFailedException("Kafka did not acknowledge", null)).when(publisher).publish(Mockito.any());

        assertThat(webhook(Updates.callback(2, "bw:77:125"))).isEqualTo(500);
    }

    @Test
    void whenKafkaIsFineTheSameUpdateIsAccepted() {
        assertThat(webhook(Updates.text(3, "banana"))).isEqualTo(200);
        Mockito.verify(publisher).publish(Mockito.any());
    }
}
