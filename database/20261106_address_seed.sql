-- ============================================================
-- 2026-11-06 通讯录客户数据补充
-- 新增 12 家客户公司 + 8 个用户各 5 位联系人（共 40 位）
-- 幂等：公司按 company_name 去重，联系人按 (user_id, name) 去重，可重复执行
-- ============================================================

-- ---------- 1. 新增客户公司 ----------
INSERT INTO aoa_company (company_name, industry, address, remark, user_id, create_time)
SELECT t.company_name, t.industry, t.address, t.remark, 1, NOW()
FROM (
  SELECT '华辰精密仪器股份有限公司' AS company_name, '制造企业' AS industry, '北京经济技术开发区宏达北路12号' AS address, '三坐标测量机等精密仪器厂商，现有客户' AS remark
  UNION ALL SELECT '绿洲新能源科技有限公司', '能源环保公司', '西安市高新区锦业路1号', '分布式光伏电站建设与运维'
  UNION ALL SELECT '启航供应链管理有限公司', '物流运输公司', '郑州市郑东新区商务内环路29号', '中原地区仓储物流一体化服务商'
  UNION ALL SELECT '恒信达律师事务所', '法律服务公司', '北京市东城区建国门内大街18号', '常年法律顾问单位'
  UNION ALL SELECT '康桥医疗集团', '医疗健康公司', '北京市朝阳区望京SOHO T3', '民营连锁医院集团，校企合作意向'
  UNION ALL SELECT '蓝海生物制药有限公司', '医药企业', '上海市浦东新区张江高科技园区', '创新药研发，实验室信息化在招标'
  UNION ALL SELECT '中原建工集团北京分公司', '建筑工程公司', '北京市丰台区西四环南路88号', '办公楼改造工程甲方'
  UNION ALL SELECT '银河证券北京营业部', '金融服务公司', '北京市西城区金融大街35号', '对公业务合作银行券商'
  UNION ALL SELECT '天润农业发展有限公司', '农业科技公司', '山东省寿光市文圣街1199号', '农产品溯源项目客户'
  UNION ALL SELECT '极光智能驾驶科技公司', '人工智能公司', '北京市亦庄经开区科创十街18号', '高校联合实验室合作方'
  UNION ALL SELECT '环宇国际货运代理有限公司', '物流运输公司', '天津港保税区海滨五路130号', '出口物流舱位服务商'
  UNION ALL SELECT '悦榕酒店管理集团', '酒店服务公司', '三亚市吉阳区悦榕庄路1号', '差旅协议酒店集团'
) t
WHERE NOT EXISTS (SELECT 1 FROM aoa_company c WHERE c.company_name = t.company_name);

