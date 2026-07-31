package com.medicinesystem.kb.mapper;

import com.medicinesystem.kb.KbFavoriteController.FavoriteEntity;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface KbFavoriteMapper {
    @Insert("INSERT INTO kb_favorite (user_id, article_id) VALUES (#{userId}, #{articleId})")
    int insert(@Param("userId") String userId, @Param("articleId") Long articleId);

    @Delete("DELETE FROM kb_favorite WHERE user_id = #{userId} AND article_id = #{articleId}")
    int delete(@Param("userId") String userId, @Param("articleId") Long articleId);

    @Select("SELECT * FROM kb_favorite WHERE user_id = #{userId} AND article_id = #{articleId}")
    FavoriteEntity find(@Param("userId") String userId, @Param("articleId") Long articleId);

    @Select("SELECT * FROM kb_favorite WHERE user_id = #{userId} ORDER BY created_at DESC")
    List<FavoriteEntity> listByUser(@Param("userId") String userId);
}
