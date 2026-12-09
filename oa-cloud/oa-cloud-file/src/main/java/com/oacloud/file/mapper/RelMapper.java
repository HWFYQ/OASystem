package com.oacloud.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.file.entity.Rel;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 文件通用关系 Mapper - aoa_rel（分享/收藏）
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用 CRUD，另提供"我收到的共享"4 表联合查询。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface RelMapper extends BaseMapper<Rel> {

    /**
     * 收到的共享资源（文件段 UNION 文件夹段）：
     * 文件按"分享给本人 或 分享给本人所在部门"命中，归属人姓名/分享权限/扩展信息一并带出。
     */
    @Select("SELECT 'FILE' AS resourceType, f.file_id AS resourceId, f.file_name AS fileName, " +
            "f.file_size AS fileSize, f.file_shuffix AS fileShuffix, f.file_type AS fileType, " +
            "f.file_path AS filePath, f.path_id AS pathId, f.user_id AS ownerId, f.upload_time AS uploadTime, " +
            "COALESCE(NULLIF(u.user_realname, ''), u.user_name) AS ownerName, r.status_key AS permission, r.extra AS shareExtra " +
            "FROM aoa_rel r JOIN aoa_file_list f ON r.source_id = f.file_id " +
            "LEFT JOIN aoa_user u ON f.user_id = u.user_id " +
            "WHERE f.is_deleted = 0 AND ((r.rel_type = 'FILE_SHARE_USER' AND r.target_id = #{userId}) " +
            "OR (r.rel_type = 'FILE_SHARE_DEPT' AND r.target_id = " +
            "(SELECT dept_id FROM aoa_user WHERE user_id = #{userId}))) " +
            "UNION ALL " +
            "SELECT 'FOLDER' AS resourceType, p.path_id AS resourceId, p.path_name AS fileName, " +
            "NULL AS fileSize, NULL AS fileShuffix, 'folder' AS fileType, NULL AS filePath, " +
            "p.parent_id AS pathId, p.path_user AS ownerId, p.create_time AS uploadTime, " +
            "COALESCE(NULLIF(u.user_realname, ''), u.user_name) AS ownerName, r.status_key AS permission, r.extra AS shareExtra " +
            "FROM aoa_rel r JOIN aoa_file_path p ON r.source_id = p.path_id " +
            "LEFT JOIN aoa_user u ON p.path_user = u.user_id " +
            "WHERE p.is_deleted = 0 AND ((r.rel_type = 'FOLDER_SHARE_USER' AND r.target_id = #{userId}) " +
            "OR (r.rel_type = 'FOLDER_SHARE_DEPT' AND r.target_id = " +
            "(SELECT dept_id FROM aoa_user WHERE user_id = #{userId})))")
    List<Map<String, Object>> selectSharedResources(@Param("userId") Long userId);
}
