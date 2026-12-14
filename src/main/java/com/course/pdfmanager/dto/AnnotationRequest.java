package com.course.pdfmanager.dto;

import lombok.Data;

@Data
public class AnnotationRequest {

    private Integer docId;
    private Integer pageNo;
    private Double posX;
    private Double posY;
    private String content;
}
