package com.course.pdfmanager.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.course.pdfmanager.entity.DocVersion;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface DocVersionMapper extends BaseMapper<DocVersion> {
}
