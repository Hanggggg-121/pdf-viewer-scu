package com.course.pdfmanager.common;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class SessionUser {

    private Integer userId;
    private String userName;
    private String realName;
    private String role;
    private String token;
    private LocalDateTime expireAt;
}
