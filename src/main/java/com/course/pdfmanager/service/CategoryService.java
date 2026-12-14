package com.course.pdfmanager.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.course.pdfmanager.common.BusinessException;
import com.course.pdfmanager.common.ErrorCode;
import com.course.pdfmanager.common.SessionUser;
import com.course.pdfmanager.dao.CategoryMapper;
import com.course.pdfmanager.dao.DocumentMapper;
import com.course.pdfmanager.entity.Category;
import com.course.pdfmanager.entity.Document;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CategoryService {

    private final CategoryMapper categoryMapper;
    private final DocumentMapper documentMapper;
    private final LogService logService;

    public List<Category> list() {
        List<Category> categories = categoryMapper.selectList(
                new QueryWrapper<Category>().orderByAsc("parent_id").orderByAsc("cat_id"));
        for (Category category : categories) {
            Long count = documentMapper.selectCount(new QueryWrapper<Document>()
                    .eq("category_id", category.getCatId())
                    .ne("status", DocumentService.STATUS_DELETED)
                    .ne("status", DocumentService.STATUS_ARCHIVED));
            category.setDocCount(count == null ? 0L : count);
        }
        return categories;
    }

    public Category add(String catName, Integer parentId, SessionUser user, String ip) {
        if (!StringUtils.hasText(catName)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "分类名称不能为空");
        }
        String name = catName.trim();
        if (parentId != null && categoryMapper.selectById(parentId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "父分类不存在");
        }
        if (parentId != null && depthOf(parentId) >= 3) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "分类层级最多 3 级，当前父分类已达上限");
        }
        if (existsName(name, parentId)) {
            throw new BusinessException(ErrorCode.DUPLICATE, "分类名称重复：" + name);
        }
        Category category = new Category();
        category.setCatName(name);
        category.setParentId(parentId);
        categoryMapper.insert(category);
        logService.record(user.getUserId(), "CATEGORY_ADD", "新增分类：" + name, ip);
        return category;
    }

    public void rename(Integer catId, String catName, SessionUser user, String ip) {
        if (!StringUtils.hasText(catName)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "分类名称不能为空");
        }
        Category category = categoryMapper.selectById(catId);
        if (category == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "分类不存在");
        }
        String name = catName.trim();
        if (!name.equals(category.getCatName()) && existsName(name, category.getParentId())) {
            throw new BusinessException(ErrorCode.DUPLICATE, "分类名称重复：" + name);
        }
        category.setCatName(name);
        categoryMapper.updateById(category);
        logService.record(user.getUserId(), "CATEGORY_RENAME", "重命名分类：" + catId + " -> " + name, ip);
    }

    public void delete(Integer catId, SessionUser user, String ip) {
        Category category = categoryMapper.selectById(catId);
        if (category == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "分类不存在");
        }
        long children = categoryMapper.selectCount(new QueryWrapper<Category>().eq("parent_id", catId));
        if (children > 0) {
            throw new BusinessException(ErrorCode.DUPLICATE, "该分类下存在子分类，请先删除或迁移子分类");
        }
        long docs = documentMapper.selectCount(new QueryWrapper<Document>()
                .eq("category_id", catId).ne("status", 4));
        if (docs > 0) {
            throw new BusinessException(ErrorCode.DUPLICATE, "该分类下存在 " + docs + " 份文档，请先迁移文档归属");
        }
        categoryMapper.deleteById(catId);
        logService.record(user.getUserId(), "CATEGORY_DELETE", "删除分类：" + category.getCatName(), ip);
    }

    public void move(Integer catId, Integer parentId, SessionUser user, String ip) {
        Category category = categoryMapper.selectById(catId);
        if (category == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "分类不存在");
        }
        if (parentId != null) {
            if (parentId.equals(catId)) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "不能将分类移动到自身下面");
            }
            Category parent = categoryMapper.selectById(parentId);
            if (parent == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "目标父分类不存在");
            }
            if (isDescendant(parentId, catId)) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "不能将分类移动到自己的子分类下面");
            }
            int parentDepth = depthOf(parentId);
            int subtreeHeight = subtreeHeight(catId);
            if (parentDepth + subtreeHeight > 3) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "分类层级最多 3 级，当前移动会超过上限");
            }
        }
        if (existsName(category.getCatName(), parentId, category.getCatId())) {
            throw new BusinessException(ErrorCode.DUPLICATE,
                    "目标分类下已存在同名分类：" + category.getCatName());
        }
        category.setParentId(parentId);
        categoryMapper.updateById(category);
        logService.record(user.getUserId(), "CATEGORY_MOVE",
                "移动分类：" + category.getCatName() + "，新父分类=" + (parentId == null ? "无" : parentId), ip);
    }

    public void batchClassify(List<Integer> docIds, Integer categoryId, SessionUser user, String ip) {
        if (docIds == null || docIds.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请选择需要归类的文档");
        }
        if (categoryId != null && categoryMapper.selectById(categoryId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "分类不存在");
        }
        int changed = 0;
        for (Integer docId : docIds.stream().filter(java.util.Objects::nonNull).distinct().toList()) {
            Document doc = documentMapper.selectById(docId);
            if (doc == null || (doc.getStatus() != null && doc.getStatus() == DocumentService.STATUS_DELETED)) {
                continue;
            }
            if (doc.getStatus() != null && doc.getStatus() == DocumentService.STATUS_ABNORMAL) {
                continue;
            }
            doc.setCategoryId(categoryId);
            documentMapper.updateById(doc);
            changed++;
        }
        logService.record(user.getUserId(), "DOC_BATCH_CATEGORY",
                "批量归类 " + changed + " 份文档，分类=" + (categoryId == null ? "未分类" : categoryId), ip);
    }

    private boolean isDescendant(Integer candidateId, Integer ancestorId) {
        Integer current = candidateId;
        int guard = 0;
        while (current != null && guard++ < 10) {
            if (current.equals(ancestorId)) {
                return true;
            }
            Category node = categoryMapper.selectById(current);
            current = node == null ? null : node.getParentId();
        }
        return false;
    }

    private int subtreeHeight(Integer catId) {
        int childHeight = 0;
        for (Category child : categoryMapper.selectList(new QueryWrapper<Category>().eq("parent_id", catId))) {
            childHeight = Math.max(childHeight, subtreeHeight(child.getCatId()));
        }
        return 1 + childHeight;
    }

    private boolean existsName(String name, Integer parentId) {
        return existsName(name, parentId, null);
    }

    private boolean existsName(String name, Integer parentId, Integer excludeId) {
        QueryWrapper<Category> qw = new QueryWrapper<Category>().eq("cat_name", name);
        if (parentId == null) {
            qw.isNull("parent_id");
        } else {
            qw.eq("parent_id", parentId);
        }
        if (excludeId != null) {
            qw.ne("cat_id", excludeId);
        }
        Long count = categoryMapper.selectCount(qw);
        return count != null && count > 0;
    }

    private int depthOf(Integer catId) {
        int depth = 1;
        Category current = categoryMapper.selectById(catId);
        while (current != null && current.getParentId() != null && depth < 10) {
            depth++;
            current = categoryMapper.selectById(current.getParentId());
        }
        return depth;
    }
}
