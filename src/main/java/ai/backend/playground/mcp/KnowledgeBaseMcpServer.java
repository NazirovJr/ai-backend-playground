package ai.backend.playground.mcp;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Урок 3.3 — свой MCP-сервер.
 * Открываем базу знаний наружу по стандартному протоколу: теперь ЛЮБОЙ
 * MCP-совместимый агент (Claude, Cursor, другой сервис) сможет её спросить.
 */
@Component
public class KnowledgeBaseMcpServer {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeBaseMcpServer.class);

    private final VectorStore vectorStore;

    public KnowledgeBaseMcpServer(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    @McpTool(name = "search_knowledge_base",
            description = "Ищет в корпоративной базе знаний (поддержка, оплата, доставка, гарантия, аккаунт) и возвращает релевантные фрагменты")
    public String searchKnowledgeBase(
            @McpToolParam(description = "Поисковый запрос на естественном языке", required = true)
            String query) {

        log.info(">>> MCP TOOL search_knowledge_base(query={})", query);

        List<Document> docs = vectorStore.similaritySearch(
                SearchRequest.builder()
                        .query(query)
                        .similarityThreshold(0.5)
                        .topK(3)
                        .build());

        if (docs.isEmpty()) {
            return "В базе знаний ничего не найдено по этому запросу.";
        }

        // Возвращаем компактно — урок 1.4: инструмент отдаёт СЖАТЫЕ данные, не дамп
        return docs.stream()
                .map(Document::getText)
                .collect(Collectors.joining("\n---\n"));
    }
}
