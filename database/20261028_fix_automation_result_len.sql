/*
 * 修复：手动执行智能表格规则时报 "Data too long for column 'last_run_result'"
 *
 * 根因：SheetAutomationEngine.statRule 写的是整次运行的 JSON 摘要，
 *       按 900 字符截断（abbreviate），但列是 varchar(500)。
 *       失败那一侧的 error 消息往往很长（带 SQL 和异常链），一写就溢出。
 *       更糟的是溢出异常发生在 catch 分支里，会把真正的失败原因顶掉。
 *
 * 处理：列放宽到 2000，与代码的 900 截断留出余量；
 *       同时代码里 statRule 已改为写失败只告警，不再影响执行结果。
 *
 * 幂等：MODIFY 重复执行结果一致。
 */
ALTER TABLE aoa_automation_rule
    MODIFY COLUMN last_run_result VARCHAR(2000) NULL COMMENT '最近执行结果摘要';

/* 校验 */
SELECT column_name, column_type, column_comment
FROM information_schema.columns
WHERE table_schema = 'oasys'
  AND table_name = 'aoa_automation_rule'
  AND column_name = 'last_run_result';
