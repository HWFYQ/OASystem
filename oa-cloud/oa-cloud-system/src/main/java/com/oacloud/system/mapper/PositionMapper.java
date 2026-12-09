package com.oacloud.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.system.entity.Position;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 职位 Mapper - 对齐 aoa_position 新字段 (name/level/describe/dept_id/create_time)
 */
@Mapper
public interface PositionMapper extends BaseMapper<Position> {

    /**
     * 查询职位列表（含部门名称）
     */
    @Select("SELECT p.*, d.dept_name as deptName FROM aoa_position p " +
            "LEFT JOIN aoa_dept d ON p.dept_id = d.dept_id ORDER BY p.level, p.position_id")
    List<Map<String, Object>> selectPositionList();

    /**
     * 根据部门ID查询职位
     */
    @Select("SELECT * FROM aoa_position WHERE dept_id = #{deptId} ORDER BY level")
    List<Position> selectByDeptId(@Param("deptId") Long deptId);
}
