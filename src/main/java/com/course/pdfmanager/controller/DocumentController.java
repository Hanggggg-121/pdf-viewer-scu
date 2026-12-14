package com.course.pdfmanager.controller;

import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import com.course.pdfmanager.common.IpUtil;
import com.course.pdfmanager.common.PageResult;
import com.course.pdfmanager.common.Result;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.common.UserContext;
import com.course.pdfmanager.dto.DocumentVO;
import com.course.pdfmanager.dto.OcrStatus;
import com.course.pdfmanager.dto.SearchQuery;
import com.course.pdfmanager.dto.UpdateDocumentRequest;
import com.course.pdfmanager.entity.Document;
import com.course.pdfmanager.service.DocumentService;
import com.course.pdfmanager.service.CategoryService;
import com.course.pdfmanager.service.LogService;
import com.course.pdfmanager.service.OcrService;
import com.course.pdfmanager.service.PermissionService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentService documentService;
    private final OcrService ocrService;
    private final PermissionService permissionService;
    private final LogService logService;
    private final CategoryService categoryService;

    @PostMapping
    public Result<List<Map<String, Object>>> upload(
            @RequestParam(value = "files", required = false) MultipartFile[] files,
            @RequestParam(value = "file", required = false) MultipartFile single,
            @RequestParam(required = false) Integer categoryId,
            @RequestParam(required = false) List<Integer> tagIds,
            @RequestParam(required = false) List<String> tags,
            @RequestParam(required = false) String remark,
            HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.assertCan(user, "edit");
        List<MultipartFile> all = new java.util.ArrayList<>();
        if (files != null) {
            all.addAll(java.util.Arrays.asList(files));
        }
        if (single != null) {
            all.add(single);
        }
        if (all.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请选择要上传的 PDF 文件");
        }
        List<String> tagNames = tags;
        if (tagNames != null && tagNames.size() == 1 && tagNames.get(0) != null
                && tagNames.get(0).contains(",")) {
            tagNames = java.util.Arrays.asList(tagNames.get(0).split(","));
        }
        return Result.ok(documentService.upload(all.toArray(new MultipartFile[0]), categoryId, tagIds,
                tagNames, remark, user, IpUtil.clientIp(request)));
    }

    @GetMapping
    public Result<PageResult<DocumentVO>> list(SearchQuery query) {
        query.setMode("meta");
        return Result.ok(documentService.page(query, UserContext.get()));
    }

    @GetMapping("/{id}")
    public Result<DocumentVO> detail(@PathVariable Integer id) {
        return Result.ok(documentService.detail(id));
    }

    @PutMapping("/{id}")
    public Result<DocumentVO> update(@PathVariable Integer id, @RequestBody UpdateDocumentRequest req,
                                     HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.assertCan(user, "edit");
        return Result.ok(documentService.update(id, req.getFileName(), req.getCategoryId(), req.getTagIds(),
                user, IpUtil.clientIp(request)));
    }

    @PutMapping("/batch-category")
    public Result<Map<String, Object>> batchCategory(@RequestBody Map<String, Object> body,
                                                     HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireDocManager(user);
        Object ids = body.get("docIds");
        if (!(ids instanceof List<?> list)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请选择需要归类的文档");
        }
        List<Integer> docIds = list.stream().filter(v -> v != null)
                .map(v -> Integer.valueOf(String.valueOf(v))).toList();
        Object category = body.get("categoryId");
        Integer categoryId = category == null || String.valueOf(category).isBlank()
                ? null : Integer.valueOf(String.valueOf(category));
        categoryService.batchClassify(docIds, categoryId, user, IpUtil.clientIp(request));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", docIds.size());
        result.put("categoryId", categoryId);
        return Result.ok(result);
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Integer id, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireDocManager(user);
        documentService.delete(id, user, IpUtil.clientIp(request));
        return Result.ok();
    }

    @PutMapping("/{id}/archive")
    public Result<Map<String, Object>> archive(@PathVariable Integer id,
                                               @RequestParam(required = false) Boolean archived,
                                               HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireDocManager(user);
        int status = documentService.archive(id, archived, user, IpUtil.clientIp(request));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("docId", id);
        result.put("status", status);
        result.put("message", status == 3 ? "已归档" : "已解除归档");
        return Result.ok(result);
    }

    /** PDF.js 在线阅读取流（内联展示） */
    @GetMapping("/{id}/file")
    public ResponseEntity<byte[]> file(@PathVariable Integer id) {
        Document doc = documentService.docOrThrow(id);
        if (doc.getStatus() != null && doc.getStatus() == DocumentService.STATUS_ABNORMAL) {
            throw new BusinessException(ErrorCode.FILE_CORRUPTED, "PDF文档文件损坏，无法打开");
        }
        byte[] bytes = documentService.readFile(id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/pdf"))
                .header("Content-Disposition", inline(doc.getFileName()))
                .body(bytes);
    }

    @PostMapping("/{id}/read")
    public Result<Void> recordRead(@PathVariable Integer id, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        Document doc = documentService.docOrThrow(id);
        logService.record(user.getUserId(), "READ",
                "在线阅读：" + doc.getFileName(), IpUtil.clientIp(request));
        return Result.ok();
    }

    @GetMapping("/{id}/pages")
    public Result<Map<String, Object>> pages(@PathVariable Integer id) {
        DocumentVO vo = documentService.detail(id);
        if (vo.getStatus() != null && vo.getStatus() == DocumentService.STATUS_ABNORMAL) {
            throw new BusinessException(ErrorCode.FILE_CORRUPTED, "PDF文档文件损坏，无法打开");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("docId", vo.getDocId());
        result.put("fileName", vo.getFileName());
        result.put("pageCount", vo.getPageCount());
        result.put("url", "/api/documents/" + id + "/file");
        result.put("hasOcrText", ocrService.hasText(id));
        return Result.ok(result);
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable Integer id, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        checkPermission(user, "download", id, request);
        Document doc = documentService.docOrThrow(id);
        byte[] bytes = documentService.readFile(id);
        logService.record(user.getUserId(), "DOWNLOAD", "下载文档：" + doc.getFileName(), IpUtil.clientIp(request));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/pdf"))
                .header("Content-Disposition", attachment(doc.getFileName()))
                .body(bytes);
    }

    @PostMapping("/batch-download")
    public ResponseEntity<byte[]> batchDownload(@RequestBody Map<String, Object> body,
                                                HttpServletRequest request) throws IOException {
        SessionUser user = UserContext.get();
        permissionService.assertCan(user, "download");
        Object ids = body.get("docIds");
        if (!(ids instanceof List<?> list) || list.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请选择需要下载的文档");
        }
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(out)) {
            int index = 1;
            for (Object value : list) {
                Integer docId = Integer.valueOf(String.valueOf(value));
                Document doc = documentService.docOrThrow(docId);
                if (doc.getStatus() != null && doc.getStatus() != DocumentService.STATUS_AVAILABLE) {
                    continue;
                }
                byte[] bytes = documentService.readFile(docId);
                String name = doc.getFileName() == null ? "document-" + docId + ".pdf" : doc.getFileName();
                name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
                String entryName = index++ + "-" + name;
                zip.putNextEntry(new java.util.zip.ZipEntry(entryName));
                zip.write(bytes);
                zip.closeEntry();
            }
        }
        logService.record(user.getUserId(), "BATCH_DOWNLOAD",
                "批量下载 " + list.size() + " 份文档", IpUtil.clientIp(request));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/zip"))
                .header("Content-Disposition", "attachment; filename=\"documents.zip\"")
                .body(out.toByteArray());
    }

    @PostMapping("/batch-archive")
    public Result<Map<String, Object>> batchArchive(@RequestBody Map<String, Object> body,
                                                    HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.requireDocManager(user);
        Object ids = body.get("docIds");
        if (!(ids instanceof List<?> list)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请选择需要归档的文档");
        }
        List<Integer> docIds = list.stream().filter(v -> v != null)
                .map(v -> Integer.valueOf(String.valueOf(v))).toList();
        Object archived = body.get("archived");
        Boolean toArchive = archived == null ? Boolean.TRUE : Boolean.valueOf(String.valueOf(archived));
        return Result.ok(documentService.batchArchive(docIds, toArchive, user, IpUtil.clientIp(request)));
    }

    @PostMapping("/{id}/print")
    public Result<Map<String, Object>> print(@PathVariable Integer id,
                                             @RequestBody(required = false) Map<String, Object> body,
                                             HttpServletRequest request) {
        SessionUser user = UserContext.get();
        checkPermission(user, "print", id, request);
        Document doc = documentService.docOrThrow(id);
        String pageRange = body == null || body.get("pageRange") == null ? ""
                : String.valueOf(body.get("pageRange")).trim();
        int copies = 1;
        if (body != null && body.get("copies") instanceof Number number) {
            copies = Math.max(1, Math.min(99, number.intValue()));
        }
        List<Integer> pages = parsePageRange(pageRange, doc.getPageCount());
        if (pages.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "打印页码范围不合法，请使用 1-5 或 1,3,5 形式");
        }
        logService.record(user.getUserId(), "PRINT",
                "打印文档：" + doc.getFileName() + "，页码 " + pageRange + "，份数 " + copies,
                IpUtil.clientIp(request));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("allowed", true);
        result.put("fileName", doc.getFileName());
        result.put("pageCount", doc.getPageCount());
        result.put("pages", pages);
        result.put("copies", copies);
        result.put("url", "/api/documents/" + id + "/file");
        return Result.ok(result);
    }

    private List<Integer> parsePageRange(String range, Integer pageCount) {
        List<Integer> pages = new java.util.ArrayList<>();
        int total = pageCount == null || pageCount < 1 ? 0 : pageCount;
        if (total == 0) {
            return pages;
        }
        if (range == null || range.isBlank()) {
            for (int i = 1; i <= total; i++) {
                pages.add(i);
            }
            return pages;
        }
        try {
            for (String part : range.split(",")) {
                String item = part.trim();
                if (item.isEmpty()) {
                    continue;
                }
                if (item.contains("-")) {
                    String[] bounds = item.split("-");
                    int from = Integer.parseInt(bounds[0].trim());
                    int to = Integer.parseInt(bounds[1].trim());
                    for (int i = Math.max(1, from); i <= Math.min(total, to); i++) {
                        if (!pages.contains(i)) {
                            pages.add(i);
                        }
                    }
                } else {
                    int page = Integer.parseInt(item);
                    if (page >= 1 && page <= total && !pages.contains(page)) {
                        pages.add(page);
                    }
                }
            }
        } catch (Exception e) {
            return new java.util.ArrayList<>();
        }
        return pages;
    }

    @PostMapping("/{id}/ocr")
    public Result<OcrStatus> ocr(@PathVariable Integer id,
                                 @RequestBody(required = false) Map<String, Object> body,
                                 HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.assertCan(user, "edit");
        Integer pageFrom = body == null ? null : intValue(body.get("pageFrom"));
        Integer pageTo = body == null ? null : intValue(body.get("pageTo"));
        return Result.ok(ocrService.trigger(id, user.getUserId(), pageFrom, pageTo, IpUtil.clientIp(request)));
    }

    @GetMapping("/{id}/ocr")
    public Result<OcrStatus> ocrStatus(@PathVariable Integer id) {
        return Result.ok(ocrService.status(id));
    }

    @PostMapping("/{id}/ocr/cancel")
    public Result<OcrStatus> cancelOcr(@PathVariable Integer id, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.assertCan(user, "edit");
        ocrService.cancel(id);
        logService.record(user.getUserId(), "OCR_CANCEL", "请求取消OCR：docId=" + id, IpUtil.clientIp(request));
        return Result.ok(ocrService.status(id));
    }

    @GetMapping("/ocr/tasks")
    public Result<List<OcrStatus>> ocrTasks() {
        SessionUser user = UserContext.get();
        permissionService.assertCan(user, "edit");
        return Result.ok(ocrService.tasks());
    }

    @GetMapping("/{id}/ocr/text")
    public ResponseEntity<byte[]> ocrText(@PathVariable Integer id, HttpServletRequest request) {
        SessionUser user = UserContext.get();
        permissionService.assertCan(user, "edit");
        byte[] content = ocrService.exportText(id).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "plain", StandardCharsets.UTF_8))
                .header("Content-Disposition", "attachment; filename=\"ocr-" + id + ".txt\"")
                .body(content);
    }

    private Integer intValue(Object value) {
        return value == null || String.valueOf(value).isBlank()
                ? null : Integer.valueOf(String.valueOf(value));
    }

    private void checkPermission(SessionUser user, String action, Integer docId, HttpServletRequest request) {
        try {
            permissionService.assertCan(user, action);
            Document doc = documentService.docOrThrow(docId);
            if (doc.getStatus() == null || doc.getStatus() != DocumentService.STATUS_AVAILABLE) {
                String state = switch (doc.getStatus() == null ? 0 : doc.getStatus()) {
                    case DocumentService.STATUS_ARCHIVED -> "归档";
                    case DocumentService.STATUS_LOCKED -> "锁定";
                    case DocumentService.STATUS_ABNORMAL -> "异常";
                    default -> "不可用";
                };
                throw new BusinessException(ErrorCode.PARAM_INVALID, "文档状态不可用（" + state + "），无法执行该操作");
            }
        } catch (BusinessException e) {
            logService.record(user.getUserId(), "PERMISSION_DENIED",
                    action + " 拒绝：docId=" + docId + "，" + e.getMessage(), IpUtil.clientIp(request));
            throw e;
        }
    }

    private String inline(String fileName) {
        return "inline; filename=\"" + encode(fileName) + "\"; filename*=UTF-8''" + encode(fileName);
    }

    private String attachment(String fileName) {
        return "attachment; filename=\"" + encode(fileName) + "\"; filename*=UTF-8''" + encode(fileName);
    }

    private String encode(String fileName) {
        String safe = fileName == null ? "document.pdf" : fileName;
        return URLEncoder.encode(safe, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
