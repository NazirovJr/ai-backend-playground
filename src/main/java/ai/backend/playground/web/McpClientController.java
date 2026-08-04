package ai.backend.playground.web;

import io.modelcontextprotocol.client.McpSyncClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * Урок 3.6 — ЛЕНИВАЯ инициализация MCP-клиента (изоляция отказа).
 *
 * Ключ к изоляции — свойство spring.ai.mcp.client.initialized=false:
 * бины клиентов создаются, но блокирующий initialize() на старте НЕ вызывается.
 * Мы инициализируем их сами при первом запросе, ловим ошибку и деградируем,
 * не трогая остальное приложение (RAG, агенты, MCP-сервер).
 */
@RestController
@RequestMapping("/mcp-client")
public class McpClientController {

    private static final Logger log = LoggerFactory.getLogger(McpClientController.class);

    /** Пауза перед повторной попыткой после неудачи — чтобы не висеть на каждом запросе. */
    private static final Duration RETRY_BACKOFF = Duration.ofMinutes(1);

    private final ChatClient chatClient;
    private final ObjectProvider<List<McpSyncClient>> clientsProvider;

    private volatile ToolCallbackProvider mcpTools;   // null, пока не инициализировано
    private volatile Instant lastFailure;

    public McpClientController(ChatClient.Builder builder,
                               ObjectProvider<List<McpSyncClient>> clientsProvider) {
        this.clientsProvider = clientsProvider;
        this.chatClient = builder
                .defaultSystem("""
                        Ты — ассистент с доступом к файловой системе через инструменты.
                        Рабочая папка — текущая директория '.'. Если пользователь не указал путь,
                        используй '.' и не переспрашивай.
                        Отвечай по фактам из файлов, ничего не выдумывай. Кратко, по-русски.
                        """)
                .build();
        // В конструкторе НИЧЕГО не инициализируем — старт приложения не зависит от MCP.
    }

    /**
     * Ленивая инициализация с двойной проверкой и backoff.
     * Возвращает null, если внешний сервер недоступен.
     */
    private ToolCallbackProvider getMcpTools() {
        ToolCallbackProvider current = mcpTools;
        if (current != null) {
            return current;
        }
        // Недавно падало — не тратим время на новую попытку
        Instant failedAt = lastFailure;
        if (failedAt != null && Duration.between(failedAt, Instant.now()).compareTo(RETRY_BACKOFF) < 0) {
            return null;
        }

        synchronized (this) {
            if (mcpTools != null) {
                return mcpTools;
            }
            try {
                List<McpSyncClient> clients = clientsProvider.getIfAvailable();
                if (clients == null || clients.isEmpty()) {
                    log.warn("MCP-клиенты не сконфигурированы");
                    lastFailure = Instant.now();
                    return null;
                }
                // Вот здесь происходит рукопожатие с сервером (раньше это было на старте)
                clients.forEach(McpSyncClient::initialize);
                mcpTools = new SyncMcpToolCallbackProvider(clients);
                log.info("MCP-клиент инициализирован лениво, серверов: {}", clients.size());
                lastFailure = null;
                return mcpTools;
            } catch (Exception e) {
                log.warn("MCP-сервер недоступен: {}. Работаем в деградированном режиме, повтор через {}.",
                        e.getMessage(), RETRY_BACKOFF);
                lastFailure = Instant.now();
                return null;
            }
        }
    }

    @GetMapping("/tools")
    public List<String> tools() {
        ToolCallbackProvider provider = getMcpTools();
        if (provider == null) {
            return List.of("MCP-серверы недоступны");
        }
        return Arrays.stream(provider.getToolCallbacks())
                .map(tc -> tc.getToolDefinition().name())
                .toList();
    }

    @GetMapping("/ask")
    public String ask(@RequestParam String message) {
        ToolCallbackProvider provider = getMcpTools();
        if (provider == null) {
            return "Внешние инструменты сейчас недоступны, попробуйте позже.";
        }
        return chatClient.prompt()
                .user(message)
                .tools(provider)
                .call()
                .content();
    }
}
