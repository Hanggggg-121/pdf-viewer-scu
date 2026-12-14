package com.course.pdfmanager.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.dao.PermissionMapper;
import com.course.pdfmanager.entity.Permission;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 角色权限矩阵：Admin / DocAdmin / GeneralUser。
 */
@Service
@RequiredArgsConstructor
public class PermissionService {

    public static final String ROLE_ADMIN = "Admin";
    public static final String ROLE_DOC_ADMIN = "DocAdmin";
    public static final String ROLE_GENERAL = "GeneralUser";

    private final PermissionMapper permissionMapper;

    public List<Permission> list() {
        return permissionMapper.selectList(new QueryWrapper<Permission>().orderByAsc("perm_id"));
    }

    public Permission ofRole(String role) {
        return permissionMapper.selectOne(new QueryWrapper<Permission>().eq("role", role));
    }

    public boolean can(String role, String action) {
        Permission p = ofRole(role);
        if (p == null) {
            return false;
        }
        return switch (action) {
            case "download" -> Boolean.TRUE.equals(p.getCanDownload());
            case "print" -> Boolean.TRUE.equals(p.getCanPrint());
            case "edit" -> Boolean.TRUE.equals(p.getCanEdit());
            default -> false;
        };
    }

    public void assertCan(SessionUser user, String action) {
        if (!can(user.getRole(), action)) {
            String label = switch (action) {
                case "download" -> "下载";
                case "print" -> "打印";
                case "edit" -> "编辑";
                default -> action;
            };
            throw new BusinessException(ErrorCode.NO_PERMISSION, "当前角色无" + label + "权限，操作已拒绝");
        }
    }

    public void requireAdmin(SessionUser user) {
        if (!ROLE_ADMIN.equals(user.getRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅管理员可执行该操作");
        }
    }

    public void requireDocManager(SessionUser user) {
        if (!ROLE_ADMIN.equals(user.getRole()) && !ROLE_DOC_ADMIN.equals(user.getRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅管理员或文档管理员可执行该操作");
        }
    }

    public void update(Permission permission) {
        Permission existing = ofRole(permission.getRole());
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "角色不存在：" + permission.getRole());
        }
        existing.setCanDownload(Boolean.TRUE.equals(permission.getCanDownload()));
        existing.setCanPrint(Boolean.TRUE.equals(permission.getCanPrint()));
        existing.setCanEdit(Boolean.TRUE.equals(permission.getCanEdit()));
        permissionMapper.updateById(existing);
    }
}
