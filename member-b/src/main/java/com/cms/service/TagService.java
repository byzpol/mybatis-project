package com.cms.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.cms.dto.TagSaveDTO;
import com.cms.dto.TagStatusDTO;
import com.cms.entity.Tag;

/**
 * 标签库业务接口。
 */
public interface TagService {

    /** 分页查询标签，支持按名称模糊、状态筛选 */
    IPage<Tag> page(int page, int size, String tagName, Integer status);

    /** 按主键查询标签 */
    Tag getById(Long id);

    /** 新增标签（名称唯一，初始使用次数 0，默认启用） */
    void create(TagSaveDTO dto);

    /** 编辑标签（名称唯一） */
    void update(TagSaveDTO dto);

    /** 启用/停用标签 */
    void changeStatus(TagStatusDTO dto);

    /** 逻辑删除标签（被文章引用时拒绝） */
    void remove(Long id);
}
