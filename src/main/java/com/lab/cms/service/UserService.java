package com.lab.cms.service;

import com.lab.cms.common.result.PageResult;
import com.lab.cms.dto.UserQueryDTO;
import com.lab.cms.dto.UserSaveDTO;
import com.lab.cms.dto.UserUpdateDTO;
import com.lab.cms.vo.UserVO;

import java.util.List;

/**
 * 用户管理服务。
 */
public interface UserService {

    /** 分页查询（受数据权限约束） */
    PageResult<UserVO> page(UserQueryDTO query);

    /** 详情（含部门名与角色ID列表） */
    UserVO detail(Long id);

    /** 新增账号 */
    Long create(UserSaveDTO dto);

    /** 修改账号（不含登录名） */
    void update(Long id, UserUpdateDTO dto);

    /** 逻辑删除 */
    void delete(Long id);

    /** 批量逻辑删除 */
    int batchDelete(List<Long> ids);

    /** 启用/禁用 */
    void changeStatus(Long id, Integer status);

    /** 重置密码（管理员） */
    void resetPassword(Long id, String newPassword);

    /** 全量覆盖角色 */
    void assignRoles(Long id, List<Long> roleIds);

    /** 查用户持有的角色ID列表 */
    List<Long> getRoleIds(Long id);

    /** 启用状态用户下拉列表（审批人/目标用户选择用） */
    List<UserVO> options();

    /**
     * 导出用户为 CSV（带 UTF-8 BOM，Excel 可直接打开）。
     *
     * <p>⚠️ 数据权限与列表一致：别人的部门导出不出来。
     * 单次最多 {@code USER_EXPORT_MAX_ROWS} 行，超出部分由 SQL 的 LIMIT 截断。
     *
     * @param query 与列表相同的筛选条件
     * @return CSV 字节（BOM + 表头 + 数据）
     */
    byte[] exportCsv(UserQueryDTO query);

    /**
     * 导出用列表（异步任务调用）：与 {@link #exportCsv} 同一套筛选与数据权限，但返回结构化数据，
     * 由任务执行器自己写文件、自己推进度。
     */
    java.util.List<com.lab.cms.vo.UserVO> listForExport(UserQueryDTO query, int limit);
}
