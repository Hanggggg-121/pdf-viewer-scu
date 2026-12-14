package com.course.pdfmanager.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.dao.AnnotationMapper;
import com.course.pdfmanager.dao.DocumentMapper;
import com.course.pdfmanager.dto.AnnotationRequest;
import com.course.pdfmanager.entity.Annotation;
import com.course.pdfmanager.entity.Document;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AnnotationService {

    private final AnnotationMapper annotationMapper;
    private final DocumentMapper documentMapper;
    private final LogService logService;

    public List<Annotation> list(Integer docId, SessionUser user) {
        QueryWrapper<Annotation> qw = new QueryWrapper<Annotation>().eq("user_id", user.getUserId());
        if (docId != null) {
            qw.eq("doc_id", docId);
        }
        return annotationMapper.selectList(qw.orderByAsc("page_no").orderByAsc("anno_id"));
    }

    public Annotation add(AnnotationRequest req, SessionUser user, String ip) {
        if (req.getDocId() == null || req.getPageNo() == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "文档编号与页码不能为空");
        }
        validateContent(req.getContent());
        Document doc = documentMapper.selectById(req.getDocId());
        if (doc == null || (doc.getStatus() != null && doc.getStatus() == DocumentService.STATUS_DELETED)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档不存在");
        }
        if (req.getPageNo() < 1 || (doc.getPageCount() != null && req.getPageNo() > doc.getPageCount())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "页码超出文档范围");
        }
        Annotation annotation = new Annotation();
        annotation.setUserId(user.getUserId());
        annotation.setDocId(req.getDocId());
        annotation.setPageNo(req.getPageNo());
        annotation.setPosX(req.getPosX());
        annotation.setPosY(req.getPosY());
        annotation.setContent(req.getContent().trim());
        annotationMapper.insert(annotation);
        logService.record(user.getUserId(), "ANNOTATION_ADD",
                "添加批注：" + doc.getFileName() + " 第" + req.getPageNo() + "页", ip);
        return annotation;
    }

    public void update(Integer id, String content, SessionUser user, String ip) {
        validateContent(content);
        Annotation annotation = ownOrThrow(id, user);
        annotation.setContent(content.trim());
        annotationMapper.updateById(annotation);
        logService.record(user.getUserId(), "ANNOTATION_UPDATE",
                "修改批注：" + annotation.getPageNo() + "页", ip);
    }

    public void delete(Integer id, SessionUser user, String ip) {
        Annotation annotation = ownOrThrow(id, user);
        annotationMapper.deleteById(id);
        logService.record(user.getUserId(), "ANNOTATION_DELETE", "删除批注：" + annotation.getPageNo() + "页", ip);
    }

    private void validateContent(String content) {
        if (!StringUtils.hasText(content)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "批注内容不能为空");
        }
        if (content.trim().length() > 500) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "批注内容不得超过 500 个字符");
        }
    }

    private Annotation ownOrThrow(Integer id, SessionUser user) {
        Annotation annotation = annotationMapper.selectById(id);
        if (annotation == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "批注不存在");
        }
        if (!annotation.getUserId().equals(user.getUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权操作他人的批注");
        }
        return annotation;
    }
}
