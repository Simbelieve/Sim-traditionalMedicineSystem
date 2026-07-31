package com.medicinesystem.ai.rag;

import com.medicinesystem.common.ApiResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/rag")
public class RagChatController {

    private final RagChatService ragChatService;

    public RagChatController(RagChatService ragChatService) {
        this.ragChatService = ragChatService;
    }

    public record RagTurnRequest(String sessionId, String userId, java.util.List<String> symptoms, String userText) {
    }

    @PostMapping("/turn")
    public ApiResponse<RagChatService.RagTurnResult> turn(@RequestBody RagTurnRequest req) throws Exception {
        return ApiResponse.ok(ragChatService.turn(req.sessionId(), req.userId(), req.symptoms(), req.userText()));
    }
}
