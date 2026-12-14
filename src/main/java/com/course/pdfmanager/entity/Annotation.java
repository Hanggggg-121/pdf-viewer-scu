package com.course.pdfmanager.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("t_annotation")
public class Annotation {

    @TableId(type = IdType.AUTO)
    private Integer annoId;
    private Integer userId;
    private Integer docId;
    private Integer pageNo;
    private Double posX;
    private Double posY;
    private String content;
}
