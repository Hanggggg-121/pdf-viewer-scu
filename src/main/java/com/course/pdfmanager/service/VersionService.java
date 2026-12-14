package com.course.pdfmanager.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import com.course.pdfmanager.common.PdfUtil;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.dao.DocVersionMapper;
import com.course.pdfmanager.dao.DocumentMapper;
import com.course.pdfmanager.dao.OcrRecordMapper;
import com.course.pdfmanager.dao.UserMapper;
import com.course.pdfmanager.dto.PdfInfo;
import com.course.pdfmanager.dto.RollbackRequest;
import com.course.pdfmanager.entity.DocVersion;
import com.course.pdfmanager.entity.Document;
import com.course.pdfmanager.entity.OcrRecord;
import com.course.pdfmanager.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class VersionService {

    private final DocumentMapper documentMapper;
    private final DocVersionMapper docVersionMapper;
    private final OcrRecordMapper ocrRecordMapper;
    private final UserMapper userMapper;
    private final FileStorageService fileStorageService;
    private final LogService logService;

    @Value("${app.upload.max-size-mb:200}")
    private int maxSizeMb;

    public List<Map<String, Object>> list(Integer docId) {
        Document doc = documentMapper.selectById(docId);
        if (doc == null || (doc.getStatus() != null && doc.getStatus() == DocumentService.STATUS_DELETED)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档不存在");
        }
        List<DocVersion> versions = docVersionMapper.selectList(new QueryWrapper<DocVersion>()
                .eq("doc_id", docId).orderByDesc("version_no"));
        List<Map<String, Object>> result = new ArrayList<>();
        int currentNo = versions.isEmpty() ? 0 : versions.get(0).getVersionNo();
        for (DocVersion version : versions) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("versionId", version.getVersionId());
            item.put("docId", version.getDocId());
            item.put("versionNo", version.getVersionNo());
            item.put("changeTime", version.getChangeTime());
            item.put("changeNote", version.getChangeNote());
            item.put("changeUser", version.getChangeUser());
            item.put("current", version.getVersionNo() == currentNo);
            try {
                item.put("fileSize", java.nio.file.Files.size(
                        com.course.pdfmanager.common.AppPaths.resolve(version.getFilePath())));
            } catch (Exception ignored) {
                item.put("fileSize", 0L);
            }
            User user = userMapper.selectById(version.getChangeUser());
            item.put("changeUserName", user == null ? "未知"
                    : (StringUtils.hasText(user.getRealName()) ? user.getRealName() : user.getUserName()));
            result.add(item);
        }
        return result;
    }

    @Transactional
    public Map<String, Object> upload(Integer docId, MultipartFile file, String note, SessionUser user, String ip) throws IOException {
        Document doc = documentMapper.selectById(docId);
        if (doc == null || (doc.getStatus() != null && doc.getStatus() == DocumentService.STATUS_DELETED)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档不存在");
        }
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请选择新版本 PDF 文件");
        }
        if (!StringUtils.hasText(note)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请填写版本变更说明");
        }
        if (!file.getOriginalFilename().toLowerCase().endsWith(".pdf")) {
            throw new BusinessException(ErrorCode.FILE_CORRUPTED, "仅支持PDF格式文件上传");
        }
        byte[] bytes = file.getBytes();
        if (bytes.length > (long) maxSizeMb * 1024 * 1024) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE, "文件大小超出上限（" + maxSizeMb + "MB）");
        }
        if (!(bytes.length > 4 && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F')) {
            throw new BusinessException(ErrorCode.FILE_CORRUPTED, "文件头校验失败，仅支持PDF格式文件上传");
        }

        int nextNo = nextVersionNo(docId);
        String storedPath = fileStorageService.saveVersion(bytes, docId, nextNo);

        DocVersion version = new DocVersion();
        version.setDocId(docId);
        version.setVersionNo(nextNo);
        version.setFilePath(storedPath);
        version.setChangeUser(user.getUserId());
        version.setChangeTime(LocalDateTime.now());
        version.setChangeNote(StringUtils.hasText(note) ? note.trim() : "上传新版本");
        docVersionMapper.insert(version);

        applyFileToDocument(doc, bytes, storedPath);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("versionId", version.getVersionId());
        result.put("versionNo", nextNo);
        result.put("fileName", doc.getFileName());
        result.put("pageCount", doc.getPageCount());
        logService.record(user.getUserId(), "VERSION_UPLOAD",
                "上传新版本 v" + nextNo + "：" + doc.getFileName(), ip);
        return result;
    }

    @Transactional
    public Map<String, Object> rollback(RollbackRequest req, SessionUser user, String ip) throws IOException {
        if (req.getDocId() == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "缺少文档编号");
        }
        Document doc = documentMapper.selectById(req.getDocId());
        if (doc == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档不存在");
        }
        DocVersion target = null;
        if (req.getVersionId() != null) {
            target = docVersionMapper.selectById(req.getVersionId());
        }
        if (target == null && req.getVersionNo() != null) {
            target = docVersionMapper.selectOne(new QueryWrapper<DocVersion>()
                    .eq("doc_id", doc.getDocId()).eq("version_no", req.getVersionNo()));
        }
        if (target == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "目标版本不存在");
        }

        byte[] bytes = fileStorageService.read(target.getFilePath());
        int nextNo = nextVersionNo(doc.getDocId());
        String storedPath = fileStorageService.saveVersion(bytes, doc.getDocId(), nextNo);

        DocVersion version = new DocVersion();
        version.setDocId(doc.getDocId());
        version.setVersionNo(nextNo);
        version.setFilePath(storedPath);
        version.setChangeUser(user.getUserId());
        version.setChangeTime(LocalDateTime.now());
        version.setChangeNote("回溯至 v" + target.getVersionNo() + "（历史版本全部保留）");
        docVersionMapper.insert(version);

        applyFileToDocument(doc, bytes, storedPath);

        logService.record(user.getUserId(), "VERSION_ROLLBACK",
                "版本回溯：" + doc.getFileName() + " 回溯至 v" + target.getVersionNo() + "，生成 v" + nextNo, ip);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("versionId", version.getVersionId());
        result.put("versionNo", nextNo);
        result.put("sourceVersionNo", target.getVersionNo());
        result.put("pageCount", doc.getPageCount());
        return result;
    }

    public byte[] readVersionFile(Integer versionId) {
        DocVersion version = docVersionMapper.selectById(versionId);
        if (version == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "版本不存在");
        }
        Document doc = documentMapper.selectById(version.getDocId());
        if (doc == null || (doc.getStatus() != null && doc.getStatus() != DocumentService.STATUS_AVAILABLE)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "文档当前状态不可预览历史版本");
        }
        return fileStorageService.read(version.getFilePath());
    }

    private int nextVersionNo(Integer docId) {
        DocVersion last = docVersionMapper.selectOne(new QueryWrapper<DocVersion>()
                .eq("doc_id", docId).orderByDesc("version_no").last("limit 1"));
        return last == null ? 1 : last.getVersionNo() + 1;
    }

    /**
     * 新文件生效：更新文档主记录，并刷新全文检索用的逐页文本。
     */
    private void applyFileToDocument(Document doc, byte[] bytes, String storedPath) {
        PdfInfo info = new PdfInfo();
        boolean parsed = true;
        try {
            info = PdfUtil.parse(bytes);
        } catch (Exception e) {
            parsed = false;
            log.warn("新版本 PDF 解析失败: docId={}", doc.getDocId(), e);
        }
        doc.setFilePath(storedPath);
        doc.setFileSize((long) bytes.length);
        doc.setMd5(org.springframework.util.DigestUtils.md5DigestAsHex(bytes));
        doc.setPageCount(parsed ? info.getPageCount() : 0);
        doc.setStatus(parsed ? DocumentService.STATUS_AVAILABLE : DocumentService.STATUS_ABNORMAL);
        doc.setMeta(parsed ? info.toMetaJson() : "{\"error\":\"PDF解析失败，文件可能已损坏\"}");
        documentMapper.updateById(doc);

        ocrRecordMapper.delete(new QueryWrapper<OcrRecord>().eq("doc_id", doc.getDocId()));
        if (parsed) {
            for (Map.Entry<Integer, String> entry : info.getPageTexts().entrySet()) {
                String text = entry.getValue();
                if (text == null || text.isBlank()) {
                    continue;
                }
                OcrRecord record = new OcrRecord();
                record.setDocId(doc.getDocId());
                record.setPageNo(entry.getKey());
                record.setText(text.length() > 20000 ? text.substring(0, 20000) : text);
                record.setOcrTime(LocalDateTime.now());
                ocrRecordMapper.insert(record);
            }
        }
    }
}
