package com.course.pdfmanager.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.course.pdfmanager.entity.Document;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface DocumentMapper extends BaseMapper<Document> {
}
