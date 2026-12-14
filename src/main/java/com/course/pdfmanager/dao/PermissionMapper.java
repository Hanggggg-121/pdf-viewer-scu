package com.course.pdfmanager.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.course.pdfmanager.entity.Permission;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface PermissionMapper extends BaseMapper<Permission> {
}
