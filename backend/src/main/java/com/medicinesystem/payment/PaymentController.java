package com.medicinesystem.payment;

import com.medicinesystem.common.ApiResponse;
import com.medicinesystem.config.WeChatPayProperties;
import com.medicinesystem.payment.entity.PayOrder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/pay")
public class PaymentController {

    private final PayService payService;
    private final WeChatPayService weChatPayService;
    private final WeChatPayProperties weChatPayProperties;

    public PaymentController(PayService payService, WeChatPayService weChatPayService,
                             WeChatPayProperties weChatPayProperties) {
        this.payService = payService;
        this.weChatPayService = weChatPayService;
        this.weChatPayProperties = weChatPayProperties;
    }

    @GetMapping("/orders/{id}")
    public ApiResponse<PayOrder> get(@PathVariable long id) {
        return ApiResponse.ok(payService.get(id));
    }

    @GetMapping("/orders")
    public ApiResponse<List<PayOrder>> listByUser(@RequestParam("userId") String userId) {
        return ApiResponse.ok(payService.listByUser(userId));
    }

    @GetMapping("/pending")
    public ApiResponse<List<PayOrder>> pendingBills(@RequestParam("userId") String userId) {
        List<PayOrder> all = payService.listByUser(userId);
        return ApiResponse.ok(all.stream().filter(o -> "CREATED".equals(o.getStatus())).collect(Collectors.toList()));
    }

    @PostMapping("/unified-order")
    public ApiResponse<Object> unifiedOrder(@RequestParam("orderId") long orderId,
                                            @RequestParam(value = "openId", defaultValue = "") String openId) {
        if (!weChatPayProperties.isEnabled()) {
            return ApiResponse.error("WECHAT_PAY_DISABLED", "微信支付未启用，请使用模拟支付");
        }
        PayOrder order = payService.get(orderId);
        if (order == null) {
            return ApiResponse.error("ORDER_NOT_FOUND", "订单不存在");
        }
        if (!"CREATED".equals(order.getStatus())) {
            return ApiResponse.error("INVALID_STATUS", "订单状态不允许支付");
        }
        try {
            var result = weChatPayService.createJsapiOrder(order, openId);
            return ApiResponse.ok(Map.of(
                "prepayId", result.prepayId(),
                "paySign", result.paySign(),
                "nonceStr", result.nonceStr(),
                "timeStamp", result.timeStamp(),
                "package", result.packageStr()
            ));
        } catch (Exception e) {
            return ApiResponse.error("UNIFIED_ORDER_FAILED", "统一下单失败: " + e.getMessage());
        }
    }

    @PostMapping("/simulate")
    public ApiResponse<Object> simulatePay(@RequestParam("orderId") long orderId) {
        PayOrder order = payService.get(orderId);
        if (order == null) {
            return ApiResponse.error("ORDER_NOT_FOUND", "订单不存在");
        }
        if (!"CREATED".equals(order.getStatus())) {
            return ApiResponse.error("INVALID_STATUS", "订单状态不允许支付");
        }
        var payload = new java.util.HashMap<String, Object>();
        payload.put("transaction_id", "wx" + System.currentTimeMillis());
        payload.put("trade_state", "SUCCESS");
        payload.put("bank_type", "CFT");
        payload.put("payer", Map.of("openid", "oUpF8uN3n5xGxLxLxLxLxLxLxLxLx"));
        try {
            payService.markStatus(orderId, "PAID",
                    new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(payload));
        } catch (Exception e) {
            return ApiResponse.error("PAY_FAILED", e.getMessage());
        }
        return ApiResponse.ok(Map.of("orderId", orderId, "status", "PAID", "transactionId", payload.get("transaction_id")));
    }

    @PostMapping("/notify")
    public ApiResponse<Object> notify(@RequestParam("orderId") long orderId, @RequestBody String body) {
        payService.markStatus(orderId, "PAID", body);
        return ApiResponse.ok(null);
    }
}
