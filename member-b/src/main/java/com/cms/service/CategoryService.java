package com.cms.service;

import com.cms.dto.CategoryQueryDTO;
import com.cms.dto.CategorySaveDTO;
import com.cms.dto.CategorySortItem;
import com.cms.dto.CategoryStatusDTO;
import com.cms.entity.Category;
import com.cms.vo.CategoryTreeVO;

import java.util.List;

/**
 * 分类业务接口（多级分类维护）。
 */
public interface CategoryService {

    /** 按主键查询分类，不存在返回 null */
    Category getById(Long id);

    /** 查询全部分类（扁平列表，已过滤逻辑删除） */
    List<Category> listAll();

    /** 查询多级分类树（供成员A、成员D 使用） */
    List<CategoryTreeVO> tree();

    /** 新增分类（提交审批，初始为草稿/待审批） */
    void create(CategorySaveDTO dto);

    /** 编辑分类（提交审批） */
    void update(CategorySaveDTO dto);

    /** 逻辑删除分类（先校验子节点，文章占用校验在 B-08 接入） */
    void remove(Long id);

    /** 批量更新排序（一个事务） */
    void batchUpdateSort(List<CategorySortItem> items);

    /** 提交启用/停用申请（走审批，不直接改状态） */
    void submitStatusChange(CategoryStatusDTO dto);

    /** 懒加载某父节点的直接子节点（前端逐级展开，避免一次加载全树） */
    List<Category> listChildren(Long parentId);

    /** 查询指定根节点下的子树（含根节点） */
    List<CategoryTreeVO> subtree(Long rootId);

    /** 多维筛选查询（名称/编码/状态/层级/父级组合，默认多维排序） */
    List<Category> search(CategoryQueryDTO query);
}
