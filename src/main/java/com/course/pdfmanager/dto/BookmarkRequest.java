package com.course.pdfmanager.dto;

import lombok.Data;

@Data
public class BookmarkRequest {

    private Integer docId;
    private Integer pageNo;
    private String note;
}
