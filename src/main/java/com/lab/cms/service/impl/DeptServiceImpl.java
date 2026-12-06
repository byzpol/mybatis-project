package com.lab.cms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.dto.DeptSaveDTO;
import com.lab.cms.dto.ListQueryDTO;
import com.lab.cms.entity.SysDept;
import com.lab.cms.mapper.SysDeptMapper;
import com.lab.cms.service.DeptService;
import com.lab.cms.util.TreeUtil;
import com.lab.cms.vo.DeptVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 部门管理服务实现。
 *
 * <h3>ancestors 的维护规则（本类唯一的技术难点）</h3>
 * <p>部门树用"祖先串"表达层级：根部门是 {@code "0"}，其子部门是 {@code "0,100"}，
 * 孙部门是 {@code "0,100,101"}。这样"本部门及以下"只要一条
 * {@code FIND_IN_SET(100, ancestors)} 就能捞出整棵子树。
 *
 * <p>代价是<b>移动部门时必须级联更新所有子孙的 ancestors</b>（见 {@link #update}）。
 * 不做级联的后果很隐蔽：数据权限开始"看不见"或"多看见"某个分支，
 * 而且只在移动过部门之后才出现 —— 属于最容易在答辩现场翻车的坑。
 */
@Service
public class DeptServiceImpl implements DeptService {

    private static final Logger log = LoggerFactory.getLogger(DeptServiceImpl.class);

    @Autowired
    private SysDeptMapper sysDeptMapper;

    @Override
    public List<DeptVO> list(ListQueryDTO query) {
        List<DeptVO> all = sysDeptMapper.selectDeptListWithUserCount();
        if (query == null) {
            return all;
        }
        return all.stream()
                .filter(d -> query.getStatus() == null || query.getStatus().equals(d.getStatus()))
                .filter(d -> {
                    if (query.getKeyword() == null || query.getKeyword().trim().isEmpty()) {
                        return true;
                    }
                    String kw = query.getKeyword().trim();
                    return (d.getDeptName() != null && d.getDeptName().contains(kw))
                            || (d.getLeader() != null && d.getLeader().contains(kw));
                })
                .collect(Collectors.toList());
    }

    @Override
    public List<DeptVO> tree(ListQueryDTO query) {
        return TreeUtil.buildDeptTree(list(query));
    }

    @Override
    public DeptVO detail(Long id) {
        return toVO(requireDept(id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long create(DeptSaveDTO dto) {
        Long parentId = dto.getParentId() == null ? 0L : dto.getParentId();
        String ancestors = "0";
        if (parentId != 0L) {
            SysDept parent = requireDept(parentId);
            ancestors = parent.getAncestors() + "," + parent.getId();
        }
        checkNameUnique(parentId, dto.getDeptName(), null);

        SysDept dept = new SysDept();
        dept.setParentId(parentId);
        dept.setAncestors(ancestors);
        dept.setDeptName(dto.getDeptName());
        dept.setOrderNum(dto.getOrderNum() == null ? 0 : dto.getOrderNum());
        dept.setLeader(dto.getLeader());
        dept.setPhone(dto.getPhone());
        dept.setEmail(dto.getEmail());
        dept.setStatus(dto.getStatus() == null ? 1 : dto.getStatus());
        sysDeptMapper.insert(dept);
        log.info("新增部门 | id={} | name={} | ancestors={}",
                dept.getId(), dept.getDeptName(), dept.getAncestors());
        return dept.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(Long id, DeptSaveDTO dto) {
        SysDept exist = requireDept(id);
        Long parentId = dto.getParentId() == null ? exist.getParentId() : dto.getParentId();

        if (parentId != null && parentId.equals(id)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "父部门不能是自己");
        }

        String newAncestors;
        if (parentId == null || parentId == 0L) {
            newAncestors = "0";
            parentId = 0L;
        } else {
            SysDept parent = requireDept(parentId);
            // 不能把部门挂到自己的子孙下面（会把树挂成环，删都删不掉）
            if (parent.getAncestors() != null
                    && ("," + parent.getAncestors() + ",").contains("," + id + ",")) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "不能把部门移动到自己的子部门下");
            }
            newAncestors = parent.getAncestors() + "," + parent.getId();
        }
        checkNameUnique(parentId, dto.getDeptName(), id);

        SysDept update = new SysDept();
        update.setId(id);
        update.setParentId(parentId);
        update.setAncestors(newAncestors);
        update.setDeptName(dto.getDeptName());
        update.setOrderNum(dto.getOrderNum());
        update.setLeader(dto.getLeader());
        update.setPhone(dto.getPhone());
        update.setEmail(dto.getEmail());
        update.setStatus(dto.getStatus());
        sysDeptMapper.updateById(update);

        // ---- 级联维护子孙的 ancestors（移动部门时必做）----
        String oldPath = exist.getAncestors() + "," + exist.getId();
        String newPath = newAncestors + "," + id;
        if (!oldPath.equals(newPath)) {
            int updated = sysDeptMapper.updateDescendantsAncestors(id, oldPath, newPath);
            log.info("部门移动，级联更新子孙祖先串 | deptId={} | {} → {} | 影响子孙数={}",
                    id, oldPath, newPath, updated);
        }
        log.info("修改部门 | id={} | name={}", id, dto.getDeptName());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        SysDept exist = requireDept(id);
        Long children = sysDeptMapper.countChildrenByParentId(id);
        if (children != null && children > 0) {
            throw new BusinessException(ErrorCode.DEPT_HAS_CHILDREN);
        }
        Long users = sysDeptMapper.countUsersByDeptId(id);
        if (users != null && users > 0) {
            throw new BusinessException(ErrorCode.DEPT_HAS_USERS,
                    "该部门下还有 " + users + " 个用户，请先转移");
        }
        sysDeptMapper.deleteById(id);
        log.info("删除部门 | id={} | name={}", id, exist.getDeptName());
    }

    // ==================== 私有方法 ====================

    private SysDept requireDept(Long id) {
        SysDept dept = id == null ? null : sysDeptMapper.selectById(id);
        if (dept == null) {
            throw new BusinessException(ErrorCode.DEPT_NOT_FOUND);
        }
        return dept;
    }

    private void checkNameUnique(Long parentId, String deptName, Long excludeId) {
        QueryWrapper<SysDept> wrapper = new QueryWrapper<SysDept>()
                .eq("parent_id", parentId == null ? 0L : parentId)
                .eq("dept_name", deptName);
        if (excludeId != null) {
            wrapper.ne("id", excludeId);
        }
        Long same = sysDeptMapper.selectCount(wrapper);
        if (same != null && same > 0) {
            throw new BusinessException(ErrorCode.DEPT_NAME_DUPLICATE);
        }
    }

    private DeptVO toVO(SysDept dept) {
        DeptVO vo = new DeptVO();
        vo.setId(dept.getId());
        vo.setParentId(dept.getParentId());
        vo.setAncestors(dept.getAncestors());
        vo.setDeptName(dept.getDeptName());
        vo.setOrderNum(dept.getOrderNum());
        vo.setLeader(dept.getLeader());
        vo.setPhone(dept.getPhone());
        vo.setEmail(dept.getEmail());
        vo.setStatus(dept.getStatus());
        return vo;
    }
}
