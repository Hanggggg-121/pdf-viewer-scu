package com.course.pdfmanager.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import com.course.pdfmanager.common.PageResult;
import com.course.pdfmanager.common.PdfUtil;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.dao.AnnotationMapper;
import com.course.pdfmanager.dao.BookmarkMapper;
import com.course.pdfmanager.dao.CategoryMapper;
import com.course.pdfmanager.dao.DocTagMapper;
import com.course.pdfmanager.dao.DocVersionMapper;
import com.course.pdfmanager.dao.DocumentMapper;
import com.course.pdfmanager.dao.OcrRecordMapper;
import com.course.pdfmanager.dao.TagMapper;
import com.course.pdfmanager.dao.UserMapper;
import com.course.pdfmanager.dto.DocumentVO;
import com.course.pdfmanager.dto.PdfInfo;
import com.course.pdfmanager.dto.SearchQuery;
import com.course.pdfmanager.entity.Annotation;
import com.course.pdfmanager.entity.Bookmark;
import com.course.pdfmanager.entity.Category;
import com.course.pdfmanager.entity.DocTag;
import com.course.pdfmanager.entity.DocVersion;
import com.course.pdfmanager.entity.Document;
import com.course.pdfmanager.entity.OcrRecord;
import com.course.pdfmanager.entity.Tag;
import com.course.pdfmanager.entity.User;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.DigestUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentService {

    public static final int STATUS_AVAILABLE = 1;
    public static final int STATUS_LOCKED = 2;
    public static final int STATUS_ARCHIVED = 3;
    public static final int STATUS_DELETED = 4;
    public static final int STATUS_ABNORMAL = 5;

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DocumentMapper documentMapper;
    private final DocVersionMapper docVersionMapper;
    private final DocTagMapper docTagMapper;
    private final TagMapper tagMapper;
    private final CategoryMapper categoryMapper;
    private final UserMapper userMapper;
    private final OcrRecordMapper ocrRecordMapper;
    private final BookmarkMapper bookmarkMapper;
    private final AnnotationMapper annotationMapper;
    private final FileStorageService fileStorageService;
    private final OcrService ocrService;
    private final LogService logService;
    private final ObjectMapper objectMapper;

    @Value("${app.upload.max-size-mb:200}")
    private int maxSizeMb;

    @Value("${app.upload.batch-max-size-mb:1000}")
    private int batchMaxSizeMb;

    @Value("${app.upload.max-file-count:20}")
    private int maxFileCount;

    @Value("${app.ocr.enabled:true}")
    private boolean ocrEnabled;

    // ---------------------------------------------------------------- 上传

    @Transactional
    public List<Map<String, Object>> upload(MultipartFile[] files, Integer categoryId, List<Integer> tagIds,
                                            List<String> tagNames, String remark, SessionUser user, String ip) {
        if (files == null || files.length == 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请选择要上传的 PDF 文件");
        }
        if (files.length > maxFileCount) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "单次最多上传 " + maxFileCount + " 个文件，请分批上传");
        }
        List<Map<String, Object>> results = new ArrayList<>();
        long totalBytes = 0;
        for (MultipartFile file : files) {
            totalBytes += file.getSize();
        }
        if (totalBytes > (long) batchMaxSizeMb * 1024 * 1024) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE,
                    "批量上传总大小超出上限（" + batchMaxSizeMb + "MB），请分批上传");
        }
        int success = 0;
        for (MultipartFile file : files) {
            Map<String, Object> item = new LinkedHashMap<>();
            String original = file.getOriginalFilename() == null ? "未命名.pdf" : file.getOriginalFilename();
            item.put("fileName", original);
            try {
                Map<String, Object> one = handleSingle(file, categoryId, tagIds, tagNames, remark, user, ip);
                item.putAll(one);
                if (Boolean.TRUE.equals(one.get("success"))) {
                    success++;
                }
            } catch (BusinessException e) {
                item.put("success", false);
                item.put("code", e.getCode());
                item.put("message", e.getMessage());
            } catch (Exception e) {
                log.warn("上传文件失败: {}", original, e);
                item.put("success", false);
                item.put("code", ErrorCode.STORAGE_FAILED);
                item.put("message", "文件处理失败：" + e.getMessage());
            }
            results.add(item);
        }
        logService.record(user.getUserId(), "UPLOAD",
                "批量上传 " + files.length + " 个文件，成功 " + success + " 个", ip);
        return results;
    }

    private Map<String, Object> handleSingle(MultipartFile file, Integer categoryId, List<Integer> tagIds,
                                             List<String> tagNames, String remark,
                                             SessionUser user, String ip) throws IOException {
        if (file.isEmpty()) {
            throw new BusinessException(ErrorCode.FILE_CORRUPTED, "文件内容为空，请重新选择");
        }
        String original = StringUtils.cleanPath(Objects.requireNonNull(file.getOriginalFilename()));
        return saveBytes(file.getBytes(), original, categoryId, tagIds, tagNames, remark, user, ip);
    }

    /** 校验并入库一个完整 PDF 字节流；普通上传、批量上传与分片合并共用。 */
    public Map<String, Object> saveBytes(byte[] bytes, String originalName, Integer categoryId,
                                         List<Integer> tagIds, List<String> tagNames, String remark,
                                         SessionUser user, String ip) {
        Map<String, Object> item = new LinkedHashMap<>();
        String original = StringUtils.cleanPath(StringUtils.hasText(originalName) ? originalName : "未命名.pdf");
        if (original.contains("..")) {
            throw new BusinessException(ErrorCode.FILE_CORRUPTED, "文件名不合法");
        }
        if (!original.toLowerCase().endsWith(".pdf")) {
            throw new BusinessException(ErrorCode.FILE_CORRUPTED, "仅支持PDF格式文件上传");
        }
        long limit = (long) maxSizeMb * 1024 * 1024;
        if (bytes.length > limit) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE, "文件大小超出上限（" + maxSizeMb + "MB），请调整");
        }
        if (!isPdf(bytes)) {
            throw new BusinessException(ErrorCode.FILE_CORRUPTED, "文件头校验失败，仅支持PDF格式文件上传");
        }
        String md5 = DigestUtils.md5DigestAsHex(bytes);
        Document existing = documentMapper.selectOne(new QueryWrapper<Document>()
                .eq("md5", md5).ne("status", STATUS_DELETED).last("limit 1"));
        if (existing != null) {
            item.put("success", false);
            item.put("code", ErrorCode.DUPLICATE);
            item.put("message", "文件已存在（MD5 重复）：" + existing.getFileName() + "，请通过版本上传生成新版本");
            item.put("existingDocId", existing.getDocId());
            return item;
        }

        String storedPath = fileStorageService.saveOriginal(bytes, md5);

        PdfInfo info = new PdfInfo();
        boolean parsed = true;
        try {
            info = PdfUtil.parse(bytes);
        } catch (Exception e) {
            parsed = false;
            log.warn("PDF 解析失败: {}", original, e);
        }

        Document doc = new Document();
        doc.setFileName(original);
        doc.setFilePath(storedPath);
        doc.setFileSize((long) bytes.length);
        doc.setMd5(md5);
        doc.setCategoryId(categoryId);
        doc.setUploadUser(user.getUserId());
        doc.setUploadTime(LocalDateTime.now());
        doc.setPageCount(parsed ? info.getPageCount() : 0);
        doc.setStatus(parsed ? STATUS_AVAILABLE : STATUS_ABNORMAL);
        doc.setMeta(buildMeta(info, parsed, remark));
        documentMapper.insert(doc);

        DocVersion version = new DocVersion();
        version.setDocId(doc.getDocId());
        version.setVersionNo(1);
        version.setFilePath(storedPath);
        version.setChangeUser(user.getUserId());
        version.setChangeTime(LocalDateTime.now());
        version.setChangeNote("初始上传");
        docVersionMapper.insert(version);

        List<Integer> resolvedTagIds = resolveTags(tagIds, tagNames);
        if (!resolvedTagIds.isEmpty()) {
            saveTags(doc.getDocId(), resolvedTagIds);
        }
        if (parsed) {
            savePageTexts(doc.getDocId(), info);
        }

        item.put("success", true);
        item.put("message", parsed ? "上传成功" : "PDF 解析失败，已标记为异常文档，不进入可用列表");
        item.put("docId", doc.getDocId());
        item.put("pageCount", doc.getPageCount());
        item.put("status", doc.getStatus());

        if (parsed && ocrEnabled && allPagesBlank(info) && info.getPageCount() > 0) {
            try {
                ocrService.trigger(doc.getDocId(), user.getUserId(), ip);
            } catch (Exception e) {
                log.warn("自动触发 OCR 失败: docId={}", doc.getDocId(), e);
            }
        }
        return item;
    }

    /** 标签既支持标签编号，也支持接口约定的字符串标签名（不存在时自动建档）。 */
    private List<Integer> resolveTags(List<Integer> tagIds, List<String> tagNames) {
        List<Integer> ids = new ArrayList<>();
        if (tagIds != null) {
            for (Integer id : tagIds) {
                if (id != null && tagMapper.selectById(id) != null && !ids.contains(id)) {
                    ids.add(id);
                }
            }
        }
        if (tagNames != null) {
            for (String raw : tagNames) {
                if (!StringUtils.hasText(raw)) {
                    continue;
                }
                String name = raw.trim();
                if (name.length() > 20) {
                    name = name.substring(0, 20);
                }
                Tag tag = tagMapper.selectOne(new QueryWrapper<Tag>().eq("tag_name", name).last("limit 1"));
                if (tag == null) {
                    tag = new Tag();
                    tag.setTagName(name);
                    tagMapper.insert(tag);
                }
                if (!ids.contains(tag.getTagId())) {
                    ids.add(tag.getTagId());
                }
            }
        }
        return ids;
    }

    private String buildMeta(PdfInfo info, boolean parsed, String remark) {
        Map<String, Object> meta = new LinkedHashMap<>();
        if (parsed && StringUtils.hasText(info.toMetaJson())) {
            try {
                meta = objectMapper.readValue(info.toMetaJson(),
                        new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() { });
            } catch (Exception ignored) {
                // 元数据解析失败不影响主流程
            }
        }
        if (!parsed) {
            meta.put("error", "PDF解析失败，文件可能已损坏");
        }
        if (StringUtils.hasText(remark)) {
            meta.put("remark", remark.trim());
        }
        try {
            return objectMapper.writeValueAsString(meta);
        } catch (Exception e) {
            return parsed ? info.toMetaJson() : "{\"error\":\"PDF解析失败\"}";
        }
    }

    private void saveTags(Integer docId, List<Integer> tagIds) {
        List<Integer> distinct = tagIds.stream().filter(Objects::nonNull).distinct().collect(Collectors.toList());
        for (Integer tagId : distinct) {
            if (!tagMapper.selectList(new QueryWrapper<Tag>().eq("tag_id", tagId)).isEmpty()) {
                DocTag link = new DocTag();
                link.setDocId(docId);
                link.setTagId(tagId);
                docTagMapper.insert(link);
            }
        }
    }

    private void savePageTexts(Integer docId, PdfInfo info) {
        ocrRecordMapper.delete(new QueryWrapper<OcrRecord>().eq("doc_id", docId));
        for (Map.Entry<Integer, String> entry : info.getPageTexts().entrySet()) {
            String text = entry.getValue();
            if (text == null || text.isBlank()) {
                continue;
            }
            OcrRecord record = new OcrRecord();
            record.setDocId(docId);
            record.setPageNo(entry.getKey());
            record.setText(truncate(text, 20000));
            record.setOcrTime(LocalDateTime.now());
            ocrRecordMapper.insert(record);
        }
    }

    private boolean allPagesBlank(PdfInfo info) {
        if (info.getPageTexts().isEmpty()) {
            return true;
        }
        return info.getPageTexts().values().stream().allMatch(t -> t == null || t.isBlank());
    }

    // ---------------------------------------------------------------- 查询

    public PageResult<DocumentVO> page(SearchQuery q, SessionUser user) {
        int pageNo = q.getPage() == null || q.getPage() < 1 ? 1 : q.getPage();
        int size = q.getSize() == null || q.getSize() < 1 ? 10 : Math.min(q.getSize(), 100);

        QueryWrapper<Document> qw = new QueryWrapper<>();
        qw.ne("status", STATUS_DELETED);
        if (q.getStatus() != null) {
            qw.eq("status", q.getStatus());
        } else if (Boolean.TRUE.equals(q.getIncludeArchived())) {
            qw.in("status", STATUS_AVAILABLE, STATUS_LOCKED, STATUS_ARCHIVED, STATUS_ABNORMAL);
        } else {
            qw.in("status", STATUS_AVAILABLE, STATUS_LOCKED);
        }
        if (q.getCategoryId() != null) {
            if (Boolean.TRUE.equals(q.getIncludeSubcategories())) {
                List<Integer> categoryIds = categoryAndDescendants(q.getCategoryId());
                if (categoryIds.isEmpty()) {
                    qw.eq("category_id", q.getCategoryId());
                } else {
                    qw.in("category_id", categoryIds);
                }
            } else {
                qw.eq("category_id", q.getCategoryId());
            }
        }
        if (q.getMinSizeMb() != null) {
            qw.ge("file_size", (long) Math.max(0, q.getMinSizeMb()) * 1024 * 1024);
        }
        if (q.getMaxSizeMb() != null) {
            qw.le("file_size", (long) Math.max(0, q.getMaxSizeMb()) * 1024 * 1024);
        }
        if (q.getUploadUser() != null) {
            qw.eq("upload_user", q.getUploadUser());
        }
        if (StringUtils.hasText(q.getUploader())) {
            List<Integer> uploaderIds = userMapper.selectList(new QueryWrapper<User>()
                            .and(w -> w.like("user_name", q.getUploader().trim())
                                    .or().like("real_name", q.getUploader().trim())))
                    .stream().map(User::getUserId).collect(Collectors.toList());
            if (uploaderIds.isEmpty()) {
                qw.eq("upload_user", -1);
            } else {
                qw.in("upload_user", uploaderIds);
            }
        }
        LocalDateTime start = parseTime(q.getStartTime(), false);
        LocalDateTime end = parseTime(q.getEndTime(), true);
        if (start != null) {
            qw.ge("upload_time", start);
        }
        if (end != null) {
            qw.le("upload_time", end);
        }
        if (q.getTagId() != null) {
            qw.inSql("doc_id", "select doc_id from t_doc_tag where tag_id = " + q.getTagId());
        }
        if (q.getTagIds() != null && !q.getTagIds().isEmpty()) {
            List<Integer> tagIds = q.getTagIds().stream().filter(Objects::nonNull).distinct().toList();
            if ("AND".equalsIgnoreCase(q.getTagMatch())) {
                for (Integer tagId : tagIds) {
                    qw.inSql("doc_id", "select doc_id from t_doc_tag where tag_id = " + tagId);
                }
            } else {
                String in = tagIds.stream().map(String::valueOf).collect(Collectors.joining(","));
                qw.inSql("doc_id", "select doc_id from t_doc_tag where tag_id in (" + in + ")");
            }
        }

        String type = StringUtils.hasText(q.getType()) ? q.getType().trim().toLowerCase() : "";
        if (!StringUtils.hasText(type)) {
            type = "full".equalsIgnoreCase(q.getMode()) ? "fulltext" : "meta";
        }
        List<String> terms = searchTerms(q);
        boolean andMode = "AND".equalsIgnoreCase(q.getMatchMode());

        Map<Integer, String> snippets = new HashMap<>();
        Map<Integer, Integer> hitPages = new HashMap<>();
        Map<Integer, Integer> hitCounts = new HashMap<>();

        switch (type) {
            case "filename" -> applyFilenameFilter(qw, terms, andMode);
            case "tag" -> applyTagFilter(qw, terms, andMode);
            case "fulltext" -> {
                if (!terms.isEmpty()) {
                    Set<Integer> matched = null;
                    for (String term : terms) {
                        Set<Integer> termDocs = new LinkedHashSet<>();
                        List<OcrRecord> hits = ocrRecordMapper.selectList(new QueryWrapper<OcrRecord>()
                                .like("text", term).last("limit 500"));
                        for (OcrRecord hit : hits) {
                            termDocs.add(hit.getDocId());
                            snippets.putIfAbsent(hit.getDocId(), buildSnippet(hit.getText(), term));
                            hitPages.putIfAbsent(hit.getDocId(), hit.getPageNo());
                            hitCounts.merge(hit.getDocId(), 1, Integer::sum);
                        }
                        List<Document> nameHits = documentMapper.selectList(new QueryWrapper<Document>()
                                .like("file_name", term).ne("status", STATUS_DELETED).last("limit 500"));
                        nameHits.forEach(doc -> termDocs.add(doc.getDocId()));

                        if (matched == null) {
                            matched = new LinkedHashSet<>(termDocs);
                        } else if (andMode) {
                            matched.retainAll(termDocs);
                        } else {
                            matched.addAll(termDocs);
                        }
                    }
                    if (matched == null || matched.isEmpty()) {
                        qw.eq("doc_id", -1);
                    } else {
                        qw.in("doc_id", matched);
                    }
                    if ("relevance".equals(q.getSort())) {
                        List<Document> all = documentMapper.selectList(qw.last("limit 1000"));
                        all.sort((left, right) -> {
                            int score = Integer.compare(
                                    hitCounts.getOrDefault(right.getDocId(), 0),
                                    hitCounts.getOrDefault(left.getDocId(), 0));
                            if (score != 0) {
                                return score;
                            }
                            if (right.getUploadTime() == null || left.getUploadTime() == null) {
                                return 0;
                            }
                            return right.getUploadTime().compareTo(left.getUploadTime());
                        });
                        int fromIndex = Math.min((pageNo - 1) * size, all.size());
                        int toIndex = Math.min(fromIndex + size, all.size());
                        List<Document> pageDocs = all.subList(fromIndex, toIndex);
                        return PageResult.of(all.size(), pageNo, size,
                                toVOs(pageDocs, snippets, hitPages, hitCounts));
                    }
                }
            }
            default -> applyFilenameFilter(qw, terms, andMode);
        }

        applySort(qw, q.getSort(), q.getOrder());
        Page<Document> p = documentMapper.selectPage(new Page<>(pageNo, size), qw);
        return PageResult.of(p.getTotal(), pageNo, size,
                toVOs(p.getRecords(), snippets, hitPages, hitCounts));
    }

    private List<String> searchTerms(SearchQuery q) {
        List<String> terms = new ArrayList<>();
        if (q.getKeywords() != null) {
            for (String item : q.getKeywords()) {
                if (StringUtils.hasText(item)) {
                    terms.add(item.trim());
                }
            }
        }
        String keyword = StringUtils.hasText(q.getFullKeyword()) ? q.getFullKeyword().trim()
                : (StringUtils.hasText(q.getKeyword()) ? q.getKeyword().trim() : "");
        if (!keyword.isEmpty()) {
            if (keyword.contains(" ")) {
                for (String item : keyword.split("\\s+")) {
                    if (!item.isBlank()) {
                        terms.add(item.trim());
                    }
                }
            } else {
                terms.add(keyword);
            }
        }
        return terms.stream().distinct().toList();
    }

    private void applyFilenameFilter(QueryWrapper<Document> qw, List<String> terms, boolean andMode) {
        if (terms.isEmpty()) {
            return;
        }
        if (terms.size() == 1) {
            qw.like("file_name", terms.get(0));
            return;
        }
        qw.and(w -> {
            for (int i = 0; i < terms.size(); i++) {
                if (i > 0 && !andMode) {
                    w.or();
                }
                w.like("file_name", terms.get(i));
            }
        });
    }

    private void applyTagFilter(QueryWrapper<Document> qw, List<String> terms, boolean andMode) {
        if (terms.isEmpty()) {
            return;
        }
        Set<Integer> matched = null;
        for (String term : terms) {
            List<Integer> tagIds = tagMapper.selectList(new QueryWrapper<Tag>().like("tag_name", term))
                    .stream().map(Tag::getTagId).toList();
            Set<Integer> termDocs = new LinkedHashSet<>();
            if (!tagIds.isEmpty()) {
                termDocs.addAll(docTagMapper.selectList(new QueryWrapper<DocTag>().in("tag_id", tagIds))
                        .stream().map(DocTag::getDocId).toList());
            }
            if (matched == null) {
                matched = termDocs;
            } else if (andMode) {
                matched.retainAll(termDocs);
            } else {
                matched.addAll(termDocs);
            }
        }
        if (matched == null || matched.isEmpty()) {
            qw.eq("doc_id", -1);
        } else {
            qw.in("doc_id", matched);
        }
    }

    private List<Integer> categoryAndDescendants(Integer rootId) {
        List<Category> all = categoryMapper.selectList(new QueryWrapper<>());
        Set<Integer> ids = new LinkedHashSet<>();
        ids.add(rootId);
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Category category : all) {
                if (category.getParentId() != null && ids.contains(category.getParentId())
                        && ids.add(category.getCatId())) {
                    changed = true;
                }
            }
        }
        return new ArrayList<>(ids);
    }

    public DocumentVO detail(Integer docId) {
        Document doc = docOrThrow(docId);
        return toVOs(List.of(doc), Map.of()).get(0);
    }

    public Document docOrThrow(Integer docId) {
        Document doc = documentMapper.selectById(docId);
        if (doc == null || (doc.getStatus() != null && doc.getStatus() == STATUS_DELETED)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档不存在或已删除");
        }
        return doc;
    }

    public byte[] readFile(Integer docId) {
        Document doc = docOrThrow(docId);
        return fileStorageService.read(doc.getFilePath());
    }

    // ---------------------------------------------------------------- 修改 / 删除 / 归档

    @Transactional
    public DocumentVO update(Integer docId, String fileName, Integer categoryId, List<Integer> tagIds,
                             SessionUser user, String ip) {
        Document doc = docOrThrow(docId);
        if (StringUtils.hasText(fileName)) {
            if (!fileName.trim().toLowerCase().endsWith(".pdf")) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "文件名需以 .pdf 结尾");
            }
            doc.setFileName(fileName.trim());
        }
        doc.setCategoryId(categoryId);
        documentMapper.updateById(doc);
        if (tagIds != null) {
            docTagMapper.delete(new QueryWrapper<DocTag>().eq("doc_id", docId));
            saveTags(docId, tagIds);
        }
        logService.record(user.getUserId(), "DOC_UPDATE", "更新文档元数据：" + doc.getFileName(), ip);
        return toVOs(List.of(doc), Map.of()).get(0);
    }

    @Transactional
    public void delete(Integer docId, SessionUser user, String ip) {
        Document doc = docOrThrow(docId);
        List<DocVersion> versions = docVersionMapper.selectList(new QueryWrapper<DocVersion>().eq("doc_id", docId));
        annotationMapper.delete(new QueryWrapper<Annotation>().eq("doc_id", docId));
        bookmarkMapper.delete(new QueryWrapper<Bookmark>().eq("doc_id", docId));
        docTagMapper.delete(new QueryWrapper<DocTag>().eq("doc_id", docId));
        ocrRecordMapper.delete(new QueryWrapper<OcrRecord>().eq("doc_id", docId));
        docVersionMapper.delete(new QueryWrapper<DocVersion>().eq("doc_id", docId));
        documentMapper.deleteById(docId);
        for (DocVersion version : versions) {
            fileStorageService.deleteQuietly(version.getFilePath());
        }
        fileStorageService.deleteQuietly(doc.getFilePath());
        logService.record(user.getUserId(), "DOC_DELETE", "删除文档：" + doc.getFileName() + "（docId=" + docId + "）", ip);
    }

    public Map<String, Object> batchArchive(List<Integer> docIds, Boolean archived,
                                            SessionUser user, String ip) {
        if (docIds == null || docIds.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请选择需要归档的文档");
        }
        boolean toArchive = archived == null || archived;
        int changed = 0;
        for (Integer docId : docIds.stream().filter(Objects::nonNull).distinct().toList()) {
            Document doc = docOrThrow(docId);
            int current = doc.getStatus() == null ? STATUS_AVAILABLE : doc.getStatus();
            if (toArchive && current == STATUS_AVAILABLE) {
                documentMapper.update(null, new UpdateWrapper<Document>()
                        .eq("doc_id", docId)
                        .set("status", STATUS_ARCHIVED)
                        .set("archived_at", LocalDateTime.now())
                        .set("archived_by", user.getUserId()));
                changed++;
            } else if (!toArchive && current == STATUS_ARCHIVED) {
                documentMapper.update(null, new UpdateWrapper<Document>()
                        .eq("doc_id", docId)
                        .set("status", STATUS_AVAILABLE)
                        .set("archived_at", null)
                        .set("archived_by", null));
                changed++;
            }
        }
        logService.record(user.getUserId(), "DOC_BATCH_ARCHIVE",
                (toArchive ? "批量归档 " : "批量解除归档 ") + changed + " 份文档", ip);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", changed);
        result.put("archived", toArchive);
        return result;
    }

    public int archive(Integer docId, Boolean archived, SessionUser user, String ip) {
        Document doc = docOrThrow(docId);
        int current = doc.getStatus() == null ? STATUS_AVAILABLE : doc.getStatus();
        boolean toArchive = archived != null ? archived : current != STATUS_ARCHIVED;
        if (current == STATUS_ABNORMAL) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "异常文档不可归档，请先重新上传有效文件");
        }
        if (toArchive && current != STATUS_AVAILABLE) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "仅可用状态的文档可以归档");
        }
        if (!toArchive && current != STATUS_ARCHIVED) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "仅归档状态的文档可以解除归档");
        }
        UpdateWrapper<Document> uw = new UpdateWrapper<Document>().eq("doc_id", docId)
                .set("status", toArchive ? STATUS_ARCHIVED : STATUS_AVAILABLE);
        if (toArchive) {
            uw.set("archived_at", LocalDateTime.now()).set("archived_by", user.getUserId());
        } else {
            uw.set("archived_at", null).set("archived_by", null);
        }
        documentMapper.update(null, uw);
        logService.record(user.getUserId(), "DOC_ARCHIVE",
                (toArchive ? "归档" : "解除归档") + "文档：" + doc.getFileName(), ip);
        return toArchive ? STATUS_ARCHIVED : STATUS_AVAILABLE;
    }

    // ---------------------------------------------------------------- 视图组装

    private List<DocumentVO> toVOs(List<Document> docs, Map<Integer, String> snippets) {
        return toVOs(docs, snippets, Map.of(), Map.of());
    }

    private List<DocumentVO> toVOs(List<Document> docs, Map<Integer, String> snippets,
                                   Map<Integer, Integer> hitPages, Map<Integer, Integer> hitCounts) {
        List<DocumentVO> result = new ArrayList<>();
        if (docs == null || docs.isEmpty()) {
            return result;
        }
        List<Integer> docIds = docs.stream().map(Document::getDocId).collect(Collectors.toList());

        Set<Integer> catIds = docs.stream().map(Document::getCategoryId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Integer, String> catNames = new HashMap<>();
        if (!catIds.isEmpty()) {
            for (Category c : categoryMapper.selectList(new QueryWrapper<Category>().in("cat_id", catIds))) {
                catNames.put(c.getCatId(), c.getCatName());
            }
        }

        Set<Integer> userIds = docs.stream().map(Document::getUploadUser).filter(Objects::nonNull).collect(Collectors.toSet());
        docs.stream().map(Document::getArchivedBy).filter(Objects::nonNull).forEach(userIds::add);
        Map<Integer, String> userNames = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (User u : userMapper.selectList(new QueryWrapper<User>().in("user_id", userIds))) {
                userNames.put(u.getUserId(), StringUtils.hasText(u.getRealName()) ? u.getRealName() : u.getUserName());
            }
        }

        List<DocTag> links = docTagMapper.selectList(new QueryWrapper<DocTag>().in("doc_id", docIds));
        Map<Integer, List<Tag>> tagMap = new HashMap<>();
        if (!links.isEmpty()) {
            List<Integer> tagIds = links.stream().map(DocTag::getTagId).distinct().collect(Collectors.toList());
            Map<Integer, Tag> tags = new HashMap<>();
            for (Tag t : tagMapper.selectList(new QueryWrapper<Tag>().in("tag_id", tagIds))) {
                tags.put(t.getTagId(), t);
            }
            for (DocTag link : links) {
                Tag tag = tags.get(link.getTagId());
                if (tag != null) {
                    tagMap.computeIfAbsent(link.getDocId(), k -> new ArrayList<>()).add(tag);
                }
            }
        }

        Map<Integer, Integer> versionCounts = new HashMap<>();
        for (DocVersion v : docVersionMapper.selectList(new QueryWrapper<DocVersion>().in("doc_id", docIds))) {
            versionCounts.merge(v.getDocId(), 1, Integer::sum);
        }

        for (Document doc : docs) {
            DocumentVO vo = new DocumentVO();
            vo.setDocId(doc.getDocId());
            vo.setFileName(doc.getFileName());
            vo.setFileSize(doc.getFileSize());
            vo.setMd5(doc.getMd5());
            vo.setCategoryId(doc.getCategoryId());
            vo.setCategoryName(catNames.get(doc.getCategoryId()));
            vo.setUploadUser(doc.getUploadUser());
            vo.setUploadUserName(userNames.get(doc.getUploadUser()));
            vo.setUploadTime(doc.getUploadTime());
            vo.setPageCount(doc.getPageCount());
            vo.setStatus(doc.getStatus());
            vo.setMeta(doc.getMeta());
            vo.setVersionCount(versionCounts.getOrDefault(doc.getDocId(), 0));
            vo.setTags(tagMap.getOrDefault(doc.getDocId(), new ArrayList<>()));
            vo.setHighlight(snippets.get(doc.getDocId()));
            vo.setHitPage(hitPages.get(doc.getDocId()));
            Integer count = hitCounts.get(doc.getDocId());
            vo.setHitCount(count);
            vo.setRelevance(count);
            vo.setArchivedAt(doc.getArchivedAt());
            vo.setArchivedBy(doc.getArchivedBy());
            vo.setArchivedByName(userNames.get(doc.getArchivedBy()));
            result.add(vo);
        }
        return result;
    }

    private void applySort(QueryWrapper<Document> qw, String sort, String order) {
        String column = switch (sort == null ? "" : sort) {
            case "fileName" -> "file_name";
            case "fileSize" -> "file_size";
            case "archiveTime" -> "archived_at";
            default -> "upload_time";
        };
        boolean asc = "asc".equalsIgnoreCase(order);
        if ("upload_time".equals(column)) {
            if (asc) {
                qw.orderByAsc("upload_time");
            } else {
                qw.orderByDesc("upload_time");
            }
        } else if (asc) {
            qw.orderByAsc(column).orderByDesc("upload_time");
        } else {
            qw.orderByDesc(column).orderByDesc("upload_time");
        }
    }

    private LocalDateTime parseTime(String value, boolean endOfDay) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String s = value.trim().replace('T', ' ');
        try {
            if (s.length() == 10) {
                return LocalDateTime.parse(s + (endOfDay ? " 23:59:59" : " 00:00:00"), TIME_FMT);
            }
            if (s.length() == 16) {
                return LocalDateTime.parse(s + (endOfDay ? ":59" : ":00"), TIME_FMT);
            }
            return LocalDateTime.parse(s, TIME_FMT);
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isPdf(byte[] bytes) {
        return bytes.length > 4 && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F';
    }

    private String buildSnippet(String text, String keyword) {
        if (text == null || keyword == null) {
            return null;
        }
        String flat = text.replaceAll("[\\r\\n]+", " ").trim();
        int idx = flat.toLowerCase().indexOf(keyword.toLowerCase());
        if (idx < 0) {
            return null;
        }
        int start = Math.max(0, idx - 40);
        int end = Math.min(flat.length(), idx + keyword.length() + 60);
        String fragment = flat.substring(start, end);
        String escaped = escapeHtml(fragment);
        String needle = escapeHtml(keyword);
        int i = escaped.toLowerCase().indexOf(needle.toLowerCase());
        if (i >= 0) {
            escaped = escaped.substring(0, i) + "<mark>" + escaped.substring(i, i + needle.length())
                    + "</mark>" + escaped.substring(i + needle.length());
        }
        return (start > 0 ? "…" : "") + escaped + (end < flat.length() ? "…" : "");
    }

    private String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }
}
