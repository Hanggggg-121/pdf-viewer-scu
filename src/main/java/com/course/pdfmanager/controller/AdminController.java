package com.course.pdfmanager.controller;

import com.course.pdfmanager.common.IpUtil;
import com.course.pdfmanager.common.PageResult;
import com.course.pdfmanager.common.Result;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.common.UserContext;
import com.course.pdfmanager.entity.Permission;
import com.course.pdfmanager.service.AdminService;
import com.course.pdfmanager.service.LogService;
import com.course.pdfmanager.service.PermissionService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class AdminController {

    private final PermissionService permissionService;
    private final LogService logService;
    private final AdminService adminService;

    @GetMapping("/api/permissions")
    public Result<List<Permission>> permissions() {
        SessionUser user = UserContext.get();
        permissionService.requireAdmin(user);
        return Result.ok(permissionService.list());
    }

    @PutMapping("/api/permissions")
    public Result<Void> updatePermission(@RequestBody Permission permission, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireAdmin(user);
        permissionService.update(permission);
        logService.record(user.getUserId(), "PERMISSION_UPDATE",
                "调整权限矩阵：" + permission.getRole(), IpUtil.clientIp(request));
        return Result.ok();
    }

    @GetMapping("/api/logs")
    public Result<PageResult<Map<String, Object>>> logs(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) Integer userId,
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String endTime) {
        SessionUser user = UserContext.get();
        permissionService.requireAdmin(user);
        return Result.ok(logService.page(page, Math.min(size, 100), action, userId, startTime, endTime));
    }

    @GetMapping("/api/logs/stats")
    public Result<List<Map<String, Object>>> logStats() {
        permissionService.requireAdmin(UserContext.get());
        return Result.ok(logService.actionStats());
    }

    @GetMapping("/api/logs/export")
    public org.springframework.http.ResponseEntity<byte[]> exportLogs(
            @RequestParam(required = false) String action,
            @RequestParam(required = false) Integer userId,
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String endTime) {
        permissionService.requireAdmin(UserContext.get());
        byte[] csv = logService.exportCsv(action, userId, startTime, endTime);
        return org.springframework.http.ResponseEntity.ok()
                .contentType(new org.springframework.http.MediaType("text", "csv",
                        java.nio.charset.StandardCharsets.UTF_8))
                .header("Content-Disposition", "attachment; filename=\"operation-logs.csv\"")
                .body(csv);
    }

    /** 个人操作记录：任意登录用户仅查看自己的日志（PDF-10 / 表 3-2）。 */
    @GetMapping("/api/logs/mine")
    public Result<PageResult<Map<String, Object>>> myLogs(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String action) {
        SessionUser user = UserContext.get();
        return Result.ok(logService.page(page, Math.min(size, 100), action, user.getUserId()));
    }

    /** 首页统计卡片：文档总数、存储占用、本周上传、OCR 文档数。 */
    @GetMapping("/api/stats")
    public Result<Map<String, Object>> stats() {
        return Result.ok(adminService.stats());
    }

    @GetMapping("/api/users")
    public Result<Map<String, Object>> users(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String role) {
        permissionService.requireAdmin(UserContext.get());
        return Result.ok(adminService.pageUsers(page, Math.min(size, 100), keyword, role));
    }

    @PostMapping("/api/users")
    public Result<Map<String, Object>> addUser(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireAdmin(user);
        return Result.ok(adminService.addUser(
                str(body.get("userName")), str(body.get("password")), str(body.get("realName")),
                str(body.get("role")), str(body.get("email")), str(body.get("phone")),
                user, IpUtil.clientIp(request)));
    }

    @PutMapping("/api/users/{id}/status")
    public Result<Void> updateStatus(@PathVariable Integer id, @RequestBody Map<String, Object> body,
                                     HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireAdmin(user);
        Object status = body.get("status");
        adminService.updateStatus(id, status instanceof Number ? ((Number) status).intValue() : 0,
                user, IpUtil.clientIp(request));
        return Result.ok();
    }

    @PutMapping("/api/users/{id}/password")
    public Result<Void> resetPassword(@PathVariable Integer id, @RequestBody Map<String, Object> body,
                                      HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireAdmin(user);
        adminService.resetPassword(id, str(body.get("password")), user, IpUtil.clientIp(request));
        return Result.ok();
    }

    @PutMapping("/api/users/{id}/role")
    public Result<Void> updateRole(@PathVariable Integer id, @RequestBody Map<String, Object> body,
                                   HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireAdmin(user);
        adminService.updateRole(id, str(body.get("role")), user, IpUtil.clientIp(request));
        return Result.ok();
    }

    @DeleteMapping("/api/users/{id}")
    public Result<Void> deleteUser(@PathVariable Integer id, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireAdmin(user);
        adminService.deleteUser(id, user, IpUtil.clientIp(request));
        return Result.ok();
    }

    private String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
