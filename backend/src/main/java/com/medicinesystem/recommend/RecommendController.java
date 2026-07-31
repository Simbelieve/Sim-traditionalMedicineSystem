package com.medicinesystem.recommend;

import com.medicinesystem.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/recommend")
public class RecommendController {

    private final RecommendService recommendService;

    public RecommendController(RecommendService recommendService) {
        this.recommendService = recommendService;
    }

    public record AdviceItem(long id, String title, String content, String tags, String reason, double score) {}

    @GetMapping
    public ApiResponse<List<AdviceItem>> recommend(
            @RequestParam("userId") String userId,
            @RequestParam(value = "limit", defaultValue = "10") int limit
    ) {
        try {
            List<RecommendService.RecommendedArticle> articles = recommendService.recommendWithDetails(userId, limit);
            List<AdviceItem> items = articles.stream()
                    .map(a -> new AdviceItem(a.id(), a.title(), a.content(), a.tags(), a.reason(), a.score()))
                    .toList();
            return ApiResponse.ok(items);
        } catch (Exception e) {
            return ApiResponse.error("RECOMMEND_ERROR", "推荐服务暂不可用: " + e.getMessage());
        }
    }
}
