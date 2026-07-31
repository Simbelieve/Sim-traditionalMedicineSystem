package com.medicinesystem.medical.mapper;

import com.medicinesystem.medical.entity.FollowupVisit;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface FollowupVisitMapper {
    int insert(FollowupVisit visit);
}
