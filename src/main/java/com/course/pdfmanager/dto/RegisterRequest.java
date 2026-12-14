package com.course.pdfmanager.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class RegisterRequest {

    @NotBlank(message = "登录账号不能为空")
    @Size(min = 4, max = 20, message = "账号长度需为 4-20 个字符")
    @Pattern(regexp = "^[A-Za-z0-9_]+$", message = "账号只能由字母、数字与下划线组成")
    private String userName;

    @NotBlank(message = "密码不能为空")
    @Size(min = 8, max = 32, message = "口令长度不得少于 8 位")
    @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).*$", message = "口令需同时包含字母与数字")
    private String password;

    @NotBlank(message = "请再次输入密码")
    private String confirmPassword;

    @NotBlank(message = "请填写真实姓名")
    @Size(max = 50, message = "真实姓名不能超过 50 个字符")
    private String realName;

    private String email;

    @Pattern(regexp = "^$|^1[3-9]\\d{9}$", message = "联系方式格式不正确")
    private String phone;
}
