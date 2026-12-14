package com.course.pdfmanager.dto;

import lombok.Data;

@Data
public class RollbackRequest {

    private Integer docId;
    private Integer versionId;
    private Integer versionNo;
}
