package com.course.pdfmanager.common;

import lombok.Data;

/**
 * 统一返回体：code=0 成功，其余为错误码。
 */
@Data
public class Result<T> {

    private int code;
    private String message;
    private T data;

    public static <T> Result<T> ok(T data) {
        Result<T> r = new Result<>();
        r.code = 0;
        r.message = "success";
        r.data = data;
        return r;
    }

    public static Result<Void> ok() {
        Result<Void> r = new Result<>();
        r.code = 0;
        r.message = "success";
        r.data = null;
        return r;
    }

    public static <T> Result<T> fail(int code, String message) {
        Result<T> r = new Result<>();
        r.code = code;
        r.message = message;
        return r;
    }
}
