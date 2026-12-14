package com.course.pdfmanager.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OcrStatus {

    public static final String IDLE = "IDLE";
    public static final String RUNNING = "RUNNING";
    public static final String SUCCESS = "SUCCESS";
    public static final String FAILED = "FAILED";
    public static final String CANCELLED = "CANCELLED";

    private Integer docId;
    private String state = IDLE;
    private String message = "";
    private Integer pageCount = 0;
    private Integer totalPages = 0;
    private Integer donePages = 0;
    private Integer progressPercent = 0;
    private Integer currentPage = 0;
    private Integer pageFrom = 0;
    private Integer pageTo = 0;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
}
