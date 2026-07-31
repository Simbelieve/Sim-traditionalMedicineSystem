package com.medicinesystem.payment;

import com.medicinesystem.config.WeChatPayProperties;
import com.medicinesystem.payment.entity.PayOrder;
import com.medicinesystem.payment.mapper.PayOrderMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;

@Service
public class WeChatPayService {

    private static final Logger log = LoggerFactory.getLogger(WeChatPayService.class);
    private static final String UNIFIED_ORDER_URL = "https://api.mch.weixin.qq.com/v3/pay/transactions/jsapi";

    private final WeChatPayProperties props;
    private final PayOrderMapper payOrderMapper;
    private final HttpClient httpClient;

    public WeChatPayService(WeChatPayProperties props, PayOrderMapper payOrderMapper) {
        this.props = props;
        this.payOrderMapper = payOrderMapper;
        this.httpClient = HttpClient.newBuilder().build();
    }

    public record PrepayResult(String prepayId, String paySign, String nonceStr, String timeStamp, String packageStr) {
    }

    public PrepayResult createJsapiOrder(PayOrder order, String openId) throws Exception {
        long amountCent = order.getAmountCent();
        String description = order.getDescription() != null ? order.getDescription() : "中医问诊服务";
        String outTradeNo = String.valueOf(order.getId());

        String body = String.format(
            "{\"appid\":\"%s\",\"mchid\":\"%s\",\"description\":\"%s\",\"out_trade_no\":\"%s\"," +
            "\"notify_url\":\"%s\",\"amount\":{\"total\":%d,\"currency\":\"CNY\"},\"payer\":{\"openid\":\"%s\"}}",
            props.getAppId(), props.getMchId(), description, outTradeNo,
            props.getNotifyUrl(), amountCent, openId
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(UNIFIED_ORDER_URL))
                .header("Content-Type", "application/json")
                .header("Authorization", buildAuthHeader("POST", "/v3/pay/transactions/jsapi", body))
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new RuntimeException("WeChat Pay unified order failed: HTTP " + response.statusCode() + " " + response.body());
        }

        return parsePrepayResponse(response.body());
    }

    private PrepayResult parsePrepayResponse(String responseBody) throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var root = mapper.readTree(responseBody);
        String prepayId = root.get("prepay_id").asText();

        String nonceStr = generateNonceStr();
        String timeStamp = String.valueOf(Instant.now().getEpochSecond());
        String packageStr = "prepay_id=" + prepayId;

        String signStr = props.getAppId() + "\n" + timeStamp + "\n" + nonceStr + "\n" + packageStr + "\n";
        String paySign = hmacSha256(signStr, props.getApiKey());

        return new PrepayResult(prepayId, paySign, nonceStr, timeStamp, packageStr);
    }

    public boolean verifyNotify(String body, String signature, String serial) {
        try {
            String expected = hmacSha256(body, props.getApiKey());
            return expected.equals(signature);
        } catch (Exception e) {
            log.warn("WeChat notify verification failed: {}", e.getMessage());
            return false;
        }
    }

    private String buildAuthHeader(String method, String path, String body) throws Exception {
        String nonce = generateNonceStr();
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String message = method + "\n" + path + "\n" + timestamp + "\n" + nonce + "\n" + body + "\n";
        String signature = hmacSha256(message, props.getApiKey());
        return String.format("WECHATPAY2-SHA256-RSA2048 mchid=\"%s\",nonce_str=\"%s\",timestamp=\"%s\",serial_no=\"%s\",signature=\"%s\"",
                props.getMchId(), nonce, timestamp, props.getMchSerialNo(), signature);
    }

    private String hmacSha256(String data, String key) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        SecretKeySpec spec = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        mac.init(spec);
        byte[] raw = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(raw).toLowerCase();
    }

    private String generateNonceStr() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
