package com.course.pdfmanager.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.dao.CategoryMapper;
import com.course.pdfmanager.dao.DocumentMapper;
import com.course.pdfmanager.dao.OcrRecordMapper;
import com.course.pdfmanager.dao.TagMapper;
import com.course.pdfmanager.dao.UserMapper;
import com.course.pdfmanager.dao.BookmarkMapper;
import com.course.pdfmanager.dao.AnnotationMapper;
import com.course.pdfmanager.dao.OperationLogMapper;
import com.course.pdfmanager.entity.Bookmark;
import com.course.pdfmanager.entity.Annotation;
import com.course.pdfmanager.entity.OperationLog;
import com.course.pdfmanager.entity.Category;
import com.course.pdfmanager.entity.Document;
import com.course.pdfmanager.entity.OcrRecord;
import com.course.pdfmanager.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 系统管理：用户账号维护与首页统计。
 */
@Service
@RequiredArgsConstructor
public class AdminService {

    private static final Pattern PASSWORD_RULE = Pattern.compile("^(?=.*[A-Za-z])(?=.*\\d).{8,32}$");
    private static final Set<String> ROLES = Set.of("GeneralUser", "DocAdmin", "Admin");

    private final UserMapper userMapper;
    private final DocumentMapper documentMapper;
    private final CategoryMapper categoryMapper;
    private final TagMapper tagMapper;
    private final OcrRecordMapper ocrRecordMapper;
    private final BookmarkMapper bookmarkMapper;
    private final AnnotationMapper annotationMapper;
    private final OperationLogMapper operationLogMapper;
    private final PasswordEncoder passwordEncoder;
    private final TokenStore tokenStore;
    private final LogService logService;

