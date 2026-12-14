package com.course.pdfmanager.dto;

import com.course.pdfmanager.entity.Tag;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class DocumentVO {

    private Integer docId;
    private String fileName;
    private Long fileSize;
    private String md5;
    private Integer categoryId;
    private String categoryName;
    private Integer uploadUser;
    private String uploadUserName;
    private LocalDateTime uploadTime;
    private Integer pageCount;
    private Integer status;
    private String meta;
    private Integer versionCount;
    private List<Tag> tags;
    /** 全文检索命中的高亮片段 */
    private String highlight;
    /** 首次命中的页码 */
    private Integer hitPage;
    /** 命中的页数 */
    private Integer hitCount;
    /** 检索相关度（命中页数） */
    private Integer relevance;
    /** 归档时间 */
    private LocalDateTime archivedAt;
    /** 归档人 */
    private Integer archivedBy;
    /** 归档人姓名 */
    private String archivedByName;
}
