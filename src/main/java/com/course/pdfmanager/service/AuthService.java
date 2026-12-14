package com.course.pdfmanager.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.dao.UserMapper;
import com.course.pdfmanager.dto.LoginRequest;
import com.course.pdfmanager.dto.RegisterRequest;
import com.course.pdfmanager.entity.Permission;
import com.course.pdfmanager.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final int MAX_LOGIN_FAILS = 5;
    private static final int LOCK_MINUTES = 5;
    private static final long SESSION_MINUTES = 30;
    private static final long REMEMBER_MINUTES = 7L * 24 * 60;
    private static final Pattern PASSWORD_RULE = Pattern.compile("^(?=.*[A-Za-z])(?=.*\\d).{8,32}$");
    private static final Pattern PHONE_RULE = Pattern.compile("^$|^1[3-9]\\d{9}$");

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final TokenStore tokenStore;
    private final PermissionService permissionService;
    private final LogService logService;

    /** 登录失败计数与临时锁定（内存态，重启后清零，符合课程设计取舍）。 */
    private final Map<String, LockInfo> loginLocks = new ConcurrentHashMap<>();

    private static class LockInfo {
        private int count;
        private LocalDateTime lockUntil;
    }

    @Transactional
    public Map<String, Object> register(RegisterRequest req, String ip) {
        String userName = req.getUserName() == null ? "" : req.getUserName().trim();
        if (userName.length() < 4 || userName.length() > 20) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "账号长度需为 4-20 个字符");
        }
        if (!userName.matches("^[A-Za-z0-9_]+$")) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "账号只能由字母、数字与下划线组成");
        }
        if (req.getRealName() == null || req.getRealName().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请填写真实姓名");
        }
        if (!PHONE_RULE.matcher(req.getPhone() == null ? "" : req.getPhone().trim()).matches()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "联系方式格式不正确");
        }
        if (!req.getPassword().equals(req.getConfirmPassword())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "两次输入的密码不一致");
        }
        if (!PASSWORD_RULE.matcher(req.getPassword()).matches()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "密码需为 8-32 位且同时包含字母与数字");
        }
        User exists = userMapper.selectOne(new QueryWrapper<User>().eq("user_name", userName));
        if (exists != null) {
            throw new BusinessException(ErrorCode.DUPLICATE, "该账号已存在，请直接登录");
        }
        User user = new User();
        user.setUserName(userName);
        user.setPassword(passwordEncoder.encode(req.getPassword()));
        user.setRealName(req.getRealName().trim());
        user.setEmail(req.getEmail());
        user.setPhone(req.getPhone());
        user.setRole(PermissionService.ROLE_GENERAL);
        user.setStatus(1);
        user.setCreateTime(LocalDateTime.now());
        userMapper.insert(user);

        Map<String, Object> profile = profileOf(user);
        logService.record(user.getUserId(), "REGISTER", "注册账号：" + user.getUserName(), ip);
        return profile;
    }

    public Map<String, Object> login(LoginRequest req, String ip) {
        String account = req.getUserName() == null ? "" : req.getUserName().trim();
        LockInfo lock = loginLocks.get(account);
        if (lock != null && lock.lockUntil != null && lock.lockUntil.isAfter(LocalDateTime.now())) {
            long minutes = Math.max(1, Duration.between(LocalDateTime.now(), lock.lockUntil).toMinutes() + 1);
            logService.record(null, "LOGIN_FAILED", "锁定期间尝试登录：" + account, ip);
            throw new BusinessException(ErrorCode.ACCOUNT_DISABLED,
                    "账户已被锁定，请 " + minutes + " 分钟后再试");
        }

        User user = userMapper.selectOne(new QueryWrapper<User>().eq("user_name", account));
        if (user == null) {
            throw new BusinessException(ErrorCode.ACCOUNT_NOT_FOUND, "账号不存在，请先注册");
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            logService.record(user.getUserId(), "LOGIN_FAILED", "停用账号尝试登录", ip);
            throw new BusinessException(ErrorCode.ACCOUNT_DISABLED, "账户已被锁定或停用");
        }
        if (!passwordEncoder.matches(req.getPassword(), user.getPassword())) {
            int count = recordFailure(account);
            logService.record(user.getUserId(), "LOGIN_FAILED", "密码错误（第 " + count + " 次）", ip);
            if (count >= MAX_LOGIN_FAILS) {
                throw new BusinessException(ErrorCode.ACCOUNT_DISABLED,
                        "密码连续错误 " + MAX_LOGIN_FAILS + " 次，账户已临时锁定 " + LOCK_MINUTES + " 分钟");
            }
            throw new BusinessException(ErrorCode.PASSWORD_WRONG,
                    "用户名或密码错误，请重试（剩余 " + (MAX_LOGIN_FAILS - count) + " 次）");
        }
        loginLocks.remove(account);

        SessionUser session = new SessionUser();
        session.setUserId(user.getUserId());
        session.setUserName(user.getUserName());
        session.setRealName(user.getRealName());
        session.setRole(user.getRole());
        boolean remember = Boolean.TRUE.equals(req.getRemember());
        String token = tokenStore.create(session, remember ? REMEMBER_MINUTES : SESSION_MINUTES);

        Permission permission = permissionService.ofRole(user.getRole());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("token", token);
        result.put("user", profileOf(user));
        result.put("permissions", permissionMap(permission));
        result.put("expireAt", session.getExpireAt());
        result.put("remember", remember);

        logService.record(user.getUserId(), "LOGIN", "登录成功，角色：" + user.getRole(), ip);
        return result;
    }

    private int recordFailure(String account) {
        LockInfo info = loginLocks.computeIfAbsent(account, k -> new LockInfo());
        synchronized (info) {
            info.count++;
            if (info.count >= MAX_LOGIN_FAILS) {
                info.lockUntil = LocalDateTime.now().plusMinutes(LOCK_MINUTES);
            }
            return info.count;
        }
    }

    public Map<String, Object> me(SessionUser session) {
        User user = userMapper.selectById(session.getUserId());
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("user", profileOf(user));
        result.put("permissions", permissionMap(permissionService.ofRole(user.getRole())));
        return result;
    }

    public void logout(String token, SessionUser session, String ip) {
        tokenStore.remove(token);
        logService.record(session.getUserId(), "LOGOUT", "退出登录", ip);
    }

    @Transactional
    public Map<String, Object> updateProfile(SessionUser session, String realName, String email, String phone, String ip) {
        User user = userMapper.selectById(session.getUserId());
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        if (realName != null) {
            user.setRealName(realName.trim());
        }
        if (email != null) {
            user.setEmail(email.trim());
        }
        if (phone != null) {
            user.setPhone(phone.trim());
        }
        userMapper.updateById(user);
        session.setRealName(user.getRealName());
        logService.record(user.getUserId(), "PROFILE_UPDATE", "维护个人信息", ip);
        return profileOf(user);
    }

    @Transactional
    public void changePassword(SessionUser session, String oldPassword, String newPassword,
                               String confirmPassword, String ip) {
        if (!newPassword.equals(confirmPassword)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "两次输入的新口令不一致");
        }
        if (!PASSWORD_RULE.matcher(newPassword).matches()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "口令需为 8-32 位且同时包含字母与数字");
        }
        User user = userMapper.selectById(session.getUserId());
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        if (!passwordEncoder.matches(oldPassword, user.getPassword())) {
            throw new BusinessException(ErrorCode.PASSWORD_WRONG, "原口令错误");
        }
        if (passwordEncoder.matches(newPassword, user.getPassword())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "新口令不能与原口令相同");
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        userMapper.updateById(user);
        tokenStore.removeByUser(user.getUserId());
        logService.record(user.getUserId(), "PASSWORD_CHANGE", "修改登录口令", ip);
    }

    private Map<String, Object> profileOf(User user) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("userId", user.getUserId());
        map.put("userName", user.getUserName());
        map.put("realName", user.getRealName());
        map.put("role", user.getRole());
        map.put("email", user.getEmail());
        map.put("phone", user.getPhone());
        map.put("status", user.getStatus());
        map.put("createTime", user.getCreateTime());
        return map;
    }

    private Map<String, Object> permissionMap(Permission p) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("canDownload", p != null && Boolean.TRUE.equals(p.getCanDownload()));
        map.put("canPrint", p != null && Boolean.TRUE.equals(p.getCanPrint()));
        map.put("canEdit", p != null && Boolean.TRUE.equals(p.getCanEdit()));
        return map;
    }
}
