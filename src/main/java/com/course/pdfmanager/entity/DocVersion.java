package com.course.pdfmanager.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_doc_version")
public class DocVersion {

    @TableId(type = IdType.AUTO)
    private Integer versionId;
    private Integer docId;
    private Integer versionNo;
    private String filePath;
    private Integer changeUser;
    private LocalDateTime changeTime;
    private String changeNote;
}
