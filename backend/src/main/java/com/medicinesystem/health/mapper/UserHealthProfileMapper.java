package com.medicinesystem.health.mapper;

import com.medicinesystem.health.UserHealthProfile;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.util.List;

@Mapper
public interface UserHealthProfileMapper {
    UserHealthProfile selectByUserId(@Param("userId") String userId);
    List<UserHealthProfile> selectAll(@Param("limit") int limit);
    List<UserHealthProfile> selectByRole(@Param("role") String role, @Param("limit") int limit);
    int insert(UserHealthProfile profile);
    int update(UserHealthProfile profile);
    int deleteById(@Param("id") Long id);
}