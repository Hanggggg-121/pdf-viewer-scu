package com.course.pdfmanager.controller;

import com.course.pdfmanager.common.IpUtil;
import com.course.pdfmanager.common.PageResult;
import com.course.pdfmanager.common.Result;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.common.UserContext;
import com.course.pdfmanager.dto.DocumentVO;
import com.course.pdfmanager.dto.SearchQuery;
import com.course.pdfmanager.service.DocumentService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/search")
@RequiredArgsConstructor
public class SearchController {

    private final DocumentService documentService;

    @GetMapping
    public Result<PageResult<DocumentVO>> search(SearchQuery query) {
        if (query.getMode() == null || query.getMode().isBlank()) {
            query.setMode("meta");
        }
        SessionUser user = UserContext.get();
        long start = System.nanoTime();
        PageResult<DocumentVO> result = documentService.page(query, user);
        result.setElapsedMs((System.nanoTime() - start) / 1_000_000);
        return Result.ok(result);
    }
}
