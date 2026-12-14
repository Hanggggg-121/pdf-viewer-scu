package com.course.pdfmanager.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ChangePasswordRequest {

    @NotBlank(message = "请输入原口令")
    private String oldPassword;

    @NotBlank(message = "请输入新口令")
    @Size(min = 8, max = 32, message = "口令长度不得少于 8 位")
    @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).*$", message = "口令需同时包含字母与数字")
    private String newPassword;

    @NotBlank(message = "请再次输入新口令")
    private String confirmPassword;
}
