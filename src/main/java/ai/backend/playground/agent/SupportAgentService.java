package ai.backend.playground.agent;

import ai.backend.playground.tools.SupportTools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * ПРОЕКТ 2 — Агент поддержки.
 *
 * Гибрид workflow + агент (рекомендация Anthropic/Spring AI):
 *  - маршрут выбирает КОД (предсказуемо, дёшево, тестируемо);
 *  - внутри ветки ORDER работает агент с инструментами (гибко).
 *
 * Собрано из всего курса: классификация (1.3), инструменты (1.4), память (1.5),
 * учёт токенов (1.6), RAG с порогом и цитатами (2.2–2.6), маршрутизация (3.7).
 */
@Service
public class SupportAgentService {

    private static final Logger log = LoggerFactory.getLogger(SupportAgentService.class);

    public enum Route { KNOWLEDGE, ORDER, SMALLTALK }

    public record Classification(Route route, String reason) {}

    /** Полный, трассируемый ответ: видно маршрут, источники и стоимость. */
    public record AgentReply(
            Route route,
            String reason,
            String answer,
            List<String> sources,
            long totalTokens) {}

    private final ChatClient classifier;
    private final ChatClient answerClient;   // общий: RAG-контекст подставляем вручную
    private final ChatClient toolClient;
    private final ChatClient smallTalkClient;
    private final VectorStore vectorStore;
    private final SupportTools supportTools;

    public SupportAgentService(ChatClient.Builder builder,
                               ChatMemory chatMemory,
                               VectorStore vectorStore,
                               SupportTools supportTools) {
        this.vectorStore = vectorStore;
        this.supportTools = supportTools;

        // clone() на каждый клиент — иначе настройки протекают (урок 3.7)
        this.classifier = builder.clone().build();

        this.answerClient = builder.clone()
                .defaultSystem("""
                        Ты — ассистент поддержки. Отвечай ТОЛЬКО по предоставленным источникам.
                        Если ответа в них нет — честно скажи об этом и не выдумывай.
                        Ссылайся на номера источников в виде [1], [2]. Кратко, по-русски.
                        """)
                .build();

        this.toolClient = builder.clone()
                .defaultSystem("""
                        Ты — ассистент поддержки. Для данных о заказах и времени используй инструменты.
                        Не выдумывай статусы заказов. Кратко, по-русски.
                        """)
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();

        this.smallTalkClient = builder.clone()
                .defaultSystem("Ты — вежливый ассистент поддержки. Отвечай дружелюбно и кратко, по-русски.")
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }

    /**
     * ШАГ 1 отдельным публичным методом — чтобы его можно было прогонять
     * на golden dataset без полного пайплайна (design for testability).
     */
    public Classification classify(String message) {
        return classifier.prompt()
                .system("""
                        Определи тип обращения:
                        KNOWLEDGE — вопрос о правилах компании (гарантия, возврат, доставка, оплата,
                                    пароль, тарифы, ЧАСЫ РАБОТЫ и условия поддержки).
                        ORDER — вопрос о КОНКРЕТНОМ заказе (есть номер заказа) или о погоде.
                        SMALLTALK — приветствие, болтовня, вопросы не о компании.

                        Примеры:
                        "Сколько длится гарантия?" -> KNOWLEDGE
                        "Сколько длится ваша поддержка?" -> KNOWLEDGE
                        "Во сколько вы работаете?" -> KNOWLEDGE
                        "Статус заказа 123?" -> ORDER
                        "Какая погода в Москве?" -> ORDER
                        "Привет, как дела?" -> SMALLTALK
                        "Какая столица Франции?" -> SMALLTALK
                        """)
                .user(message)
                .options(ChatOptions.builder().temperature(0.0))
                .call()
                .entity(Classification.class);
    }

    public AgentReply handle(String message, String conversationId) {

        // ---- ШАГ 1: классификация (детерминированная) ----
        Classification c = classify(message);

        log.info(">>> AGENT route={} conversationId={} reason={}", c.route(), conversationId, c.reason());

        return switch (c.route()) {
            case KNOWLEDGE -> answerFromKnowledgeBase(message, c);
            case ORDER -> answerWithTools(message, conversationId, c);
            case SMALLTALK -> answerSmallTalk(message, conversationId, c);
        };
    }

    /** Ветка знаний: RAG с жёстким guard'ом и цитатами (уроки 2.4–2.6). */
    private AgentReply answerFromKnowledgeBase(String message, Classification c) {
        List<Document> docs = vectorStore.similaritySearch(
                SearchRequest.builder().query(message).similarityThreshold(0.5).topK(3).build());

        // ЖЁСТКИЙ GUARD: ничего не нашли — LLM даже не зовём
        if (docs.isEmpty()) {
            return new AgentReply(c.route(), c.reason(),
                    "В базе знаний нет информации по этому вопросу. Передаю обращение оператору.",
                    List.of(), 0);
        }

        String context = IntStream.range(0, docs.size())
                .mapToObj(i -> "[" + (i + 1) + "] " + docs.get(i).getText())
                .collect(Collectors.joining("\n"));

        ChatResponse response = answerClient.prompt()
                .user("Источники:\n" + context + "\n\nВопрос: " + message)
                .call()
                .chatResponse();

        return new AgentReply(c.route(), c.reason(),
                response.getResult().getOutput().getText(),
                docs.stream().map(Document::getText).toList(),
                tokensOf(response));
    }

    /** Ветка заказов: агент с инструментами + память диалога. */
    private AgentReply answerWithTools(String message, String conversationId, Classification c) {
        ChatResponse response = toolClient.prompt()
                .user(message)
                .tools(supportTools)
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                .call()
                .chatResponse();

        return new AgentReply(c.route(), c.reason(),
                response.getResult().getOutput().getText(), List.of(), tokensOf(response));
    }

    /** Ветка болтовни: простой чат с памятью. */
    private AgentReply answerSmallTalk(String message, String conversationId, Classification c) {
        ChatResponse response = smallTalkClient.prompt()
                .user(message)
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                .call()
                .chatResponse();

        return new AgentReply(c.route(), c.reason(),
                response.getResult().getOutput().getText(), List.of(), tokensOf(response));
    }

    private long tokensOf(ChatResponse response) {
        try {
            return response.getMetadata().getUsage().getTotalTokens();
        } catch (Exception e) {
            return 0;
        }
    }
}
