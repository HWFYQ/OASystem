package com.oacloud.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.system.entity.Dept;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 部门 Mapper - 对齐 aoa_dept 新字段 (dept_name/parent_id/dept_floor/dept_tel/dept_email/manager_id/dept_create/dept_start)
 */
@Mapper
public interface DeptMapper extends BaseMapper<Dept> {

    /**
     * 查询部门列表（含经理信息、父级部门名称）
     */
    @Select("SELECT d.*, u.user_realname as managerName, pd.dept_name as parentName " +
            "FROM aoa_dept d " +
            "LEFT JOIN aoa_user u ON d.manager_id = u.user_id " +
            "LEFT JOIN aoa_dept pd ON d.parent_id = pd.dept_id " +
            "ORDER BY d.dept_id")
    List<Map<String, Object>> selectDeptList();

    /**
     * 根据ID查询部门详情
     */
    @Select("SELECT d.*, u.user_realname as managerName, pd.dept_name as parentName " +
            "FROM aoa_dept d " +
            "LEFT JOIN aoa_user u ON d.manager_id = u.user_id " +
            "LEFT JOIN aoa_dept pd ON d.parent_id = pd.dept_id " +
            "WHERE d.dept_id = #{deptId}")
    Map<String, Object> selectDeptDetail(@Param("deptId") Long deptId);
}
