package com.course.pdfmanager.controller;

import com.course.pdfmanager.common.IpUtil;
import com.course.pdfmanager.common.Result;
import com.course.pdfmanager.common.UserContext;
import com.course.pdfmanager.dto.RollbackRequest;
import com.course.pdfmanager.service.PermissionService;
import com.course.pdfmanager.service.VersionService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/versions")
@RequiredArgsConstructor
public class VersionController {

    private final VersionService versionService;
    private final PermissionService permissionService;

    @GetMapping("/{docId}")
    public Result<List<Map<String, Object>>> list(@PathVariable Integer docId) {
        return Result.ok(versionService.list(docId));
    }

    @GetMapping("/{versionId}/file")
    public org.springframework.http.ResponseEntity<byte[]> preview(@PathVariable Integer versionId) {
        permissionService.assertCan(UserContext.get(), "download");
        byte[] bytes = versionService.readVersionFile(versionId);
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .header("Content-Disposition", "inline; filename=\"version-" + versionId + ".pdf\"")
                .body(bytes);
    }

    @GetMapping("/{versionId}/download")
    public org.springframework.http.ResponseEntity<byte[]> download(@PathVariable Integer versionId) {
        permissionService.assertCan(UserContext.get(), "download");
        byte[] bytes = versionService.readVersionFile(versionId);
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .header("Content-Disposition", "attachment; filename=\"version-" + versionId + ".pdf\"")
                .body(bytes);
    }

    @PostMapping("/upload")
    public Result<Map<String, Object>> upload(@RequestParam Integer docId,
                                              @RequestParam("file") MultipartFile file,
                                              @RequestParam(required = false) String note,
                                              HttpServletRequest request) throws IOException {
        permissionService.assertCan(UserContext.get(), "edit");
        return Result.ok(versionService.upload(docId, file, note, UserContext.get(), IpUtil.clientIp(request)));
    }

    @PostMapping("/rollback")
    public Result<Map<String, Object>> rollback(@RequestBody RollbackRequest req,
                                                HttpServletRequest request) throws IOException {
        permissionService.assertCan(UserContext.get(), "edit");
        return Result.ok(versionService.rollback(req, UserContext.get(), IpUtil.clientIp(request)));
    }
}
