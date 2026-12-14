package com.course.pdfmanager.dto;

import lombok.Data;

@Data
public class SearchQuery {

    private Integer page = 1;
    private Integer size = 10;

    /** 文件名关键字 */
    private String keyword;
    /** 全文检索关键字 */
    private String fullKeyword;

    private Integer categoryId;
    private Integer tagId;
    /** 多标签筛选；tagMatch=AND 时要求同时包含，OR 时命中任一。 */
    private java.util.List<Integer> tagIds;
    private String tagMatch = "OR";
    private Boolean includeSubcategories = Boolean.FALSE;
    private Integer uploadUser;
    /** 上传人（账号或姓名模糊匹配） */
    private String uploader;

    /** 检索模式：fulltext / filename / tag / meta（对应设计说明书 5.3 节 type） */
    private String type;

    private String startTime;
    private String endTime;
    /** 文件大小范围，单位 MB。 */
    private Integer minSizeMb;
    private Integer maxSizeMb;
    /** 多关键词检索；matchMode=AND 时全部命中，OR 时任一命中。 */
    private java.util.List<String> keywords;
    private String matchMode = "OR";

    private Boolean includeArchived = Boolean.FALSE;

    /** uploadTime | fileName | fileSize */
    private String sort = "uploadTime";
    /** asc | desc */
    private String order = "desc";

    /** meta（元数据检索） | full（全文检索） */
    private String mode = "meta";

    /** 精确状态过滤，可选 */
    private Integer status;
}
