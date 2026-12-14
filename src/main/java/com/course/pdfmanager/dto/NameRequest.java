package com.course.pdfmanager.dto;

import lombok.Data;

@Data
public class NameRequest {

    private String name;
    private String catName;
    private String tagName;
    private Integer parentId;
}
