package com.course.pdfmanager.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.dao.BookmarkMapper;
import com.course.pdfmanager.dao.DocumentMapper;
import com.course.pdfmanager.dto.BookmarkRequest;
import com.course.pdfmanager.entity.Bookmark;
import com.course.pdfmanager.entity.Document;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class BookmarkService {

    private final BookmarkMapper bookmarkMapper;
    private final DocumentMapper documentMapper;
    private final LogService logService;

    public List<Bookmark> list(Integer docId, SessionUser user) {
        QueryWrapper<Bookmark> qw = new QueryWrapper<Bookmark>().eq("user_id", user.getUserId());
        if (docId != null) {
            qw.eq("doc_id", docId);
        }
        return bookmarkMapper.selectList(qw.orderByAsc("page_no"));
    }

    public Bookmark add(BookmarkRequest req, SessionUser user, String ip) {
        if (req.getDocId() == null || req.getPageNo() == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "文档编号与页码不能为空");
        }
        Document doc = documentMapper.selectById(req.getDocId());
        if (doc == null || (doc.getStatus() != null && doc.getStatus() == DocumentService.STATUS_DELETED)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档不存在");
        }
        if (req.getPageNo() < 1 || (doc.getPageCount() != null && req.getPageNo() > doc.getPageCount())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "页码超出文档范围");
        }
        Long total = bookmarkMapper.selectCount(new QueryWrapper<Bookmark>()
                .eq("user_id", user.getUserId())
                .eq("doc_id", req.getDocId()));
        if (total != null && total >= 20) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "单个文档最多保存 20 个书签");
        }
        Long exists = bookmarkMapper.selectCount(new QueryWrapper<Bookmark>()
                .eq("user_id", user.getUserId())
                .eq("doc_id", req.getDocId())
                .eq("page_no", req.getPageNo()));
        if (exists != null && exists > 0) {
            throw new BusinessException(ErrorCode.DUPLICATE, "该页已有书签，可直接修改备注");
        }
        Bookmark bookmark = new Bookmark();
        bookmark.setUserId(user.getUserId());
        bookmark.setDocId(req.getDocId());
        bookmark.setPageNo(req.getPageNo());
        bookmark.setNote(req.getNote());
        bookmarkMapper.insert(bookmark);
        logService.record(user.getUserId(), "BOOKMARK_ADD",
                "添加书签：" + doc.getFileName() + " 第" + req.getPageNo() + "页", ip);
        return bookmark;
    }

    public void update(Integer id, String note, SessionUser user, String ip) {
        Bookmark bookmark = ownOrThrow(id, user);
        bookmark.setNote(note);
        bookmarkMapper.updateById(bookmark);
        logService.record(user.getUserId(), "BOOKMARK_UPDATE", "修改书签备注：" + bookmark.getPageNo() + "页", ip);
    }

    public void delete(Integer id, SessionUser user, String ip) {
        Bookmark bookmark = ownOrThrow(id, user);
        bookmarkMapper.deleteById(id);
        logService.record(user.getUserId(), "BOOKMARK_DELETE", "删除书签：" + bookmark.getPageNo() + "页", ip);
    }

    public void clear(Integer docId, SessionUser user, String ip) {
        QueryWrapper<Bookmark> qw = new QueryWrapper<Bookmark>().eq("user_id", user.getUserId());
        if (docId != null) {
            qw.eq("doc_id", docId);
        }
        bookmarkMapper.delete(qw);
        logService.record(user.getUserId(), "BOOKMARK_CLEAR",
                docId == null ? "清空全部书签" : "清空文档书签：docId=" + docId, ip);
    }

    private Bookmark ownOrThrow(Integer id, SessionUser user) {
        Bookmark bookmark = bookmarkMapper.selectById(id);
        if (bookmark == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "书签不存在");
        }
        if (!bookmark.getUserId().equals(user.getUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权操作他人的书签");
        }
        return bookmark;
    }
}
