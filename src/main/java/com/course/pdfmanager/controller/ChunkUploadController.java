package com.course.pdfmanager.controller;

import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import com.course.pdfmanager.common.IpUtil;
import com.course.pdfmanager.common.Result;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.common.UserContext;
import com.course.pdfmanager.service.ChunkUploadService;
import com.course.pdfmanager.service.PermissionService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 分片上传接口：初始化 → 逐片上传 → 合并入库；已上传分片保留，支持断点续传。
 */
@RestController
@RequestMapping("/api/documents/chunks")
@RequiredArgsConstructor
public class ChunkUploadController {

    private final ChunkUploadService chunkUploadService;
    private final PermissionService permissionService;

    @PostMapping
    public Result<Map<String, Object>> init(@RequestBody Map<String, Object> body) {
        permissionService.assertCan(UserContext.get(), "edit");
        String hash = body.get("hash") != null ? str(body.get("hash")) : str(body.get("md5"));
        return Result.ok(chunkUploadService.init(str(body.get("fileName")), lng(body.get("fileSize")), hash));
    }

    @GetMapping("/{uploadId}")
    public Result<Map<String, Object>> status(@PathVariable String uploadId) {
        permissionService.assertCan(UserContext.get(), "edit");
        return Result.ok(chunkUploadService.status(uploadId));
    }

    @PostMapping("/{uploadId}/{index}")
    public Result<Map<String, Object>> chunk(@PathVariable String uploadId, @PathVariable int index,
                                             @RequestParam("chunk") MultipartFile chunk) {
        permissionService.assertCan(UserContext.get(), "edit");
        return Result.ok(chunkUploadService.saveChunk(uploadId, index, chunk));
    }

    @PostMapping("/{uploadId}/complete")
    public Result<Map<String, Object>> complete(@PathVariable String uploadId,
                                                @RequestBody Map<String, Object> body,
                                                HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.assertCan(user, "edit");
        List<Integer> tagIds = new ArrayList<>();
        Object rawIds = body.get("tagIds");
        if (rawIds instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Number number) {
                    tagIds.add(number.intValue());
                }
            }
        }
        List<String> tagNames = new ArrayList<>();
        Object rawNames = body.get("tags");
        if (rawNames instanceof List<?> list) {
            for (Object item : list) {
                if (item != null) {
                    tagNames.add(String.valueOf(item));
                }
            }
        }
        return Result.ok(chunkUploadService.complete(uploadId, str(body.get("fileName")),
                lng(body.get("fileSize")), str(body.get("md5")), intObj(body.get("categoryId")),
                tagIds, tagNames, str(body.get("remark")), user, IpUtil.clientIp(request)));
    }

    @DeleteMapping("/{uploadId}")
    public Result<Void> cancel(@PathVariable String uploadId) {
        permissionService.assertCan(UserContext.get(), "edit");
        chunkUploadService.cancel(uploadId);
        return Result.ok();
    }

    private String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private long lng(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "文件大小不合法");
        }
    }

    private Integer intObj(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (Exception e) {
            return null;
        }
    }
}
