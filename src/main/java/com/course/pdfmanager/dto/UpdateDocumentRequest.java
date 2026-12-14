package com.course.pdfmanager.dto;

import lombok.Data;

import java.util.List;

@Data
public class UpdateDocumentRequest {

    private String fileName;
    private Integer categoryId;
    private List<Integer> tagIds;
}
