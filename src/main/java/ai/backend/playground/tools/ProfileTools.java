package ai.backend.playground.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Урок 3.2 — инструмент для агента: профиль пользователя.
 * Агент сначала дёрнет его, узнает регион, и только потом сможет спросить погоду.
 */
@Component
public class ProfileTools {

    private static final Logger log = LoggerFactory.getLogger(ProfileTools.class);

    // Мок "базы пользователей". Разные регион/возраст/пол → разный совет.
    private static final Map<String, String> PROFILES = Map.of(
            "u1", "Регион: Moscow; Возраст: 28; Пол: мужской",
            "u2", "Регион: Dubai; Возраст: 65; Пол: женский",
            "u3", "Регион: Norilsk; Возраст: 8; Пол: мужской"
    );

    @Tool(description = "Возвращает профиль пользователя (регион, возраст, пол) по его ID")
    public String getUserProfile(
            @ToolParam(description = "ID пользователя, например u1") String userId) {
        log.info(">>> TOOL getUserProfile(userId={})", userId);   // видно шаг агента в логах
        return PROFILES.getOrDefault(userId, "Профиль не найден");
    }
}
