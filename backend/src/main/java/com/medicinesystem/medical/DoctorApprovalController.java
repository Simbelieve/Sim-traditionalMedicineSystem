package com.medicinesystem.medical;

import com.medicinesystem.common.ApiResponse;
import com.medicinesystem.medical.entity.DiagnosisRequest;
import com.medicinesystem.medical.mapper.DiagnosisRequestMapper;
import com.medicinesystem.payment.PayService;
import jakarta.validation.constraints.NotBlank;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/medical/doctor")
public class DoctorApprovalController {

    private static final Logger log = LoggerFactory.getLogger(DoctorApprovalController.class);

    private final DiagnosisRequestService diagnosisRequestService;
    private final DiagnosisRequestMapper diagnosisRequestMapper;
    private final PayService payService;

    public DoctorApprovalController(DiagnosisRequestService diagnosisRequestService,
                                    DiagnosisRequestMapper diagnosisRequestMapper,
                                    PayService payService) {
        this.diagnosisRequestService = diagnosisRequestService;
        this.diagnosisRequestMapper = diagnosisRequestMapper;
        this.payService = payService;
    }

    @PreAuthorize("hasRole('DOCTOR')")
    @GetMapping("/pending")
    public ApiResponse<List<DiagnosisRequest>> pending(@RequestParam(value = "limit", defaultValue = "50") int limit) {
        return ApiResponse.ok(diagnosisRequestService.listDrafts(limit));
    }

    public record ApproveRequest(@NotBlank String doctorUserId, @NotBlank String doctorSignature,
                                 String doctorComment, long amountCent) {
    }

    @PreAuthorize("hasRole('DOCTOR')")
    @PostMapping("/diagnosis-requests/{id}/approve")
    public ApiResponse<Object> approve(@PathVariable long id, @RequestBody ApproveRequest req) {
        DiagnosisRequest dr = diagnosisRequestMapper.selectById(id);
        if (dr == null) {
            return ApiResponse.error("NOT_FOUND", "诊单不存在");
        }
        if ("REJECTED".equals(dr.getStatus())) {
            return ApiResponse.error("INVALID_STATUS", "该诊单已被驳回，无法审批通过");
        }
        boolean alreadyApproved = "APPROVED_BY_DOCTOR".equals(dr.getStatus());
        if (!alreadyApproved) {
            try {
                long amountCent = req.amountCent() > 0 ? req.amountCent() : 5000;
                payService.createDiagnosisOrder(dr.getUserId(), id, amountCent, "在线问诊费用 - 诊单 #" + id);
            } catch (Exception e) {
                return ApiResponse.error("ORDER_CREATE_FAILED", "支付订单创建失败: " + e.getMessage());
            }
        } else {
            var existing = payService.getByDiagnosisRequestId(id);
            if (existing == null) {
                try {
                    long amountCent = req.amountCent() > 0 ? req.amountCent() : 5000;
                    payService.createDiagnosisOrder(dr.getUserId(), id, amountCent, "在线问诊费用 - 诊单 #" + id);
                } catch (Exception e) {
                    return ApiResponse.error("ORDER_CREATE_FAILED", "支付订单创建失败: " + e.getMessage());
                }
            } else {
                log.info("Pay order already exists for diagnosis_request #{}, reusing", id);
            }
        }
        if (!alreadyApproved) {
            diagnosisRequestMapper.updateStatusAndDoctor(id, "APPROVED_BY_DOCTOR",
                    req.doctorUserId(), req.doctorSignature(), req.doctorComment());
        }
        return ApiResponse.ok(null);
    }

    @PreAuthorize("hasRole('DOCTOR')")
    @PostMapping("/diagnosis-requests/{id}/reject")
    public ApiResponse<Object> reject(@PathVariable long id, @RequestBody ApproveRequest req) {
        diagnosisRequestMapper.updateStatusAndDoctor(id, "REJECTED",
                req.doctorUserId(), req.doctorSignature(), req.doctorComment());
        return ApiResponse.ok(null);
    }
}
