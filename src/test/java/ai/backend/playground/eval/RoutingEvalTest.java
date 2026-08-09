package ai.backend.playground.eval;

import ai.backend.playground.agent.SupportAgentService;
import ai.backend.playground.agent.SupportAgentService.Route;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Урок 3.9 — EVAL: golden dataset для маршрутизации.
 *
 * Это регрессионный тест КАЧЕСТВА, а не кода. Он отвечает на вопрос,
 * который нельзя проверить обычным unit-тестом:
 * «после правки промпта система стала лучше или хуже?»
 *
 * Требует запущенных Ollama и PostgreSQL (интеграционный тест).
 */
@SpringBootTest
class RoutingEvalTest {

    /** Один пример: вопрос и ожидаемый маршрут. */
    record EvalCase(String question, Route expected) {}

    /**
     * GOLDEN DATASET — размеченный вручную эталон.
     * Растёт вместе с продуктом: каждый найденный баг добавляется сюда,
     * чтобы больше никогда не повториться незаметно.
     */
    private static final List<EvalCase> GOLDEN = List.of(
            // --- KNOWLEDGE: вопросы о правилах компании ---
            new EvalCase("Сколько длится гарантия?", Route.KNOWLEDGE),
            new EvalCase("Сколько длится важа подержка на продукт?", Route.KNOWLEDGE),
            new EvalCase("Как вернуть товар?", Route.KNOWLEDGE),
            new EvalCase("Если возможность потом как нибудь сделать возврат?", Route.KNOWLEDGE),
            new EvalCase("Если возможность потом как нибудь обратно принести в случае чего?", Route.KNOWLEDGE),
            new EvalCase("За сколько дней доставка?", Route.KNOWLEDGE),
            new EvalCase("За сколько дней будет у меня в руках?", Route.KNOWLEDGE),
            new EvalCase("Можно ли платить по счёту как юрлицо?", Route.KNOWLEDGE),
            new EvalCase("Забыл пароль, что делать?", Route.KNOWLEDGE),
            // ↓ РЕАЛЬНЫЙ БАГ, найденный при ручном тестировании 02.08.2026:
            //   уходил в SMALLTALK, хотя ответ есть в базе знаний
            new EvalCase("Сколько длится ваша поддержка так скажем", Route.KNOWLEDGE),
            new EvalCase("Во сколько работает поддержка?", Route.KNOWLEDGE),
            new EvalCase("До скольки вы отвечаете?", Route.KNOWLEDGE),
            new EvalCase("До скольки к вам можно обращаться?", Route.KNOWLEDGE),

            // --- ORDER: конкретный заказ или погода ---
            new EvalCase("Какой статус у заказа 123?", Route.ORDER),
            new EvalCase("Где мой заказ 456?", Route.ORDER),
            new EvalCase("Какая погода в Москве?", Route.ORDER),

            // --- SMALLTALK: всё остальное ---
            new EvalCase("Привет! Как дела?", Route.SMALLTALK),
            new EvalCase("Спасибо, до свидания", Route.SMALLTALK),
            new EvalCase("Какая столица Франции?", Route.SMALLTALK)
    );

    /** Порог качества. Ниже — сборка падает. */
    private static final double MIN_ACCURACY = 0.80;

    @Autowired
    private SupportAgentService agent;

    @Test
    void routingAccuracyMeetsThreshold() {
        List<String> failures = new ArrayList<>();
        int correct = 0;

        for (EvalCase c : GOLDEN) {
            Route actual = agent.classify(c.question()).route();
            if (actual == c.expected()) {
                correct++;
            } else {
                failures.add("  ❌ \"%s\"%n     ожидалось: %s, получено: %s"
                        .formatted(c.question(), c.expected(), actual));
            }
        }

        double accuracy = (double) correct / GOLDEN.size();

        System.out.printf("%n=== ROUTING EVAL ===%nТочность: %.1f%% (%d/%d)%n",
                accuracy * 100, correct, GOLDEN.size());
        failures.forEach(System.out::println);

        assertTrue(accuracy >= MIN_ACCURACY,
                "Точность маршрутизации %.1f%% ниже порога %.1f%%"
                        .formatted(accuracy * 100, MIN_ACCURACY * 100));
    }
}
