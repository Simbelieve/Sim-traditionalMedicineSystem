package com.medicinesystem.kb.mapper;

import com.medicinesystem.kb.KbCommentController.CommentEntity;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface KbCommentMapper {
    @Insert("INSERT INTO kb_comment (article_id, user_id, user_name, content) VALUES (#{articleId}, #{userId}, #{userName}, #{content})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(CommentEntity entity);

    @Select("SELECT * FROM kb_comment WHERE article_id = #{articleId} ORDER BY created_at DESC")
    List<CommentEntity> listByArticle(@Param("articleId") Long articleId);
}
