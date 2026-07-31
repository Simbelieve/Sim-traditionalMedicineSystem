package com.medicinesystem.auth;

import com.medicinesystem.common.ApiResponse;
import com.medicinesystem.health.UserHealthProfile;
import com.medicinesystem.health.UserHealthProfileService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserHealthProfileService profileService;
    private final PasswordEncoder passwordEncoder;

    @Value("${jwt.secret}")
    private String jwtSecret;

    @Value("${jwt.expirationSeconds}")
    private long expirationSeconds;

    public AuthController(UserHealthProfileService profileService, PasswordEncoder passwordEncoder) {
        this.profileService = profileService;
        this.passwordEncoder = passwordEncoder;
    }

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<Map<String, Object>>> register(@RequestBody LoginRequest req) {
        String userId = req.userId();
        String password = req.password();

        if (userId == null || userId.isBlank()) {
            return ResponseEntity.ok(ApiResponse.error("400", "账号不能为空"));
        }
        if (password == null || password.length() < 6) {
            return ResponseEntity.ok(ApiResponse.error("400", "密码至少6位"));
        }

        if (profileService.getProfile(userId) != null) {
            return ResponseEntity.ok(ApiResponse.error("409", "账号已存在"));
        }

        String role = "PATIENT";
        String userName = "用户" + userId;
        if ("DOCTOR".equalsIgnoreCase(req.role())) {
            if (!userId.startsWith("doctor")) {
                return ResponseEntity.ok(ApiResponse.error("400", "医生账号需以doctor开头"));
            }
            userName = "医生" + userId.replaceFirst("^doctor", "");
            role = "DOCTOR";
        }

        UserHealthProfile profile = new UserHealthProfile();
        profile.setUserId(userId);
        profile.setUserName(userName);
        profile.setRole(role);
        profile.setSymptomsHistory("");
        profile.setSyndromesHistory("");
        profile.setRecommendedArticles("");
        profile.setPassword(passwordEncoder.encode(password));
        profileService.createProfile(profile);

        String token = buildToken(userId, role);
        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "userId", userId,
                "userName", userName,
                "role", role,
                "token", token
        )));
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<Map<String, Object>>> login(@RequestBody LoginRequest req) {
        String userId = req.userId();
        String password = req.password();

        if (userId == null || userId.isBlank()) {
            return ResponseEntity.ok(ApiResponse.error("400", "账号不能为空"));
        }
        if (password == null || password.isBlank()) {
            return ResponseEntity.ok(ApiResponse.error("400", "密码不能为空"));
        }

        UserHealthProfile profile = profileService.getProfile(userId);
        if (profile == null) {
            return ResponseEntity.ok(ApiResponse.error("401", "账号或密码错误"));
        }

        if (profile.getPassword() == null || profile.getPassword().isBlank()) {
            return ResponseEntity.ok(ApiResponse.error("401", "该账号未设置密码，请使用注册功能"));
        }

        if (!passwordEncoder.matches(password, profile.getPassword())) {
            return ResponseEntity.ok(ApiResponse.error("401", "账号或密码错误"));
        }

        String token = buildToken(profile.getUserId(), profile.getRole());
        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "userId", profile.getUserId(),
                "userName", profile.getUserName(),
                "role", profile.getRole(),
                "token", token
        )));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Object>> logout() {
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    @GetMapping("/current")
    public ResponseEntity<ApiResponse<Map<String, Object>>> currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getPrincipal())) {
            return ResponseEntity.ok(ApiResponse.error("401", "未登录"));
        }

        String userId = auth.getName();
        UserHealthProfile profile = profileService.getProfile(userId);
        if (profile == null) {
            return ResponseEntity.ok(ApiResponse.error("401", "用户不存在"));
        }

        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "userId", profile.getUserId(),
                "userName", profile.getUserName(),
                "role", profile.getRole()
        )));
    }

    public record LoginRequest(String userId, String password, String role) {}

    private String buildToken(String userId, String role) {
        return Jwts.builder()
                .subject(userId)
                .claim("role", role)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + expirationSeconds * 1000))
                .signWith(Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}
