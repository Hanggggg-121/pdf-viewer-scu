package com.course.pdfmanager.controller;

import com.course.pdfmanager.common.IpUtil;
import com.course.pdfmanager.common.Result;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.common.UserContext;
import com.course.pdfmanager.dto.LoginRequest;
import com.course.pdfmanager.dto.ProfileRequest;
import com.course.pdfmanager.dto.RegisterRequest;
import com.course.pdfmanager.dto.ChangePasswordRequest;
import com.course.pdfmanager.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/register")
    public Result<Map<String, Object>> register(@Valid @RequestBody RegisterRequest req, HttpServletRequest request) {
        return Result.ok(authService.register(req, IpUtil.clientIp(request)));
    }

    @PostMapping("/login")
    public Result<Map<String, Object>> login(@Valid @RequestBody LoginRequest req, HttpServletRequest request) {
        return Result.ok(authService.login(req, IpUtil.clientIp(request)));
    }

    @PostMapping("/logout")
    public Result<Void> logout(HttpServletRequest request) {
        SessionUser user = UserContext.get();
        String token = request.getHeader("X-Token");
        String auth = request.getHeader("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            token = auth.substring(7).trim();
        }
        authService.logout(token, user, IpUtil.clientIp(request));
        return Result.ok();
    }

    @GetMapping("/me")
    public Result<Map<String, Object>> me() {
        return Result.ok(authService.me(UserContext.get()));
    }

    @PutMapping("/profile")
    public Result<Map<String, Object>> updateProfile(@RequestBody ProfileRequest req, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        return Result.ok(authService.updateProfile(user, req.getRealName(), req.getEmail(), req.getPhone(),
                IpUtil.clientIp(request)));
    }

    @PutMapping("/password")
    public Result<Void> changePassword(@Valid @RequestBody ChangePasswordRequest req, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        authService.changePassword(user, req.getOldPassword(), req.getNewPassword(), req.getConfirmPassword(),
                IpUtil.clientIp(request));
        return Result.ok();
    }

    @GetMapping("/health")
    public Result<Void> health() {
        return Result.ok();
    }
}
