package com.oacloud.common.config;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Date;

/**
 * MyBatis Plus 自动填充处理器
 * 仅填充 createTime / updateTime 基础字段，
 * 不再对不存在的 createBy/updateBy 或各业务表专属字段做关联填充。
 *
 * <p>工作原理：实体字段标注 @TableField(fill = FieldFill.INSERT / INSERT_UPDATE) 后，
 * MyBatis-Plus 在执行 insert/update SQL 前会回调本类的 insertFill / updateFill，
 * 把指定值写入这些字段，实现审计字段的全局自动填充。</p>
 */
// @Component：注册为 Spring Bean，MyBatis-Plus 启动时会自动收集 MetaObjectHandler 实现类
@Component
public class MybatisMetaObjectHandler implements MetaObjectHandler {

    /**
     * 插入时自动填充回调：同时兼容 LocalDateTime 与 java.util.Date 两种日期类型，
     * strictInsertFill 只在字段值为空时填充，不会覆盖调用方已显式设置的值。
     */
    @Override
    public void insertFill(MetaObject metaObject) {
        // 兼容 LocalDateTime 与 Date 两种日期类型
        this.strictInsertFill(metaObject, "createTime", LocalDateTime.class, LocalDateTime.now());
        this.strictInsertFill(metaObject, "createTime", Date.class, new Date());
        this.strictInsertFill(metaObject, "updateTime", LocalDateTime.class, LocalDateTime.now());
        this.strictInsertFill(metaObject, "updateTime", Date.class, new Date());
    }

    /**
     * 更新时自动填充回调：仅刷新 updateTime（创建时间保持不变）。
     */
    @Override
    public void updateFill(MetaObject metaObject) {
        this.strictUpdateFill(metaObject, "updateTime", LocalDateTime.class, LocalDateTime.now());
        this.strictUpdateFill(metaObject, "updateTime", Date.class, new Date());
    }
}
