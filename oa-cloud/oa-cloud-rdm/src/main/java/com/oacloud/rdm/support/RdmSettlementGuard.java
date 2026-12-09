package com.oacloud.rdm.support;

import com.oacloud.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 结项冻结闸门。
 *
 * <p>项目一旦决算批准，账面就冻结了。冻结不能靠"页面上不显示按钮"——
 * 接口能被直接调用，定时任务也照样跑。所以把校验放在真正写库的地方：
 * 成本记账、应收新增、付款申请，进门先问一句"这个项目还能动账吗"。</p>
 */
@Component
@RequiredArgsConstructor
public class RdmSettlementGuard {

    private final JdbcTemplate jdbcTemplate;

    /**
     * 校验项目是否还能发生新的账务。
     *
     * @throws BusinessException 项目已结项决算时抛出
     */
    public void assertOpen(Long projectId) {
        if (projectId == null) return;
        String status;
        try {
            status = jdbcTemplate.queryForObject(
                    "SELECT status FROM rdm_project WHERE project_id = ?", String.class, projectId);
        } catch (EmptyResultDataAccessException e) {
            return;
        }
        if ("CLOSED".equals(status)) {
            throw new BusinessException("项目已结项决算，账面已冻结，不能再发生成本或应收。"
                    + "如确需调整，请先撤销决算单。");
        }
    }

    /** 项目是否已冻结 */
    public boolean isClosed(Long projectId) {
        if (projectId == null) return false;
        try {
            String status = jdbcTemplate.queryForObject(
                    "SELECT status FROM rdm_project WHERE project_id = ?", String.class, projectId);
            return "CLOSED".equals(status);
        } catch (EmptyResultDataAccessException e) {
            return false;
        }
    }
}
