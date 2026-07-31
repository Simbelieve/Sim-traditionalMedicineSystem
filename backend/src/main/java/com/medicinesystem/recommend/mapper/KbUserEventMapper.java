package com.medicinesystem.recommend.mapper;

import com.medicinesystem.recommend.entity.KbUserEvent;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface KbUserEventMapper {
    int insert(KbUserEvent event);

    List<KbUserEvent> listRecentByUser(@Param("userId") String userId, @Param("limit") int limit);
}
