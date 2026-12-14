package com.course.pdfmanager.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.course.pdfmanager.entity.Annotation;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AnnotationMapper extends BaseMapper<Annotation> {
}
