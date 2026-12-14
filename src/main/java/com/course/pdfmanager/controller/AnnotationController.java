package com.course.pdfmanager.controller;

import com.course.pdfmanager.common.IpUtil;
import com.course.pdfmanager.common.Result;
import com.course.pdfmanager.dto.AnnotationRequest;
import com.course.pdfmanager.dto.NoteRequest;
import com.course.pdfmanager.common.UserContext;
import com.course.pdfmanager.entity.Annotation;
import com.course.pdfmanager.service.AnnotationService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/annotations")
@RequiredArgsConstructor
public class AnnotationController {

    private final AnnotationService annotationService;

    @GetMapping
    public Result<List<Annotation>> list(@RequestParam(required = false) Integer docId) {
        return Result.ok(annotationService.list(docId, UserContext.get()));
    }

    @PostMapping
    public Result<Annotation> add(@RequestBody AnnotationRequest req, HttpServletRequest request) {
        return Result.ok(annotationService.add(req, UserContext.get(), IpUtil.clientIp(request)));
    }

    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Integer id, @RequestBody NoteRequest req, HttpServletRequest request) {
        annotationService.update(id, req.getContent(), UserContext.get(), IpUtil.clientIp(request));
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Integer id, HttpServletRequest request) {
        annotationService.delete(id, UserContext.get(), IpUtil.clientIp(request));
        return Result.ok();
    }
}
