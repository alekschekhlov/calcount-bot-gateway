package org.calcount.gateway.render;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.calcount.gateway.KafkaTestConfig;
import org.calcount.gateway.TestTopicsConfig;
import org.calcount.gateway.WireMockConfig;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = WebEnvironment.NONE)
@Import({KafkaTestConfig.class, WireMockConfig.class, TestTopicsConfig.class})
@ActiveProfiles("test")
class MessagesTest {

    @Autowired
    Messages messages;

    @Test
    void numbersAreNeverGroupedByLocale() {
        assertThat(messages.get("en", "del.ok", 9812L)).isEqualTo("Deleted #9812.");
        assertThat(messages.get("ru", "del.ok", 1234567L)).isEqualTo("Запись #1234567 удалена.");
        assertThat(messages.get("es", "usage.today", 12345, 1500000L, 20000)).contains("12345").contains("1500000");
    }

    @Test
    void decimalsKeepTheirPlainForm() {
        assertThat(messages.get("en", "edit.ok", 5L, new BigDecimal("87.5"), "114")).isEqualTo("#5 is now 87.5 g - 114 kcal.");
    }

    @Test
    void everyLanguageHasTheSameKeys() {
        for (String key : new String[] {"help", "start", "today.entry", "saved.line", "choose.line", "weight.prompt", "weight.other", "weight.ask",
                "error.validation_failed", "label.prompt", "unsupported"}) {
            for (String lang : new String[] {"en", "ru", "es"}) {
                assertThat(messages.get(lang, key, "a", "b", "c", "d", "e", "f", "g", "h", "i")).as(lang + "/" + key)
                        .isNotBlank().doesNotContain("??");
            }
        }
    }

    @Test
    void anUnknownLanguageFallsBackToEnglish() {
        assertThat(messages.get("fr", "undo.none")).isEqualTo("There is nothing to undo.");
        assertThat(messages.get(null, "undo.none")).isEqualTo("There is nothing to undo.");
    }
}