    public Map<String, Object> pageUsers(int page, int size, String keyword, String role) {
        QueryWrapper<User> qw = new QueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            qw.and(w -> w.like("user_name", keyword.trim()).or().like("real_name", keyword.trim()));
        }
        if (StringUtils.hasText(role)) {
            qw.eq("role", role);
        }
        qw.orderByAsc("user_id");
        Page<User> p = userMapper.selectPage(new Page<>(page, size), qw);
        List<Map<String, Object>> rows = p.getRecords().stream().map(this::view).collect(Collectors.toList());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", p.getTotal());
        result.put("page", page);
        result.put("size", size);
        result.put("list", rows);
        return result;
    }

    @Transactional
    public Map<String, Object> addUser(String userName, String password, String realName,
                                       String role, String email, String phone, SessionUser admin, String ip) {
        if (!StringUtils.hasText(userName) || !StringUtils.hasText(password)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "账号与密码不能为空");
        }
        if (!PASSWORD_RULE.matcher(password).matches()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "密码需为 8-32 位且同时包含字母与数字");
        }
        String normalizedRole = StringUtils.hasText(role) ? role : "GeneralUser";
        if (!ROLES.contains(normalizedRole)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "角色非法，仅支持 GeneralUser/DocAdmin/Admin");
        }
        if (userMapper.selectCount(new QueryWrapper<User>().eq("user_name", userName.trim())) > 0) {
            throw new BusinessException(ErrorCode.DUPLICATE, "该账号已存在");
        }
        User user = new User();
        user.setUserName(userName.trim());
        user.setPassword(passwordEncoder.encode(password));
        user.setRealName(realName);
        user.setRole(normalizedRole);
        user.setEmail(email);
        user.setPhone(phone);
        user.setStatus(1);
        user.setCreateTime(LocalDateTime.now());
        userMapper.insert(user);
        logService.record(admin.getUserId(), "USER_ADD", "新增账号：" + user.getUserName() + "（" + normalizedRole + "）", ip);
        return view(user);
    }

    @Transactional
    public void updateStatus(Integer userId, Integer status, SessionUser admin, String ip) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        if (userId.equals(admin.getUserId()) && status != null && status == 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "不能停用当前登录的管理员账号");
        }
        if (!user.getRole().equals("GeneralUser") && status != null && status == 0) {
            long active = userMapper.selectCount(new QueryWrapper<User>()
                    .eq("status", 1).ne("user_id", userId));
            if (active <= 0) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "系统至少需保留一个启用状态的账号");
            }
        }
        user.setStatus(status != null && status == 1 ? 1 : 0);
        userMapper.updateById(user);
        if (user.getStatus() == 0) {
            tokenStore.removeByUser(userId);
        }
        logService.record(admin.getUserId(), "USER_STATUS",
                (user.getStatus() == 1 ? "启用" : "停用") + "账号：" + user.getUserName(), ip);
    }

    @Transactional
    public void resetPassword(Integer userId, String password, SessionUser admin, String ip) {
        if (!StringUtils.hasText(password) || !PASSWORD_RULE.matcher(password).matches()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "密码需为 8-32 位且同时包含字母与数字");
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        user.setPassword(passwordEncoder.encode(password));
        userMapper.updateById(user);
        tokenStore.removeByUser(userId);
        logService.record(admin.getUserId(), "USER_PASSWORD_RESET", "重置密码：" + user.getUserName(), ip);
    }

    @Transactional
    public void updateRole(Integer userId, String role, SessionUser admin, String ip) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        if (!StringUtils.hasText(role) || !ROLES.contains(role)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "角色非法，仅支持 GeneralUser/DocAdmin/Admin");
        }
        if (userId.equals(admin.getUserId()) && !role.equals(user.getRole())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "不能修改当前登录管理员的角色");
        }
        if ("Admin".equals(user.getRole()) && !"Admin".equals(role)) {
            long admins = userMapper.selectCount(new QueryWrapper<User>()
                    .eq("role", "Admin").eq("status", 1).ne("user_id", userId));
            if (admins <= 0) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "系统至少需保留一个启用状态的系统管理员");
            }
        }
        user.setRole(role);
        userMapper.updateById(user);
        tokenStore.removeByUser(userId);
        logService.record(admin.getUserId(), "USER_ROLE",
                "修改角色：" + user.getUserName() + " -> " + role, ip);
    }

    @Transactional
    public void deleteUser(Integer userId, SessionUser admin, String ip) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        if (userId.equals(admin.getUserId())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "不能删除当前登录的管理员账号");
        }
        long docs = documentMapper.selectCount(new QueryWrapper<Document>().eq("upload_user", userId));
        if (docs > 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "该用户已上传 " + docs + " 份文档，请先转移文档归属后再删除");
        }
        bookmarkMapper.delete(new QueryWrapper<Bookmark>().eq("user_id", userId));
        annotationMapper.delete(new QueryWrapper<Annotation>().eq("user_id", userId));
        operationLogMapper.delete(new QueryWrapper<OperationLog>().eq("user_id", userId));
        userMapper.deleteById(userId);
        tokenStore.removeByUser(userId);
        logService.record(admin.getUserId(), "USER_DELETE", "删除账号：" + user.getUserName(), ip);
    }

    public Map<String, Object> stats() {
        List<Document> docs = documentMapper.selectList(new QueryWrapper<Document>().ne("status", 4));
        long storage = 0;
        long weekly = 0;
        long archived = 0;
        long available = 0;
        LocalDateTime weekAgo = LocalDateTime.now().minusDays(7);
        for (Document doc : docs) {
            if (doc.getStatus() != null && doc.getStatus() == DocumentService.STATUS_ARCHIVED) {
                archived++;
            } else {
                available++;
            }
            if (doc.getFileSize() != null) {
                storage += doc.getFileSize();
            }
            if (doc.getUploadTime() != null && doc.getUploadTime().isAfter(weekAgo)) {
                weekly++;
            }
        }
        List<OcrRecord> ocr = ocrRecordMapper.selectList(new QueryWrapper<>());
        long ocrDocs = ocr.stream().map(OcrRecord::getDocId).distinct().count();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("docCount", docs.size());
        result.put("availableCount", available);
        result.put("archivedCount", archived);
        result.put("storageBytes", storage);
        result.put("weeklyUploads", weekly);
        result.put("ocrDocs", ocrDocs);
        result.put("userCount", userMapper.selectCount(new QueryWrapper<>()));
        result.put("categoryCount", categoryMapper.selectCount(new QueryWrapper<Category>()));
        result.put("tagCount", tagMapper.selectCount(new QueryWrapper<>()));
        return result;
    }

    private Map<String, Object> view(User user) {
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
}
