package com.course.pdfmanager.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.course.pdfmanager.entity.Tag;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface TagMapper extends BaseMapper<Tag> {
}
