package com.medicinesystem.medical.mapper;

import com.medicinesystem.medical.entity.DiagnosisRequest;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface DiagnosisRequestMapper {
    int insert(DiagnosisRequest req);

    int updateStatusAndDoctor(
            @Param("id") Long id,
            @Param("status") String status,
            @Param("doctorUserId") String doctorUserId,
            @Param("doctorSignature") String doctorSignature,
            @Param("doctorComment") String doctorComment
    );

    DiagnosisRequest selectById(@Param("id") Long id);

    List<DiagnosisRequest> listByStatus(@Param("status") String status, @Param("limit") int limit);

    List<DiagnosisRequest> listByUserId(@Param("userId") String userId, @Param("limit") int limit);

    List<DiagnosisRequest> listAll(@Param("limit") int limit);
}
