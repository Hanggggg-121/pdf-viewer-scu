package com.course.pdfmanager.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("t_bookmark")
public class Bookmark {

    @TableId(type = IdType.AUTO)
    private Integer bookmarkId;
    private Integer userId;
    private Integer docId;
    private Integer pageNo;
    private String note;
}
