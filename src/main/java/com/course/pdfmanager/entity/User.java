package com.course.pdfmanager.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_user")
public class User {

    @TableId(type = IdType.AUTO)
    private Integer userId;
    private String userName;
    private String password;
    private String realName;
    private String role;
    private String email;
    private String phone;
    private Integer status;
    private LocalDateTime createTime;
}