-- ---------- 2. 新增联系人（关联公司自动取 company_id + 冗余名称） ----------
INSERT INTO aoa_contact (user_id, name, company, company_id, position, mobile, telephone, email, address, qq, pinyin, remark, create_time)
SELECT t.user_id, t.name, t.company_name, c.company_id, t.position, t.mobile, t.telephone, t.email, t.address, t.qq, t.pinyin, t.remark, NOW()
FROM (
  -- ===== 用户1 =====
  SELECT 1 AS user_id, '陈志远' AS name, '华辰精密仪器股份有限公司' AS company_name, '采购总监' AS position, '13801020304' AS mobile, '010-58021001' AS telephone, 'chenzhiyuan@huachen-precise.com' AS email, '北京经济技术开发区宏达北路12号' AS address, '51234001' AS qq, 'chenzhiyuan' AS pinyin, '三坐标测量机采购项目对接人' AS remark
  UNION ALL SELECT 1, '刘思琪', '绿洲新能源科技有限公司', '市场经理', '13903040506', '029-88661201', 'liusiqi@lvzhou-newenergy.com', '西安市高新区锦业路1号', '51234002', 'liusiqi', '分布式光伏合作洽谈'
  UNION ALL SELECT 1, '王建国', '中原建工集团北京分公司', '项目经理', '13705060708', '010-63551102', 'wangjianguo@zyjg-bj.com', '北京市丰台区西四环南路88号', '51234003', 'wangjianguo', '办公楼改造工程甲方代表'
  UNION ALL SELECT 1, '赵雅婷', '银河证券北京营业部', '客户经理', '13607080910', '010-66081103', 'zhaoyating@chinastock-bj.com', '北京市西城区金融大街35号', '51234004', 'zhaoyating', '对公账户与理财业务对接'
  UNION ALL SELECT 1, '孙浩然', '极光智能驾驶科技公司', '算法工程师', '13508091011', NULL, 'sunhaoran@aurora-pilot.com', '北京市亦庄经开区科创十街18号', '51234005', 'sunhaoran', '高校联合实验室技术对接'
  -- ===== 用户2 =====
  UNION ALL SELECT 2, '周敏', '康桥医疗集团', '人力资源部长', '13811121314', '010-84701204', 'zhoumin@kangqiao-med.com', '北京市朝阳区望京SOHO T3', '51234006', 'zhoumin', '校招与实习基地合作'
  UNION ALL SELECT 2, '吴俊杰', '恒信达律师事务所', '合伙人律师', '13912131415', '010-65281205', 'wujunjie@hxd-law.com', '北京市东城区建国门内大街18号', '51234007', 'wujunjie', '劳动法与合同常年顾问'
  UNION ALL SELECT 2, '郑晓芸', '天润农业发展有限公司', '电商运营主管', '13713141516', '0536-5221206', 'zhengxiaoyun@tianrun-agri.com', '山东省寿光市文圣街1199号', '51234008', 'zhengxiaoyun', '农产品供应链溯源项目'
  UNION ALL SELECT 2, '冯立群', '环宇国际货运代理有限公司', '华北区域经理', '13614151617', '022-59801207', 'fengliqun@uni-freight.cn', '天津港保税区海滨五路130号', '51234009', 'fengliqun', '出口物流舱位报价'
  UNION ALL SELECT 2, '蒋一鸣', '阿里云北京分公司', '解决方案架构师', '13515161718', NULL, 'jiangyiming@alibaba-inc.com', '北京市朝阳区崔各庄乡阿里中心', '51234010', 'jiangyiming', '云资源续费与降本方案'
  -- ===== 用户3 =====
  UNION ALL SELECT 3, '韩雪', '蓝海生物制药有限公司', '研发总监', '13816171819', '021-50801208', 'hanxue@lanhai-pharma.com', '上海市浦东新区张江高科技园区', '51234011', 'hanxue', '实验室信息化系统招标'
  UNION ALL SELECT 3, '曹文博', '启航供应链管理有限公司', '运营副总经理', '13917181920', '0371-69091209', 'caowenbo@qihang-scm.com', '郑州市郑东新区商务内环路29号', '51234012', 'caowenbo', 'WMS系统二期实施'
  UNION ALL SELECT 3, '谢婷婷', '悦榕酒店管理集团', '采购经理', '13718192021', '0898-88301210', 'xietingting@banyan-tree.cn', '三亚市吉阳区悦榕庄路1号', '51234013', 'xietingting', '差旅协议酒店年度续签'
  UNION ALL SELECT 3, '罗志强', '华为云生态合作部', '生态合作经理', '13619202122', NULL, 'luozhiqiang@huawei-cloud.com', '北京市海淀区中关村软件园', '51234014', 'luozhiqiang', '鲲鹏生态适配认证'
  UNION ALL SELECT 3, '黄丽娜', '北京税桥税务师事务所', '高级税务顾问', '13520212223', '010-62531211', 'huanglina@shuiqiao-tax.com', '北京市海淀区知春路甲48号', '51234015', 'huanglina', '高新技术企业税收优惠申报'
  -- ===== 用户4 =====
  UNION ALL SELECT 4, '许志伟', '航天信息股份有限公司', '事业部总经理', '13821222324', '010-88891212', 'xuzhiwei@aerospace-info.com', '北京市海淀区杏石口路甲18号', '51234016', 'xuzhiwei', '电子发票接口合作'
  UNION ALL SELECT 4, '沈梦琪', 'ABC国际贸易有限公司', '外贸单证主管', '13922232425', '021-58851213', 'shenmenqi@abc-trade.com', '上海市浦东新区世纪大道100号', '51234017', 'shenmenqi', '信用证交单与外汇结算'
  UNION ALL SELECT 4, '卢俊义', '广州XX客户现场', '现场项目经理', '13723242526', '020-38021214', 'lujunyi@gz-client.com', '广州市天河区珠江新城华夏路26号', '51234018', 'lujunyi', 'MES系统驻场实施'
  UNION ALL SELECT 4, '邓紫涵', '招商银行北京分行', '对公产品经理', '13624252627', '010-59651215', 'dengzihan@cmb-bj.com', '北京市朝阳区建国路118号', '51234019', 'dengzihan', '代发工资与银企直联'
  UNION ALL SELECT 4, '高翔', '中旅旅行总社', '商务旅行顾问', '13525262728', '010-85181216', 'gaoxiang@cts-group.cn', '北京市东城区东长安街1号东方广场W1座', '51234020', 'gaoxiang', '年度商务出行框架协议'
  -- ===== 用户5 =====
  UNION ALL SELECT 5, '何静怡', 'XX教育科技有限公司', '教研主管', '13826272829', '010-62351217', 'hejingyi@xx-edu.com', '北京市海淀区学院路30号', '51234021', 'hejingyi', '企业内训课程定制'
  UNION ALL SELECT 5, '潘浩宇', '某某食品连锁集团', '信息化部长', '13927282930', '010-67811218', 'panhaoyu@foodchain-cn.com', '北京市大兴区亦庄经济开发区', '51234022', 'panhaoyu', '门店POS系统升级'
  UNION ALL SELECT 5, '姜雨桐', '慈铭体检奥亚分院', '客户服务主管', '13728293031', '010-59271219', 'jiangyutong@ciming.com', '北京市朝阳区北辰东路8号', '51234023', 'jiangyutong', '员工年度体检套餐'
  UNION ALL SELECT 5, '林建宏', '深圳云启信息科技有限公司', '技术总监', '13629303132', '0755-86671220', 'linjianhong@yunqi-tech.com', '深圳市南山区科技园南区', '51234024', 'linjianhong', '边缘计算网关联合方案'
  UNION ALL SELECT 5, '白雪', '智联招聘北京分公司', '大客户顾问', '13530313233', '010-58681221', 'baixue@zhaopin-bj.com', '北京市朝阳区朝外大街20号', '51234025', 'baixue', '招聘账号续费与简历包'
  -- ===== 用户6 =====
  UNION ALL SELECT 6, '任泽楷', '北京国际软件博览会组委会', '展会招商经理', '13831323334', '010-68721222', 'renzhekai@softexpo.cn', '北京市西城区北三环中路甲18号', '51234026', 'renzhekai', '软博会参展展位报名'
  UNION ALL SELECT 6, '温晓峰', '某地产集团北京分公司', '招商总监', '13932333435', '010-89521223', 'wenxiaofeng@realestate-bj.com', '北京市通州区新华西街58号', '51234027', 'wenxiaofeng', '产业园区智能楼宇合作'
  UNION ALL SELECT 6, '于梦洁', '前程无忧', '客户成功经理', '13733343536', NULL, 'yumengjie@51job.com', '北京市朝阳区光华路8号', '51234028', 'yumengjie', '后台账号与职位刷新'
  UNION ALL SELECT 6, '石文杰', '星巴克中国企业礼品', '企业客户经理', '13634353637', NULL, 'shiwenjie@starbucks-gift.cn', '上海市静安区南京西路1601号', '51234029', 'shiwenjie', '节日礼品卡团购报价'
  UNION ALL SELECT 6, '马慧敏', '北京社保中心朝阳分中心', '政策咨询窗口', '13535363738', '010-64371224', 'mahuimin@sbj-cy.gov.cn', '北京市朝阳区十里堡北里1号', '51234030', 'mahuimin', '社保增减员政策咨询'
  -- ===== 用户7 =====
  UNION ALL SELECT 7, '钟浩楠', '阿里云北京分公司', '客户经理', '13836373839', NULL, 'zhonghaonan@alibaba-inc.com', '北京市朝阳区崔各庄乡阿里中心', '51234031', 'zhonghaonan', '资源包到期提醒与续费'
  UNION ALL SELECT 7, '龚子涵', '极客时间', '企业版销售', '13937383940', NULL, 'gongzihan@geektime.com', '北京市海淀区中关村大街1号', '51234032', 'gongzihan', '团队学习账号团购'
  UNION ALL SELECT 7, '童嘉怡', '华辰精密仪器股份有限公司', '售后服务经理', '13738394041', '010-58021225', 'tongjiayi@huachen-precise.com', '北京经济技术开发区宏达北路12号', '51234033', 'tongjiayi', '设备年度保养合同'
  UNION ALL SELECT 7, '邱俊杰', '绿洲新能源科技有限公司', '电站运维主管', '13639404142', '029-88661226', 'qiujunjie@lvzhou-newenergy.com', '西安市高新区锦业路1号', '51234034', 'qiujunjie', '电站监控数据接入'
  UNION ALL SELECT 7, '江雨薇', '悦榕酒店管理集团', '销售总监', '13540414243', '0898-88301227', 'jiangyuwei@banyan-tree.cn', '三亚市吉阳区悦榕庄路1号', '51234035', 'jiangyuwei', '年会场地与住宿谈判'
  -- ===== 用户8 =====
  UNION ALL SELECT 8, '韦承志', '恒信达律师事务所', '律师助理', '13841424344', '010-65281228', 'weichengzhi@hxd-law.com', '北京市东城区建国门内大街18号', '51234036', 'weichengzhi', '案件资料扫描归档'
  UNION ALL SELECT 8, '蒲晓燕', '康桥医疗集团', '招聘主管', '13942434445', '010-84701229', 'puxiaoyan@kangqiao-med.com', '北京市朝阳区望京SOHO T3', '51234037', 'puxiaoyan', '医生岗位猎头合作'
  UNION ALL SELECT 8, '庞伟东', '启航供应链管理有限公司', '仓储经理', '13743444546', '0371-69091230', 'pangweidong@qihang-scm.com', '郑州市郑东新区商务内环路29号', '51234038', 'pangweidong', '仓库盘点对接'
  UNION ALL SELECT 8, '郝俊杰', '深圳某客户', '技术负责人', '13644546547', '0755-88291231', 'haojunjie@sz-client.com', '深圳市福田区深南大道6011号', '51234039', 'haojunjie', '现场接口联调与验收'
  UNION ALL SELECT 8, '袁梦', '中旅旅行总社', '团队旅游计调', '13545464848', '010-85181232', 'yuanmeng@cts-group.cn', '北京市东城区东长安街1号东方广场W1座', '51234040', 'yuanmeng', '部门团建路线报价'
) t
JOIN aoa_company c ON c.company_name = t.company_name
WHERE NOT EXISTS (
  SELECT 1 FROM aoa_contact x WHERE x.name = t.name AND x.user_id = t.user_id
);
