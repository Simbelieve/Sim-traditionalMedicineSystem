package com.medicinesystem.prescription.mapper;

import com.medicinesystem.prescription.entity.PrescriptionTemplate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface PrescriptionTemplateMapper {
    int insert(PrescriptionTemplate t);
    int update(PrescriptionTemplate t);
    int deleteById(@Param("id") Long id);
    PrescriptionTemplate selectById(@Param("id") Long id);
    List<PrescriptionTemplate> selectPublished(@Param("limit") int limit);
    List<PrescriptionTemplate> selectAll(@Param("limit") int limit);
}
