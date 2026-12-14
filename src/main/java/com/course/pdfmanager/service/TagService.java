package com.course.pdfmanager.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.dao.DocTagMapper;
import com.course.pdfmanager.dao.DocumentMapper;
import com.course.pdfmanager.dao.TagMapper;
import com.course.pdfmanager.entity.DocTag;
import com.course.pdfmanager.entity.Document;
import com.course.pdfmanager.entity.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TagService {

    public static final int MAX_TAG_NAME = 20;
    public static final int MAX_TAGS_PER_DOC = 10;

    private final TagMapper tagMapper;
    private final DocTagMapper docTagMapper;
    private final DocumentMapper documentMapper;
    private final LogService logService;

    public List<Tag> list() {
        return tagMapper.selectList(new QueryWrapper<Tag>().orderByAsc("tag_id"));
    }

    /** 标签管理界面：附带关联文档数（表 2-4 使用次数统计）。 */
    public List<Map<String, Object>> listWithCount(String keyword, String sort) {
        QueryWrapper<Tag> qw = new QueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            qw.like("tag_name", keyword.trim());
        }
        List<Tag> tags = tagMapper.selectList(qw.orderByAsc("tag_id"));
        List<DocTag> links = docTagMapper.selectList(new QueryWrapper<>());
        Map<Integer, Long> counts = links.stream()
                .collect(Collectors.groupingBy(DocTag::getTagId, Collectors.counting()));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Tag tag : tags) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("tagId", tag.getTagId());
            row.put("tagName", tag.getTagName());
            row.put("docCount", counts.getOrDefault(tag.getTagId(), 0L));
            rows.add(row);
        }
        if ("usage".equalsIgnoreCase(sort) || "count".equalsIgnoreCase(sort)) {
            rows.sort(Comparator.<Map<String, Object>>comparingLong(
                    row -> (Long) row.get("docCount")).reversed());
        }
        return rows;
    }

    public Tag add(String tagName, SessionUser user, String ip) {
        String name = normalizeName(tagName);
        Long count = tagMapper.selectCount(new QueryWrapper<Tag>().eq("tag_name", name));
        if (count != null && count > 0) {
            throw new BusinessException(ErrorCode.DUPLICATE, "标签名重复：" + name);
        }
        Tag tag = new Tag();
        tag.setTagName(name);
        tagMapper.insert(tag);
        logService.record(user.getUserId(), "TAG_ADD", "新增标签：" + name, ip);
        return tag;
    }

    @Transactional
    public void rename(Integer tagId, String tagName, SessionUser user, String ip) {
        Tag tag = tagMapper.selectById(tagId);
        if (tag == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "标签不存在");
        }
        String name = normalizeName(tagName);
        if (!name.equals(tag.getTagName())) {
            Long count = tagMapper.selectCount(new QueryWrapper<Tag>()
                    .eq("tag_name", name).ne("tag_id", tagId));
            if (count != null && count > 0) {
                throw new BusinessException(ErrorCode.DUPLICATE, "标签名重复：" + name);
            }
        }
        tag.setTagName(name);
        tagMapper.updateById(tag);
        logService.record(user.getUserId(), "TAG_RENAME", "重命名标签：" + tagId + " -> " + name, ip);
    }

    @Transactional
    public void merge(Integer sourceId, Integer targetId, SessionUser user, String ip) {
        if (sourceId == null || targetId == null || sourceId.equals(targetId)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请选择两个不同的标签进行合并");
        }
        Tag source = tagMapper.selectById(sourceId);
        Tag target = tagMapper.selectById(targetId);
        if (source == null || target == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "源标签或目标标签不存在");
        }
        List<DocTag> links = docTagMapper.selectList(new QueryWrapper<DocTag>().eq("tag_id", sourceId));
        for (DocTag link : links) {
            Long exists = docTagMapper.selectCount(new QueryWrapper<DocTag>()
                    .eq("doc_id", link.getDocId()).eq("tag_id", targetId));
            if (exists == null || exists == 0) {
                DocTag merged = new DocTag();
                merged.setDocId(link.getDocId());
                merged.setTagId(targetId);
                docTagMapper.insert(merged);
            }
        }
        docTagMapper.delete(new QueryWrapper<DocTag>().eq("tag_id", sourceId));
        tagMapper.deleteById(sourceId);
        logService.record(user.getUserId(), "TAG_MERGE",
                "合并标签：" + source.getTagName() + " -> " + target.getTagName(), ip);
    }

    @Transactional
    public void delete(Integer tagId, SessionUser user, String ip) {
        Tag tag = tagMapper.selectById(tagId);
        if (tag == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "标签不存在");
        }
        docTagMapper.delete(new QueryWrapper<DocTag>().eq("tag_id", tagId));
        tagMapper.deleteById(tagId);
        logService.record(user.getUserId(), "TAG_DELETE", "删除标签：" + tag.getTagName() + "（已解除文档关联）", ip);
    }

    /** 设置文档标签（覆盖原有关联）。 */
    @Transactional
    public List<Tag> assign(Integer docId, List<Integer> tagIds, SessionUser user, String ip) {
        Document doc = requireDoc(docId);
        List<Integer> validIds = validTagIds(tagIds);
        if (validIds.size() > MAX_TAGS_PER_DOC) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "单个文档标签数量不得超过 " + MAX_TAGS_PER_DOC + " 个");
        }
        docTagMapper.delete(new QueryWrapper<DocTag>().eq("doc_id", docId));
        for (Integer tagId : validIds) {
            DocTag docTag = new DocTag();
            docTag.setDocId(docId);
            docTag.setTagId(tagId);
            docTagMapper.insert(docTag);
        }
        logService.record(user.getUserId(), "DOC_TAG",
                "文档打标：" + doc.getFileName() + "，标签数 " + validIds.size(), ip);
        return tagsOf(docId);
    }

    /** 批量追加标签，不覆盖文档已有标签。 */
    @Transactional
    public void batchAssign(List<Integer> docIds, List<Integer> tagIds, SessionUser user, String ip) {
        if (docIds == null || docIds.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请选择需要打标的文档");
        }
        List<Integer> validIds = validTagIds(tagIds);
        for (Integer docId : docIds.stream().filter(java.util.Objects::nonNull).distinct().toList()) {
            Document doc = requireDoc(docId);
            List<DocTag> existing = docTagMapper.selectList(new QueryWrapper<DocTag>().eq("doc_id", docId));
            List<Integer> current = existing.stream().map(DocTag::getTagId).distinct().collect(Collectors.toList());
            for (Integer tagId : validIds) {
                if (current.contains(tagId)) {
                    continue;
                }
                if (current.size() >= MAX_TAGS_PER_DOC) {
                    throw new BusinessException(ErrorCode.PARAM_INVALID,
                            "文档《" + doc.getFileName() + "》标签数量不得超过 " + MAX_TAGS_PER_DOC + " 个");
                }
                DocTag link = new DocTag();
                link.setDocId(docId);
                link.setTagId(tagId);
                docTagMapper.insert(link);
                current.add(tagId);
            }
        }
        logService.record(user.getUserId(), "DOC_BATCH_TAG",
                "批量打标 " + docIds.size() + " 份文档，标签数 " + validIds.size(), ip);
    }

    public List<Tag> tagsOf(Integer docId) {
        List<DocTag> links = docTagMapper.selectList(new QueryWrapper<DocTag>().eq("doc_id", docId));
        List<Integer> ids = links.stream().map(DocTag::getTagId).collect(Collectors.toList());
        if (ids.isEmpty()) {
            return new ArrayList<>();
        }
        return tagMapper.selectBatchIds(ids);
    }

    private Document requireDoc(Integer docId) {
        Document doc = documentMapper.selectById(docId);
        if (doc == null || (doc.getStatus() != null && doc.getStatus() == DocumentService.STATUS_DELETED)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档不存在");
        }
        return doc;
    }

    private List<Integer> validTagIds(List<Integer> tagIds) {
        if (tagIds == null) {
            return List.of();
        }
        return tagIds.stream().filter(java.util.Objects::nonNull).distinct()
                .filter(tagId -> tagMapper.selectById(tagId) != null)
                .collect(Collectors.toList());
    }

    private String normalizeName(String tagName) {
        if (!StringUtils.hasText(tagName)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "标签名称不能为空");
        }
        String name = tagName.trim();
        if (name.length() > MAX_TAG_NAME) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "标签名称长度不得超过 " + MAX_TAG_NAME + " 个字符");
        }
        return name;
    }
}
