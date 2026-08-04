package ai.backend.playground.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Урок 3.6 — надёжный инструмент.
 * Отличие от учебного варианта: таймауты, обработка ошибок, валидация входа
 * и осмысленное сообщение модели вместо исключения.
 */
@Component
public class ResilientWeatherTool {

    private static final Logger log = LoggerFactory.getLogger(ResilientWeatherTool.class);

    private final RestClient restClient;

    public ResilientWeatherTool() {
        // 1) ТАЙМАУТЫ: без них зависший внешний API держит поток и весь агентный цикл
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    @Tool(description = "Возвращает текущую погоду в указанном городе (латиницей)")
    public String getWeatherSafely(
            @ToolParam(description = "Название города латиницей, например Moscow") String city) {

        log.info(">>> TOOL getWeatherSafely(city={})", city);

        // 2) ВАЛИДАЦИЯ ВХОДА: модель может передать что угодно
        if (city == null || city.isBlank()) {
            return "Ошибка: город не указан. Уточни город у пользователя.";
        }
        if (city.length() > 60) {
            return "Ошибка: слишком длинное название города.";
        }

        try {
            String result = restClient.get()
                    .uri("https://wttr.in/{city}?format=3", city)
                    .retrieve()
                    .body(String.class);

            if (result == null || result.isBlank()) {
                return "Погода для города '" + city + "' не найдена.";
            }
            // 3) ОГРАНИЧЕНИЕ РАЗМЕРА: чужой ответ не должен раздувать контекст
            return result.length() > 300 ? result.substring(0, 300) : result;

        } catch (Exception e) {
            // 4) ОШИБКА → ВНЯТНОЕ СООБЩЕНИЕ МОДЕЛИ, а не проброс исключения.
            //    Так агент может продолжить работу или корректно извиниться.
            log.warn("Сбой инструмента погоды для города {}: {}", city, e.getMessage());
            return "Сервис погоды временно недоступен. Сообщи пользователю об этом и не выдумывай погоду.";
        }
    }
}
