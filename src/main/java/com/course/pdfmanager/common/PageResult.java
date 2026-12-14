package com.course.pdfmanager.common;

import lombok.Data;

import java.util.List;

@Data
public class PageResult<T> {

    private long total;
    private long page;
    private long size;
    private List<T> list;
    /** 检索耗时（毫秒），用于检索界面展示"耗时"信息 */
    private long elapsedMs;

    public static <T> PageResult<T> of(long total, long page, long size, List<T> list) {
        PageResult<T> r = new PageResult<>();
        r.total = total;
        r.page = page;
        r.size = size;
        r.list = list;
        return r;
    }
}
