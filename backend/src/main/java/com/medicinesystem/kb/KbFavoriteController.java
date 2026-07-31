package com.medicinesystem.kb;

import com.medicinesystem.common.ApiResponse;
import com.medicinesystem.kb.mapper.KbFavoriteMapper;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/kb/favorites")
public class KbFavoriteController {

    private final KbFavoriteMapper mapper;

    public KbFavoriteController(KbFavoriteMapper mapper) {
        this.mapper = mapper;
    }

    public record FavoriteEntity(Long id, String userId, Long articleId, LocalDateTime createdAt) {}

    @PostMapping("/toggle")
    public ApiResponse<Boolean> toggle(@RequestParam String userId, @RequestParam Long articleId) {
        FavoriteEntity existing = mapper.find(userId, articleId);
        if (existing != null) {
            mapper.delete(userId, articleId);
            return ApiResponse.ok(false);
        } else {
            mapper.insert(userId, articleId);
            return ApiResponse.ok(true);
        }
    }

    @GetMapping
    public ApiResponse<List<FavoriteEntity>> listByUser(@RequestParam String userId) {
        return ApiResponse.ok(mapper.listByUser(userId));
    }

    @GetMapping("/check")
    public ApiResponse<Boolean> check(@RequestParam String userId, @RequestParam Long articleId) {
        return ApiResponse.ok(mapper.find(userId, articleId) != null);
    }
}
