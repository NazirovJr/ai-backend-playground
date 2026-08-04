package ai.backend.playground.agent;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * ПРОЕКТ 2 — единая точка входа агента поддержки.
 */
@RestController
@RequestMapping("/support-agent")
public class SupportAgentController {

    private final SupportAgentService agent;

    public SupportAgentController(SupportAgentService agent) {
        this.agent = agent;
    }

    @GetMapping("/chat")
    public SupportAgentService.AgentReply chat(
            @RequestParam String message,
            @RequestParam(defaultValue = "default") String conversationId) {
        return agent.handle(message, conversationId);
    }
}
