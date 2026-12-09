package com.oacloud.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.system.entity.Dept;
import com.oacloud.system.entity.Position;
import com.oacloud.system.entity.User;
import com.oacloud.system.mapper.DeptMapper;
import com.oacloud.system.mapper.PositionMapper;
import com.oacloud.system.mapper.UserMapper;
import com.oacloud.system.service.DeptService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class DeptServiceImpl implements DeptService {

    private final DeptMapper deptMapper;
    private final UserMapper userMapper;
    private final PositionMapper positionMapper;

    @Override
    public List<Map<String, Object>> getDeptList() {
        return deptMapper.selectDeptList();
    }

    @Override
    public Map<String, Object> getDeptDetail(Long deptId) {
        return deptMapper.selectDeptDetail(deptId);
    }

    @Override
    public List<Map<String, Object>> getDepartmentManagers() {
        return userMapper.selectDepartmentManagers();
    }

    @Override
    public boolean addDept(Dept dept) {
        prepareDept(dept, false);
        // 创建时间属于服务端审计字段，不接受客户端指定。
        dept.setDeptCreate(new Date());
        return deptMapper.insert(dept) > 0;
    }

    @Override
    public boolean updateDept(Dept dept) {
        Dept existing = dept.getDeptId() == null ? null : deptMapper.selectById(dept.getDeptId());
        if (existing == null) {
            throw new BusinessException("部门不存在");
        }
        prepareDept(dept, true);
        // 编辑部门时保留最初创建时间，避免客户端篡改。
        dept.setDeptCreate(existing.getDeptCreate());
        return deptMapper.updateById(dept) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteDept(Long deptId) {
        if (deptId == null || deptMapper.selectById(deptId) == null) {
            throw new BusinessException("部门不存在");
        }

        List<Long> deptIds = new ArrayList<>();
        collectDeptIds(deptId, deptIds);
        for (Long id : deptIds) {
            if (userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getDeptId, id)) > 0) {
                throw new BusinessException("该部门或其子部门下仍有员工，不能删除");
            }
            if (positionMapper.selectCount(new LambdaQueryWrapper<Position>().eq(Position::getDeptId, id)) > 0) {
                throw new BusinessException("该部门或其子部门下仍有关联职位，不能删除");
            }
        }

        for (int index = deptIds.size() - 1; index >= 0; index--) {
            deptMapper.deleteById(deptIds.get(index));
        }
        return true;
    }

    private void prepareDept(Dept dept, boolean updating) {
        if (dept.getDeptName() == null || dept.getDeptName().trim().isEmpty()) {
            throw new BusinessException("部门名称不能为空");
        }
        dept.setDeptName(dept.getDeptName().trim());
        if (dept.getParentId() == null) {
            dept.setParentId(0L);
        }
        if (updating && wouldCreateCycle(dept.getDeptId(), dept.getParentId())) {
            throw new BusinessException("父部门不能选择自身或其子部门");
        }
        if (dept.getParentId() != 0 && deptMapper.selectById(dept.getParentId()) == null) {
            throw new BusinessException("父部门不存在");
        }
        if (dept.getManagerId() != null && userMapper.countActiveDepartmentManager(dept.getManagerId()) == 0) {
            throw new BusinessException("部门经理必须选择在职且角色为部门经理的用户");
        }
    }

    private void collectDeptIds(Long parentId, List<Long> ids) {
        ids.add(parentId);
        List<Dept> children = deptMapper.selectList(
                new LambdaQueryWrapper<Dept>().eq(Dept::getParentId, parentId));
        for (Dept child : children) {
            collectDeptIds(child.getDeptId(), ids);
        }
    }

    private boolean wouldCreateCycle(Long deptId, Long parentId) {
        Long currentId = parentId;
        while (currentId != null && currentId != 0) {
            if (deptId.equals(currentId)) {
                return true;
            }
            Dept current = deptMapper.selectById(currentId);
            if (current == null) {
                return false;
            }
            currentId = current.getParentId();
        }
        return false;
    }
}
