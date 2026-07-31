package com.medicinesystem.payment.mapper;

import com.medicinesystem.payment.entity.PayOrder;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface PayOrderMapper {
    int insert(PayOrder order);

    PayOrder selectById(@Param("id") Long id);

    List<PayOrder> selectByUserId(@Param("userId") String userId);

    PayOrder selectByDiagnosisRequestId(@Param("diagnosisRequestId") Long diagnosisRequestId);

    int updateStatus(@Param("id") Long id, @Param("status") String status, @Param("gatewayPayloadJson") String gatewayPayloadJson);
}
