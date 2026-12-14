package com.course.pdfmanager.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class LoginRequest {

    @NotBlank(message = "请输入登录账号")
    private String userName;

    @NotBlank(message = "请输入密码")
    private String password;

    private Boolean remember;
}
