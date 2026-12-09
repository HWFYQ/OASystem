package com.oacloud.im.service;

import com.oacloud.im.vo.ContactVO;
import com.oacloud.im.vo.DeptVO;
import jakarta.annotation.Resource;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * IM 联系人服务：直接查 aoa_dept / aoa_user 表组装联系人树数据。
 * 只列在职（ACTIVE）用户；账号有效期到期的标记为离职态（status=0）。
 */
// @Service：注册为业务 Bean
@Service
public class ImContactService {

    /** JdbcTemplate：跨表只读查询（IM 与用户/部门同库直连） */
    @Resource
    private JdbcTemplate jdbcTemplate;

    /** 部门列表（含部门电话，按部门ID升序） */
    public List<DeptVO> listDepts() {
        String sql = "SELECT dept_id as deptId, dept_name as deptName, dept_tel as deptTel, parent_id as parentId " +
                "FROM aoa_dept ORDER BY dept_id";
        // BeanPropertyRowMapper：按列别名自动装配到 VO 的同名字段
        return jdbcTemplate.query(sql, new BeanPropertyRowMapper<>(DeptVO.class));
    }

    /** 在职联系人列表（关联部门名，CASE WHEN 推导在职状态） */
    public List<ContactVO> listContacts() {
        String sql = "SELECT u.user_id as userId, u.user_name as userName, u.user_realname as realName, u.user_image as avatar, " +
                "u.dept_id as deptId, d.dept_name as deptName, u.user_tel as userTel, u.user_mobile as userMobile, " +
                "(CASE WHEN u.account_status = 'ACTIVE' AND (u.valid_until IS NULL OR u.valid_until >= CURDATE()) THEN 1 ELSE 0 END) as status " +
                "FROM aoa_user u LEFT JOIN aoa_dept d ON u.dept_id = d.dept_id " +
                "WHERE u.account_status = 'ACTIVE' " +
                "ORDER BY d.dept_id, u.user_id";
        return jdbcTemplate.query(sql, new BeanPropertyRowMapper<>(ContactVO.class));
    }
}
