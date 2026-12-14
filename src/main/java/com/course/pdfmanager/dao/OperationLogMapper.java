package com.course.pdfmanager.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.course.pdfmanager.entity.OperationLog;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface OperationLogMapper extends BaseMapper<OperationLog> {
}
