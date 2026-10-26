package org.calcount.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Telegram bot gateway: the only service that talks to Telegram. It receives updates (webhook, or long
 * polling under the {@code local} profile), answers commands through food-service, publishes meal
 * requests to Kafka and turns the worker's results into replies. It keeps no state, so it scales
 * horizontally; dialogue state lives in buttons and in the bot's own messages (see {@code BarcodeFlow}).
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class BotGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(BotGatewayApplication.class, args);
    }
}
