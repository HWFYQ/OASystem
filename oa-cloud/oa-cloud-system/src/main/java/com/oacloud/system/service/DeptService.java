package com.oacloud.system.service;

import com.oacloud.system.entity.Dept;

import java.util.List;
import java.util.Map;

/**
 * 部门服务接口
 */
public interface DeptService {

    List<Map<String, Object>> getDeptList();

    Map<String, Object> getDeptDetail(Long deptId);

    List<Map<String, Object>> getDepartmentManagers();

    boolean addDept(Dept dept);

    boolean updateDept(Dept dept);

    boolean deleteDept(Long deptId);
}
