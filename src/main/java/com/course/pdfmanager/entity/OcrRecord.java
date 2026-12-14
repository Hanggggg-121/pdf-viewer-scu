package com.course.pdfmanager.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_ocr_record")
public class OcrRecord {

    @TableId(type = IdType.AUTO)
    private Integer recordId;
    private Integer docId;
    private Integer pageNo;
    @TableField("`text`")
    private String text;
    private LocalDateTime ocrTime;
}
