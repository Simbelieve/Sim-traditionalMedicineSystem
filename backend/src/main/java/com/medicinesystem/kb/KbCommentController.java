package com.medicinesystem.kb;

import com.medicinesystem.common.ApiResponse;
import com.medicinesystem.kb.mapper.KbCommentMapper;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/kb/comments")
public class KbCommentController {

    private final KbCommentMapper mapper;

    public KbCommentController(KbCommentMapper mapper) {
        this.mapper = mapper;
    }

    public record CommentEntity(Long id, Long articleId, String userId, String userName, String content, LocalDateTime createdAt) {}

    public record CreateCommentRequest(Long articleId, String userId, String userName, String content) {}

    @PostMapping
    public ApiResponse<Long> create(@RequestBody CreateCommentRequest req) {
        CommentEntity e = new CommentEntity(null, req.articleId(), req.userId(), req.userName(), req.content(), null);
        mapper.insert(e);
        return ApiResponse.ok(e.id());
    }

    @GetMapping
    public ApiResponse<List<CommentEntity>> listByArticle(@RequestParam Long articleId) {
        return ApiResponse.ok(mapper.listByArticle(articleId));
    }
}
