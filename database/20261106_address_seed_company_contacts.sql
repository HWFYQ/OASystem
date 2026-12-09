-- ============================================================
-- 2026-11-06 通讯录联系人批量补充
-- 给用户 1~8 每人在全部 aoa_company 公司下各补 2 位联系人
-- 8 用户 × 59 公司 × 2 = 944 位（按当前公司数动态计算）
-- 不新增公司；幂等：按 (user_id, company_id, name) 去重，可重复执行
-- ============================================================

INSERT INTO aoa_contact (user_id, name, company, company_id, position, mobile, telephone, email, address, qq, pinyin, remark, create_time)
SELECT t.uid,
       p.name,
       t.company_name,
       t.company_id,
       ELT(MOD(t.rnk * 2 + kk.k, 10) + 1, '总经理','副总经理','部门经理','项目经理','采购专员','市场经理','技术工程师','财务主管','客户经理','行政专员') AS position,
       CONCAT('137', LPAD(t.uid * 1000000 + t.company_id * 100 + kk.k, 8, '0')) AS mobile,
       NULL AS telephone,
       CONCAT('lx', LPAD(t.uid * 100000 + t.company_id * 2 + kk.k, 6, '0'), '@qq.com') AS email,
       t.address,
       LPAD(800000000 + t.uid * 100000 + t.company_id * 100 + kk.k, 10, '0') AS qq,
       CASE LEFT(p.name, 1)
         WHEN '张' THEN 'Z' WHEN '王' THEN 'W' WHEN '李' THEN 'L' WHEN '赵' THEN 'Z'
         WHEN '陈' THEN 'C' WHEN '杨' THEN 'Y' WHEN '黄' THEN 'H' WHEN '周' THEN 'Z'
         WHEN '吴' THEN 'W' WHEN '徐' THEN 'X' WHEN '孙' THEN 'S' WHEN '马' THEN 'M'
       END AS pinyin,
       CONCAT(t.company_name, ' - 业务往来联系人') AS remark,
       NOW()
FROM (
  SELECT u.uid, c.company_id, c.company_name, c.address,
         ROW_NUMBER() OVER (PARTITION BY u.uid ORDER BY c.company_id) AS rnk
  FROM (
    SELECT 1 AS uid UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
    UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8
  ) u
  CROSS JOIN aoa_company c
) t
CROSS JOIN (SELECT 1 AS k UNION ALL SELECT 2) kk
JOIN (
  SELECT ROW_NUMBER() OVER (ORDER BY s.sidx, g.gidx) AS idx,
         CONCAT(s.sname, g.gname) AS name
  FROM (
    SELECT 1 AS sidx, '张' AS sname UNION ALL SELECT 2, '王' UNION ALL SELECT 3, '李' UNION ALL SELECT 4, '赵'
    UNION ALL SELECT 5, '陈' UNION ALL SELECT 6, '杨' UNION ALL SELECT 7, '黄' UNION ALL SELECT 8, '周'
    UNION ALL SELECT 9, '吴' UNION ALL SELECT 10, '徐' UNION ALL SELECT 11, '孙' UNION ALL SELECT 12, '马'
  ) s
  CROSS JOIN (
    SELECT 1 AS gidx, '伟' AS gname UNION ALL SELECT 2, '芳' UNION ALL SELECT 3, '娜' UNION ALL SELECT 4, '磊'
    UNION ALL SELECT 5, '静' UNION ALL SELECT 6, '鹏' UNION ALL SELECT 7, '军' UNION ALL SELECT 8, '敏'
    UNION ALL SELECT 9, '涛' UNION ALL SELECT 10, '丽'
  ) g
) p ON p.idx = (t.rnk - 1) * 2 + kk.k
WHERE NOT EXISTS (
  SELECT 1 FROM aoa_contact x
  WHERE x.user_id = t.uid AND x.company_id = t.company_id AND x.name = p.name
);
