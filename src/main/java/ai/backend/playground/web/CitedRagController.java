package ai.backend.playground.web;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Урок 2.6 — RAG вручную с жёсткими guards и цитатами.
 * Сами делаем retrieval, сами собираем контекст — полный контроль.
 */
@RestController
@RequestMapping("/rag")
public class CitedRagController {

    private final ChatClient chatClient;
    private final VectorStore vectorStore;

    public CitedRagController(ChatClient.Builder builder, VectorStore vectorStore) {
        this.chatClient = builder.build(); // чистый клиент: retrieval делаем руками
        this.vectorStore = vectorStore;
    }

    public record RagAnswer(String answer, List<String> sources) {}

    @GetMapping("/cited")
    public RagAnswer cited(@RequestParam String question) {
        // 1) Retrieval
        List<Document> docs = vectorStore.similaritySearch(
                SearchRequest.builder().query(question).similarityThreshold(0.5).topK(3).build());

        // 2) ЖЁСТКИЙ GUARD: ничего не нашли — модель вообще не зовём.
        //    Ноль контекста => ноль шансов на галлюцинацию.
        if (docs.isEmpty()) {
            return new RagAnswer("В базе знаний нет информации по этому вопросу.", List.of());
        }

        // 3) Нумерованный контекст для цитирования
        String context = IntStream.range(0, docs.size())
                .mapToObj(i -> "[" + (i + 1) + "] " + docs.get(i).getText())
                .collect(Collectors.joining("\n"));

        // 4) Ответ строго по источникам + ссылки [n]
        String answer = chatClient.prompt()
                .system("""
                        Отвечай на вопрос ТОЛЬКО по предоставленным источникам.
                        Если ответа в них нет — скажи, что информации нет, и не выдумывай.
                        В конце ответа укажи номера использованных источников, например [1], [2].
                        Отвечай кратко, по-русски.
                        """)
                .user("Источники:\n" + context + "\n\nВопрос: " + question)
                .call()
                .content();

        // 5) Возвращаем ответ + сами источники, чтобы пользователь мог проверить
        List<String> sources = docs.stream().map(Document::getText).toList();
        return new RagAnswer(answer, sources);
    }
}
