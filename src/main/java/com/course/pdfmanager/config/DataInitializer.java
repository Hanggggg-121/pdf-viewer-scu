package com.course.pdfmanager.config;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.course.pdfmanager.dao.CategoryMapper;
import com.course.pdfmanager.dao.PermissionMapper;
import com.course.pdfmanager.dao.TagMapper;
import com.course.pdfmanager.dao.UserMapper;
import com.course.pdfmanager.entity.Category;
import com.course.pdfmanager.entity.Permission;
import com.course.pdfmanager.entity.Tag;
import com.course.pdfmanager.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 首次启动初始化：三个演示账号、权限矩阵、初始分类与标签（幂等，可重复执行）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final UserMapper userMapper;
    private final PermissionMapper permissionMapper;
    private final CategoryMapper categoryMapper;
    private final TagMapper tagMapper;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.init.demo-accounts:true}")
    private boolean initDemo;

    @Override
    public void run(String... args) {
        if (!initDemo) {
            return;
        }
        seedPermissions();
        seedUsers();
        seedCategories();
        seedTags();
    }

    private void seedPermissions() {
        seedPermission("Admin", true, true, true);
        seedPermission("DocAdmin", true, true, true);
        seedPermission("GeneralUser", true, false, false);
    }

    private void seedPermission(String role, boolean download, boolean print, boolean edit) {
        Permission exists = permissionMapper.selectOne(new QueryWrapper<Permission>().eq("role", role));
        if (exists != null) {
            return;
        }
        Permission permission = new Permission();
        permission.setRole(role);
        permission.setCanDownload(download);
        permission.setCanPrint(print);
        permission.setCanEdit(edit);
        permissionMapper.insert(permission);
        log.info("初始化权限矩阵：{}", role);
    }

    private void seedUsers() {
        seedUser("admin", "Admin123!", "系统管理员", "Admin");
        seedUser("docadmin", "Doc12345!", "文档管理员", "DocAdmin");
        seedUser("reader", "Read12345!", "普通读者", "GeneralUser");
    }

    private void seedUser(String userName, String rawPassword, String realName, String role) {
        User exists = userMapper.selectOne(new QueryWrapper<User>().eq("user_name", userName));
        if (exists != null) {
            return;
        }
        User user = new User();
        user.setUserName(userName);
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setRealName(realName);
        user.setRole(role);
        user.setStatus(1);
        user.setCreateTime(LocalDateTime.now());
        userMapper.insert(user);
        log.info("初始化演示账号：{} / {}", userName, role);
    }

    private void seedCategories() {
        if (categoryMapper.selectCount(new QueryWrapper<>()) > 0) {
            return;
        }
        Category contract = insertCategory("合同制度", null);
        insertCategory("技术资料", null);
        insertCategory("业务报表", null);
        insertCategory("劳动合同", contract.getCatId());
        log.info("初始化分类：合同制度、技术资料、业务报表、劳动合同");
    }

    private Category insertCategory(String name, Integer parentId) {
        Category category = new Category();
        category.setCatName(name);
        category.setParentId(parentId);
        categoryMapper.insert(category);
        return category;
    }

    private void seedTags() {
        if (tagMapper.selectCount(new QueryWrapper<>()) > 0) {
            return;
        }
        for (String name : new String[]{"2026年度", "待复核", "内部资料"}) {
            Tag tag = new Tag();
            tag.setTagName(name);
            tagMapper.insert(tag);
        }
        log.info("初始化标签：2026年度、待复核、内部资料");
    }
}
