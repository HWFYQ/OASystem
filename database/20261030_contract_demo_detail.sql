USE oasys;

-- 为三份演示合同补明细与收付款计划，让台账「查看」预览出来是一份完整文书
-- 金额与合同总额保持一致：285万 / 168万 / 205万

UPDATE rdm_contract_doc SET
  details_json = '[{"name":"协同办公平台 V3.0 平台许可","spec":"1000 并发用户","unit":"套","qty":1,"price":1800000,"remark":"永久授权"},{"name":"定制开发与实施","spec":"流程/公文/门户","unit":"人月","qty":6,"price":120000,"remark":"含驻场实施"},{"name":"一年运维服务","spec":"7x24 响应","unit":"年","qty":1,"price":330000,"remark":"上线后起算"}]',
  plans_json = '[{"period":"第一期（预付款）","planAmount":1140000,"planDate":"2026-07-15","actualAmount":1140000,"actualDate":"2026-07-14","status":"DONE","remark":"合同签订后 15 日内"},{"period":"第二期（上线款）","planAmount":1140000,"planDate":"2027-01-15","actualAmount":0,"actualDate":"","status":"PLANNED","remark":"系统上线验收后"},{"period":"第三期（质保金）","planAmount":570000,"planDate":"2027-07-15","actualAmount":0,"actualDate":"","status":"PLANNED","remark":"质保期满支付"}]'
WHERE contract_code = 'HT2026-R-001';

UPDATE rdm_contract_doc SET
  details_json = '[{"name":"移动办公 APP 开发","spec":"iOS + Android","unit":"人月","qty":8,"price":180000,"remark":"含后端接口"},{"name":"UI/UX 设计","spec":"全流程设计稿","unit":"项","qty":1,"price":240000,"remark":"含交互原型"}]',
  plans_json = '[{"period":"第一期（启动款）","planAmount":840000,"planDate":"2026-08-05","actualAmount":840000,"actualDate":"2026-08-04","status":"DONE","remark":"合同签订后支付"},{"period":"第二期（验收款）","planAmount":840000,"planDate":"2027-01-20","actualAmount":0,"actualDate":"","status":"PLANNED","remark":"双端验收通过后"}]'
WHERE contract_code = 'HT2026-R-002';

UPDATE rdm_contract_doc SET
  details_json = '[{"name":"AI 能力中台基础平台","spec":"模型/工具/编排","unit":"套","qty":1,"price":1200000,"remark":"含许可与部署"},{"name":"模型微调与集成","spec":"行业语料微调","unit":"项","qty":1,"price":550000,"remark":"含评测报告"},{"name":"知识库构建","spec":"10 万份文档","unit":"项","qty":1,"price":300000,"remark":"含切片与索引"}]',
  plans_json = '[{"period":"第一期（预付款）","planAmount":615000,"planDate":"2026-09-15","actualAmount":615000,"actualDate":"2026-09-12","status":"DONE","remark":"合同生效后 15 日内"},{"period":"第二期（里程碑）","planAmount":820000,"planDate":"2027-01-31","actualAmount":0,"actualDate":"","status":"PLANNED","remark":"平台上线后"},{"period":"第三期（尾款）","planAmount":615000,"planDate":"2027-08-31","actualAmount":0,"actualDate":"","status":"PLANNED","remark":"质保期满支付"}]'
WHERE contract_code = 'HT2026-R-003';
