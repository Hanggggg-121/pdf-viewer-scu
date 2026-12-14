package com.course.pdfmanager.controller;

import com.course.pdfmanager.common.IpUtil;
import com.course.pdfmanager.common.Result;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.common.UserContext;
import com.course.pdfmanager.dto.BookmarkRequest;
import com.course.pdfmanager.dto.NoteRequest;
import com.course.pdfmanager.entity.Bookmark;
import com.course.pdfmanager.service.BookmarkService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/bookmarks")
@RequiredArgsConstructor
public class BookmarkController {

    private final BookmarkService bookmarkService;

    @GetMapping
    public Result<List<Bookmark>> list(@RequestParam(required = false) Integer docId) {
        return Result.ok(bookmarkService.list(docId, UserContext.get()));
    }

    @PostMapping
    public Result<Bookmark> add(@RequestBody BookmarkRequest req, HttpServletRequest request) {
        return Result.ok(bookmarkService.add(req, UserContext.get(), IpUtil.clientIp(request)));
    }

    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Integer id, @RequestBody NoteRequest req, HttpServletRequest request) {
        bookmarkService.update(id, req.getNote(), UserContext.get(), IpUtil.clientIp(request));
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Integer id, HttpServletRequest request) {
        bookmarkService.delete(id, UserContext.get(), IpUtil.clientIp(request));
        return Result.ok();
    }

    @DeleteMapping("/clear")
    public Result<Void> clear(@RequestParam(required = false) Integer docId, HttpServletRequest request) {
        bookmarkService.clear(docId, UserContext.get(), IpUtil.clientIp(request));
        return Result.ok();
    }
}
