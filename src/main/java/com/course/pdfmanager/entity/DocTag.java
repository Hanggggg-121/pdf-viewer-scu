package com.course.pdfmanager.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("t_doc_tag")
public class DocTag {

    @TableId(value = "doc_id", type = IdType.INPUT)
    private Integer docId;
    private Integer tagId;
}
