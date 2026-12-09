package com.oacloud.rdm.sheet.adapter;

import java.util.List;
import java.util.Map;

/**
 * MAPPED 表的写入出口。
 *
 * <p>表格服务不能直接 UPDATE 业务表——写入必须经过 Adapter：
 * 校验字段白名单、校验值域、校验行级可见范围，必要时触发业务联动（如父任务进度重算）。
 * 这样"表格里改的"和"门禁查的"始终是同一份数据。</p>
 */
public interface SheetWriteAdapter {

    /** 该 Adapter 负责的表 code（sheet_table.table_code） */
    String tableCode();

    /**
     * 更新单条记录的单个字段。
     *
     * @return 影响行数等信息，供前端提示
     */
    Map<String, Object> update(Long userId, Long recordId, String fieldKey, Object value);

    /**
     * 批量更新：逐条走 update，保证每一条都过权限与可见性校验，不做"一条 SQL 批量改"。
     */
    default Map<String, Object> batchUpdate(Long userId, List<Long> recordIds, String fieldKey, Object value) {
        if (recordIds == null || recordIds.isEmpty()) throw new IllegalArgumentException("请选择要修改的记录");
        int updated = 0;
        for (Long id : recordIds) {
            Object n = update(userId, id, fieldKey, value).get("updated");
            updated += n instanceof Number num ? num.intValue() : 0;
        }
        return Map.of("updated", updated, "requested", recordIds.size(), "field", fieldKey, "value", value);
    }
}
