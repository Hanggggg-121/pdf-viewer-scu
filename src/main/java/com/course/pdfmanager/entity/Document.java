package com.course.pdfmanager.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_document")
public class Document {

    @TableId(type = IdType.AUTO)
    private Integer docId;
    private String fileName;
    private String filePath;
    private Long fileSize;
    private String md5;
    private Integer categoryId;
    private Integer uploadUser;
    private LocalDateTime uploadTime;
    private Integer pageCount;
    private Integer status;
    private String meta;
    private LocalDateTime archivedAt;
    private Integer archivedBy;
}
