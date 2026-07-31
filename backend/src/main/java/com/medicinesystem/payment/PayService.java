package com.medicinesystem.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicinesystem.config.AppPaymentProperties;
import com.medicinesystem.payment.entity.PayOrder;
import com.medicinesystem.payment.mapper.PayOrderMapper;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class PayService {

    private final PayOrderMapper mapper;
    private final AppPaymentProperties props;
    private final ObjectMapper objectMapper;

    public PayService(PayOrderMapper mapper, AppPaymentProperties props, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.props = props;
        this.objectMapper = objectMapper;
    }

    public record CreatedOrder(long orderId, String prepayId, String payUrl, String gatewayBaseUrl) {
    }

    public CreatedOrder createOrder(String userId, long amountCent, String currency) throws Exception {
        PayOrder o = new PayOrder();
        o.setUserId(userId);
        o.setAmountCent(amountCent);
        o.setCurrency(currency == null || currency.isBlank() ? "CNY" : currency);
        o.setStatus("CREATED");

        String prepayId = "wx" + UUID.randomUUID().toString().replace("-", "").substring(0, 28);
        String base = props.getGatewayBaseUrl() == null ? "" : props.getGatewayBaseUrl();
        String payUrl = base.isBlank() ? "/api/pay/simulate" : (base.endsWith("/") ? base + "pay" : base + "/pay");

        var payload = objectMapper.createObjectNode();
        payload.put("prepay_id", prepayId);
        payload.put("trade_type", "JSAPI");
        payload.put("amount_cent", amountCent);
        payload.put("description", "中医问诊服务");
        o.setGatewayPayloadJson(payload.toString());

        mapper.insert(o);
        String finalPayUrl = payUrl + "?orderId=" + o.getId();
        return new CreatedOrder(o.getId(), prepayId, finalPayUrl, base);
    }

    public CreatedOrder createDiagnosisOrder(String userId, long diagnosisRequestId, long amountCent, String description) throws Exception {
        PayOrder o = new PayOrder();
        o.setUserId(userId);
        o.setDiagnosisRequestId(diagnosisRequestId);
        o.setAmountCent(amountCent);
        o.setCurrency("CNY");
        o.setStatus("CREATED");
        o.setDescription(description != null ? description : "在线问诊费用");

        String prepayId = "wx" + UUID.randomUUID().toString().replace("-", "").substring(0, 28);
        String base = props.getGatewayBaseUrl() == null ? "" : props.getGatewayBaseUrl();
        String payUrl = base.isBlank() ? "/api/pay/simulate" : (base.endsWith("/") ? base + "pay" : base + "/pay");

        var payload = objectMapper.createObjectNode();
        payload.put("prepay_id", prepayId);
        payload.put("trade_type", "JSAPI");
        payload.put("amount_cent", amountCent);
        payload.put("description", description != null ? description : "在线问诊费用");
        payload.put("diagnosis_request_id", diagnosisRequestId);
        o.setGatewayPayloadJson(payload.toString());

        mapper.insert(o);
        String finalPayUrl = payUrl + "?orderId=" + o.getId();
        return new CreatedOrder(o.getId(), prepayId, finalPayUrl, base);
    }

    public PayOrder get(long id) {
        return mapper.selectById(id);
    }

    public PayOrder getByDiagnosisRequestId(long diagnosisRequestId) {
        return mapper.selectByDiagnosisRequestId(diagnosisRequestId);
    }

    public List<PayOrder> listByUser(String userId) {
        return mapper.selectByUserId(userId);
    }

    public void markStatus(long id, String status, String gatewayPayloadJson) {
        mapper.updateStatus(id, status, gatewayPayloadJson);
    }
}
