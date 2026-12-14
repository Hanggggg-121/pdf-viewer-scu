package com.course.pdfmanager.common;

/**
 * 与设计说明书约定的业务错误码。
 */
public final class ErrorCode {

    public static final int OK = 0;
    public static final int PARAM_INVALID = 4000;
    public static final int UNAUTHORIZED = 401;
    public static final int FORBIDDEN = 403;
    public static final int ACCOUNT_NOT_FOUND = 1001;
    public static final int PASSWORD_WRONG = 1002;
    public static final int ACCOUNT_DISABLED = 1003;
    public static final int FILE_TOO_LARGE = 2001;
    public static final int FILE_CORRUPTED = 2002;
    public static final int STORAGE_FAILED = 2003;
    public static final int NOT_FOUND = 2004;
    public static final int DUPLICATE = 2005;
    public static final int NO_PERMISSION = 3001;
    public static final int SERVER_ERROR = 5000;

    private ErrorCode() {
    }
}
