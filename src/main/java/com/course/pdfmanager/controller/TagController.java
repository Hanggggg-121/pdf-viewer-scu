package com.course.pdfmanager.controller;

import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import com.course.pdfmanager.common.IpUtil;
import com.course.pdfmanager.common.Result;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.common.UserContext;
import com.course.pdfmanager.dto.NameRequest;
import com.course.pdfmanager.dto.TagAssignRequest;
import com.course.pdfmanager.entity.Tag;
import com.course.pdfmanager.service.PermissionService;
import com.course.pdfmanager.service.TagService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class TagController {

    private final TagService tagService;
    private final PermissionService permissionService;

    @GetMapping("/api/tags")
    public Result<List<Map<String, Object>>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String sort) {
        return Result.ok(tagService.listWithCount(keyword, sort));
    }

    @PostMapping("/api/tags")
    public Result<Tag> add(@RequestBody NameRequest req, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireDocManager(user);
        String name = req.getName() != null ? req.getName() : req.getTagName();
        return Result.ok(tagService.add(name, user, IpUtil.clientIp(request)));
    }

    @PutMapping("/api/tags/{id}")
    public Result<Void> rename(@PathVariable Integer id, @RequestBody NameRequest req,
                               HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireDocManager(user);
        String name = req.getName() != null ? req.getName() : req.getTagName();
        tagService.rename(id, name, user, IpUtil.clientIp(request));
        return Result.ok();
    }

    @PostMapping("/api/tags/merge")
    public Result<Void> merge(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireDocManager(user);
        Integer sourceId = intValue(body.get("sourceId"));
        Integer targetId = intValue(body.get("targetId"));
        tagService.merge(sourceId, targetId, user, IpUtil.clientIp(request));
        return Result.ok();
    }

    @DeleteMapping("/api/tags/{id}")
    public Result<Void> delete(@PathVariable Integer id, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireDocManager(user);
        tagService.delete(id, user, IpUtil.clientIp(request));
        return Result.ok();
    }

    @PostMapping("/api/documents/{id}/tags")
    public Result<List<Tag>> assign(@PathVariable Integer id, @RequestBody TagAssignRequest req,
                                    HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.assertCan(user, "edit");
        return Result.ok(tagService.assign(id, req.getTagIds(), user, IpUtil.clientIp(request)));
    }

    @PostMapping("/api/documents/tags/batch")
    public Result<Map<String, Object>> batchAssign(@RequestBody Map<String, Object> body,
                                                   HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.assertCan(user, "edit");
        Object ids = body.get("docIds");
        if (!(ids instanceof List<?> list)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请选择需要打标的文档");
        }
        List<Integer> docIds = list.stream().filter(v -> v != null)
                .map(v -> Integer.valueOf(String.valueOf(v))).toList();
        Object tags = body.get("tagIds");
        List<Integer> tagIds = tags instanceof List<?> tagList ? tagList.stream().filter(v -> v != null)
                .map(v -> Integer.valueOf(String.valueOf(v))).toList() : List.of();
        tagService.batchAssign(docIds, tagIds, user, IpUtil.clientIp(request));
        return Result.ok(Map.of("count", docIds.size(), "tagCount", tagIds.size()));
    }

    private Integer intValue(Object value) {
        return value == null || String.valueOf(value).isBlank()
                ? null : Integer.valueOf(String.valueOf(value));
    }
}
