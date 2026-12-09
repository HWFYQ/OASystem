package com.oacloud.discuss.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 查询帖子作者的展示名称。 */
// @Mapper：标记 MyBatis 映射接口（只读用户表，故不继承 BaseMapper）
@Mapper
public interface UserMapper {

    /**
     * 按 ID 批量查询作者显示名（真实姓名/账号名）。
     *
     * <p>&lt;script&gt; 动态 SQL：&lt;foreach&gt; 把集合展开成 IN (?, ?, ...) 占位符，
     * 预编译参数防注入。</p>
     */
    @Select("""
            <script>
            SELECT user_id AS userId, user_realname AS userRealname, user_name AS userName
            FROM aoa_user
            WHERE user_id IN
            <foreach collection='userIds' item='userId' open='(' separator=',' close=')'>
                #{userId}
            </foreach>
            </script>
            """)
    List<Map<String, Object>> selectDisplayNamesByIds(@Param("userIds") Collection<Long> userIds);
}
