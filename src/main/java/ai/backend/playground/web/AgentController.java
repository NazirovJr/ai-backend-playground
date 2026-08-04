package ai.backend.playground.web;

import ai.backend.playground.tools.ProfileTools;
import ai.backend.playground.tools.SupportTools;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Урок 3.2 — агент-стилист.
 * Цель задаётся в системном промпте, а КАК её достичь (какие инструменты и
 * в каком порядке звать) решает сама модель — это и есть агентный цикл.
 */
@RestController
@RequestMapping("/agent")
public class AgentController {

    private final ChatClient chatClient;
    private final ProfileTools profileTools;
    private final SupportTools supportTools;

    public AgentController(ChatClient.Builder builder,
                           ProfileTools profileTools,
                           SupportTools supportTools) {
        this.profileTools = profileTools;
        this.supportTools = supportTools;
        this.chatClient = builder
                .defaultSystem("""
                        Ты — ассистент по стилю. Твоя цель — посоветовать, что надеть сегодня.
                        Действуй пошагово, используя ТОЛЬКО доступные инструменты:
                        1. По ID пользователя узнай его профиль (регион, возраст, пол).
                        2. По региону из профиля узнай текущую погоду.
                        3. С учётом погоды, возраста и пола дай конкретный совет по одежде.
                        Никогда не выдумывай погоду или профиль — бери их только из инструментов.
                        Отвечай кратко, по-русски.
                        """)
                .build();
    }

    @GetMapping("/wear")
    public String wear(@RequestParam String userId) {
        // Даём агенту ДВА инструмента. Порядок вызовов он выберет сам.
        return chatClient.prompt()
                .user("Что мне надеть сегодня? Мой ID: " + userId)
                .tools(profileTools, supportTools)
                .call()
                .content();
    }
}
