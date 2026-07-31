package com.medicinesystem.kb;

import com.medicinesystem.common.ApiResponse;
import com.medicinesystem.kb.entity.KbArticle;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/kb/articles")
public class KbArticleController {

    private final KbArticleService kbArticleService;

    public KbArticleController(KbArticleService kbArticleService) {
        this.kbArticleService = kbArticleService;
    }

    public record CreateArticleRequest(
            @NotBlank String title,
            @NotBlank String content,
            String tags,
            String status
    ) {
    }

    @PostMapping
    public ApiResponse<Long> create(@RequestBody CreateArticleRequest req) {
        KbArticle a = new KbArticle();
        a.setTitle(req.title());
        a.setContent(req.content());
        a.setTags(req.tags());
        a.setStatus(req.status() == null || req.status().isBlank() ? "DRAFT" : req.status());
        return ApiResponse.ok(kbArticleService.create(a));
    }

    @PutMapping("/{id}")
    public ApiResponse<Object> update(@PathVariable long id, @RequestBody CreateArticleRequest req) {
        KbArticle a = new KbArticle();
        a.setId(id);
        a.setTitle(req.title());
        a.setContent(req.content());
        a.setTags(req.tags());
        a.setStatus(req.status() == null || req.status().isBlank() ? "DRAFT" : req.status());
        kbArticleService.update(a);
        return ApiResponse.ok(null);
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Object> delete(@PathVariable long id) {
        kbArticleService.delete(id);
        return ApiResponse.ok(null);
    }

    @GetMapping("/{id}")
    public ApiResponse<KbArticle> get(@PathVariable long id) {
        return ApiResponse.ok(kbArticleService.get(id));
    }

    @GetMapping
    public ApiResponse<List<KbArticle>> listPublished(@RequestParam(value = "limit", defaultValue = "50") int limit) {
        return ApiResponse.ok(kbArticleService.listPublished(limit));
    }

    @GetMapping("/all")
    public ApiResponse<List<KbArticle>> listAll(@RequestParam(value = "limit", defaultValue = "200") int limit) {
        return ApiResponse.ok(kbArticleService.listAll(limit));
    }
}
