package com.course.pdfmanager.controller;

import com.course.pdfmanager.common.IpUtil;
import com.course.pdfmanager.common.Result;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.common.UserContext;
import com.course.pdfmanager.dto.NameRequest;
import com.course.pdfmanager.entity.Category;
import com.course.pdfmanager.service.CategoryService;
import com.course.pdfmanager.service.PermissionService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/categories")
@RequiredArgsConstructor
public class CategoryController {

    private final CategoryService categoryService;
    private final PermissionService permissionService;

    @GetMapping
    public Result<List<Category>> list() {
        return Result.ok(categoryService.list());
    }

    @PostMapping
    public Result<Category> add(@RequestBody NameRequest req, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireDocManager(user);
        String name = req.getName() != null ? req.getName() : req.getCatName();
        return Result.ok(categoryService.add(name, req.getParentId(), user, IpUtil.clientIp(request)));
    }

    @PutMapping("/{id}")
    public Result<Void> rename(@PathVariable Integer id, @RequestBody NameRequest req, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireDocManager(user);
        String name = req.getName() != null ? req.getName() : req.getCatName();
        categoryService.rename(id, name, user, IpUtil.clientIp(request));
        return Result.ok();
    }

    @PutMapping("/{id}/move")
    public Result<Void> move(@PathVariable Integer id, @RequestBody Map<String, Object> body,
                             HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireDocManager(user);
        Object parent = body.get("parentId");
        Integer parentId = parent == null || String.valueOf(parent).isBlank()
                ? null : Integer.valueOf(String.valueOf(parent));
        categoryService.move(id, parentId, user, IpUtil.clientIp(request));
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Integer id, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireDocManager(user);
        categoryService.delete(id, user, IpUtil.clientIp(request));
        return Result.ok();
    }
}
