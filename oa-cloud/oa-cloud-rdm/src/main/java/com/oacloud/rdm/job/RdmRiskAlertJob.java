package com.oacloud.rdm.job;

import com.oacloud.rdm.service.RdmAlertService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 经营预警定时生成。
 *
 * <p>08:30 跑，赶在上班前把该看的摆到责任人面前。选这个时间是因为预警的价值在于
 * "今天一上班就知道先干哪件事"，跑到半夜没人看，跑到中午已经过了一个上午。</p>
 *
 * <p>多实例部署时每个实例都会触发，靠数据库唯一键去重，不会产生重复预警。
 * 不用分布式锁，是因为这件事本身幂等——比加锁简单，也比加锁不容易出错。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RdmRiskAlertJob {

    private final RdmAlertService alertService;

    @Scheduled(cron = "${rdm.alert.cron:0 30 8 * * ?}")
    public void dailyGenerate() {
        try {
            Map<String, Object> r = alertService.generate(null);
            log.info("经营预警定时生成完成：日期 {}，当日共 {} 条，待处理 {} 条",
                    r.get("bizDate"), r.get("total"), r.get("pending"));
        } catch (Exception e) {
            /* 定时任务不能把异常抛出去，否则下次调度可能被框架停掉 */
            log.error("经营预警定时生成失败", e);
        }

        /*
         * 推送单独 try：生成成功但推送失败时，台账里已经有数据，
         * 不能因为群机器人挂了就让这一步也记成"生成失败"，那样排查时会看错方向。
         */
        try {
            Map<String, Object> p = alertService.pushDaily();
            if (Boolean.TRUE.equals(p.get("skipped"))) {
                log.debug("经营预警推送跳过：{}", p.get("reason"));
            } else {
                log.info("经营预警推送完成：成功 {} 人、失败 {} 人、涉及 {} 条",
                        p.get("pushed"), p.get("failed"), p.get("alertCount"));
            }
        } catch (Exception e) {
            log.error("经营预警推送失败（台账已生成，不影响数据）", e);
        }

        /*
         * 第三次 try：BLOCK 级预警推给 AI 事件触发器（Agent 自动分析+起草处理意见@责任人）。
         * 独立 try 的理由同上——AI 服务挂了不影响预警生成与推送这两个主业。
         */
        try {
            alertService.dispatchAiTriggers();
        } catch (Exception e) {
            log.warn("BLOCK 预警推送 AI 触发器失败（不影响主流程）", e);
        }
    }
}
