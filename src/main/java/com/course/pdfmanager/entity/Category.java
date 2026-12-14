package com.course.pdfmanager.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("t_category")
public class Category {

    @TableId(type = IdType.AUTO)
    private Integer catId;
    private String catName;
    private Integer parentId;

    /** 非数据库字段：当前分类下可用文档数。 */
    @TableField(exist = false)
    private Long docCount;
}
