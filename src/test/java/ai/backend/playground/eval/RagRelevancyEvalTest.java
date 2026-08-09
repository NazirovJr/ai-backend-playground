package ai.backend.playground.eval;

import ai.backend.playground.agent.SupportAgentService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.evaluation.RelevancyEvaluator;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.ai.evaluation.EvaluationResponse;
import org.springframework.ai.content.Content;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Урок 3.9 — EVAL: LLM-as-a-judge.
 *
 * Здесь качество ответа оценивает вторая модель-«судья»:
 * соответствует ли ответ вопросу и найденному контексту.
 * Так проверяют то, что нельзя сравнить со строкой-эталоном.
 */
@SpringBootTest
class RagRelevancyEvalTest {

    @Autowired
    private SupportAgentService agent;

    @Autowired
    private ChatClient.Builder chatClientBuilder;

    private static final List<String> QUESTIONS = List.of(
            "Сколько длится гарантия на технику?",
            "За сколько дней приходит доставка?",
            "Как восстановить доступ, если забыл пароль?"
    );

    @Test
    void ragAnswersAreRelevant() {
        // clone() — чтобы судья не унаследовал настройки других клиентов (урок 3.7)
        RelevancyEvaluator judge = new RelevancyEvaluator(chatClientBuilder.clone());

        int passed = 0;
        for (String question : QUESTIONS) {
            SupportAgentService.AgentReply reply = agent.handle(question, "eval");

            // Источники, на которых построен ответ, — это и есть контекст для судьи
            List<Document> context = reply.sources().stream()
                    .map(Document::new)
                    .toList();

            EvaluationResponse verdict = judge.evaluate(
                    new EvaluationRequest(question, context, reply.answer()));

            System.out.printf("%s | %s%n   Q: %s%n   A: %s%n",
                    verdict.isPass() ? "✅ PASS" : "❌ FAIL", reply.route(), question, reply.answer());

            if (verdict.isPass()) {
                passed++;
            }
        }

        double rate = (double) passed / QUESTIONS.size();
        System.out.printf("%n=== RAG RELEVANCY ===%nРелевантных ответов: %.0f%% (%d/%d)%n",
                rate * 100, passed, QUESTIONS.size());

        assertTrue(rate >= 0.66, "Слишком много нерелевантных ответов: %.0f%%".formatted(rate * 100));
    }
}
