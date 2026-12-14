package com.course.pdfmanager.dto;

import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * PDF 解析结果：页数、基础元数据、逐页文本（用于全文检索）。
 */
@Data
public class PdfInfo {

    private int pageCount;
    private String title;
    private String author;
    private String subject;
    private String creator;
    private String creationDate;
    private Map<Integer, String> pageTexts = new LinkedHashMap<>();

    public String toMetaJson() {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"title\":\"").append(escape(title)).append("\",");
        sb.append("\"author\":\"").append(escape(author)).append("\",");
        sb.append("\"subject\":\"").append(escape(subject)).append("\",");
        sb.append("\"creator\":\"").append(escape(creator)).append("\",");
        sb.append("\"creationDate\":\"").append(escape(creationDate)).append("\",");
        sb.append("\"pageCount\":").append(pageCount);
        sb.append("}");
        return sb.toString();
    }

    private String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", " ").replace("\n", " ").trim();
    }
}
