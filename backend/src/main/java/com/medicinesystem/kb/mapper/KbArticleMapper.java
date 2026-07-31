package com.medicinesystem.kb.mapper;

import com.medicinesystem.kb.entity.KbArticle;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface KbArticleMapper {
    int insert(KbArticle article);

    int update(KbArticle article);

    int deleteById(@Param("id") Long id);

    KbArticle selectById(@Param("id") Long id);

    List<KbArticle> selectPublished(@Param("limit") int limit);

    List<KbArticle> selectPublishedWithVector(@Param("limit") int limit);

    int updateVector(@Param("id") Long id, @Param("bertVectorJson") String bertVectorJson);

    List<KbArticle> selectAll(@Param("limit") int limit);
}
