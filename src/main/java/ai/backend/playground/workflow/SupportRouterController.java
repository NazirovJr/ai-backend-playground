package ai.backend.playground.workflow;

import ai.backend.playground.tools.SupportTools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Урок 3.7 — WORKFLOW (не агент!).
 *
 * Разница принципиальная:
 *  - Агент (3.2): модель САМА решает, что делать и в каком порядке.
 *  - Workflow (здесь): маршрут задан КОДОМ. LLM используется только как
 *    классификатор на одном шаге, дальше решает switch.
 *
 * По гайду Spring AI / Anthropic: для задач с известными категориями
 * workflow даёт предсказуемость и воспроизводимость, которых нет у агента.
 */
@RestController
@RequestMapping("/workflow")
public class SupportRouterController {

    private static final Logger log = LoggerFactory.getLogger(SupportRouterController.class);

    /** Возможные ветки обработки — фиксированы заранее, как в BPMN-схеме. */
    public enum Route { KNOWLEDGE, ORDER, SMALLTALK }

    /** Результат шага классификации (record — гарантированный structured output). */
    public record Classification(Route route, String reason) {}

    /** Итог: видно и маршрут, и ответ — это и есть трассируемость процесса. */
    public record RoutedAnswer(Route route, String reason, String answer) {}

    private final ChatClient classifier;   // шаг 1: только классификация
    private final ChatClient ragClient;    // ветка KNOWLEDGE
    private final ChatClient toolClient;   // ветка ORDER
    private final ChatClient chatClientPlain; // ветка SMALLTALK
    private final SupportTools supportTools;

    public SupportRouterController(ChatClient.Builder builder,
                                   VectorStore vectorStore,
                                   SupportTools supportTools) {
        this.supportTools = supportTools;

        // ВАЖНО: ChatClient.Builder — МУТАБЕЛЬНЫЙ. Без clone() настройки одного
        // клиента протекают в следующие (у нас RAG-advisor утёк в SMALLTALK).
        // Официальная рекомендация Spring AI: clone() на каждый клиент.
        this.classifier = builder.clone().build();

        this.ragClient = builder.clone()
                .defaultSystem("""
                        Ты — ассистент поддержки. Отвечай ТОЛЬКО по предоставленному контексту.
                        Если ответа нет — так и скажи. Кратко, по-русски.
                        """)
                .defaultAdvisors(QuestionAnswerAdvisor.builder(vectorStore)
                        .searchRequest(SearchRequest.builder()
                                .similarityThreshold(0.5)
                                .topK(3)
                                .build())
                        .build())
                .build();

        this.toolClient = builder.clone()
                .defaultSystem("Ты — ассистент поддержки. Используй инструменты для данных о заказах. Кратко, по-русски.")
                .build();

        this.chatClientPlain = builder.clone()
                .defaultSystem("Ты — вежливый ассистент поддержки. Отвечай дружелюбно и кратко, по-русски.")
                .build();
    }

    @GetMapping("/support")
    public RoutedAnswer support(@RequestParam String message) {

        // ---- ШАГ 1: классификация (LLM как «шлюз решения» в терминах BPMN) ----
        Classification c = classifier.prompt()
                .system("""
                        Определи тип обращения:
                        KNOWLEDGE — вопрос о правилах компании (гарантия, возврат, доставка, оплата, пароль).
                        ORDER — вопрос о конкретном заказе или текущем времени работы.
                        SMALLTALK — приветствие, болтовня, всё остальное.
                        Укажи маршрут и краткую причину.
                        """)
                .user(message)
                .options(ChatOptions.builder().temperature(0.0))  // детерминированно
                .call()
                .entity(Classification.class);

        log.info(">>> WORKFLOW route={} reason={}", c.route(), c.reason());

        // ---- ШАГ 2: маршрутизация решается КОДОМ, а не моделью ----
        String answer = switch (c.route()) {
            case KNOWLEDGE -> ragClient.prompt().user(message).call().content();
            case ORDER -> toolClient.prompt().user(message).tools(supportTools).call().content();
            case SMALLTALK -> chatClientPlain.prompt().user(message).call().content();
        };

        return new RoutedAnswer(c.route(), c.reason(), answer);
    }
}
