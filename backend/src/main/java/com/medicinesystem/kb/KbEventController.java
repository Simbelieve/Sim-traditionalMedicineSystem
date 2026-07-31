package com.medicinesystem.kb;

import com.medicinesystem.common.ApiResponse;
import com.medicinesystem.recommend.entity.KbUserEvent;
import com.medicinesystem.recommend.mapper.KbUserEventMapper;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/kb/events")
public class KbEventController {

    private final KbUserEventMapper eventMapper;

    public KbEventController(KbUserEventMapper eventMapper) {
        this.eventMapper = eventMapper;
    }

    public record EventRequest(@NotBlank String userId, long articleId, @NotBlank String eventType) {
    }

    @PostMapping
    public ApiResponse<Long> log(@RequestBody EventRequest req) {
        KbUserEvent e = new KbUserEvent();
        e.setUserId(req.userId());
        e.setArticleId(req.articleId());
        e.setEventType(req.eventType());
        eventMapper.insert(e);
        return ApiResponse.ok(e.getId());
    }
}
