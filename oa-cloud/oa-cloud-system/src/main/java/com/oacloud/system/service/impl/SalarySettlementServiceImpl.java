package com.oacloud.system.service.impl; // Service实现类所在包：system模块的service.impl子包

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper; // LambdaQueryWrapper<T>: MyBatis-Plus 条件构造器，用Lambda方法引用构建SQL查询条件，避免硬编码列名
import com.oacloud.common.exception.BusinessException;                   // BusinessException: 业务异常基类，继承RuntimeException，业务逻辑校验不通过时抛出
import com.oacloud.common.result.PageResult;                             // PageResult<T>: 自定义分页结果封装类（含records列表、total总数、current当前页、size每页条数）
import com.oacloud.system.dto.SalaryProfileDTO;                          // SalaryProfileDTO: 薪酬档案保存时的前端入参DTO
import com.oacloud.system.entity.Payslip;                                // Payslip: 工资条主表实体类（aoa_payslip）
import com.oacloud.system.entity.PayslipItem;                            // PayslipItem: 工资条明细项实体类（aoa_payslip_item）
import com.oacloud.system.entity.SalaryParam;                            // SalaryParam: 薪酬缴费参数实体类（aoa_salary_param，键值式配置）
import com.oacloud.system.entity.SalaryProfile;                          // SalaryProfile: 员工薪酬档案实体类（aoa_salary_profile，版本化调薪）
import com.oacloud.system.entity.SalaryTaxBracket;                       // SalaryTaxBracket: 个税税率档位实体类（aoa_salary_tax_bracket，超额累进）
import com.oacloud.system.entity.User;                                   // User: 系统用户实体类（aoa_user，员工信息来源于此）
import com.oacloud.system.mapper.PayslipItemMapper;                      // PayslipItemMapper: 工资条明细Mapper接口（继承BaseMapper，内置CRUD）
import com.oacloud.system.mapper.PayslipMapper;                          // PayslipMapper: 工资条主表Mapper接口
import com.oacloud.system.mapper.SalaryParamMapper;                      // SalaryParamMapper: 薪酬缴费参数Mapper接口
import com.oacloud.system.mapper.SalaryProfileMapper;                    // SalaryProfileMapper: 员工薪酬档案Mapper接口
import com.oacloud.system.mapper.SalaryTaxBracketMapper;                 // SalaryTaxBracketMapper: 个税税率表Mapper接口
import com.oacloud.system.mapper.UserMapper;                             // UserMapper: 系统用户Mapper接口
import com.oacloud.system.service.SalarySettlementService;               // SalarySettlementService: 工资条结算Service接口（本类implements它）
import lombok.RequiredArgsConstructor;                                   // @RequiredArgsConstructor: Lombok注解，为所有final字段生成构造器（构造器注入，比@Autowired推荐）
import org.springframework.jdbc.core.JdbcTemplate;                        // JdbcTemplate: Spring JDBC模板，用于执行原生SQL（考勤联动查询用了它而非MyBatis-Plus）
import org.springframework.stereotype.Service;                             // @Service: Spring注解，将该类注册为IoC容器可管理的Bean（业务层组件）
import org.springframework.transaction.annotation.Transactional;            // @Transactional: Spring声明式事务注解，标记方法在事务中执行
import org.springframework.util.StringUtils;                              // StringUtils: Spring的字符串工具类（hasText()判断字符串非空且非全空白）

import java.math.BigDecimal;                                              // BigDecimal: Java高精度十进制数，财务金额/税率计算必须用它避免浮点精度丢失
import java.math.RoundingMode;                                           // RoundingMode: BigDecimal舍入模式枚举（HALF_UP=四舍五入）
import java.time.LocalDate;                                               // LocalDate: Java 8时间API，仅含年月日不含时间
import java.time.LocalDateTime;                                          // LocalDateTime: Java 8时间API，含年月日时分秒
import java.time.YearMonth;                                              // YearMonth: Java 8时间API，表示年月（如2026-04），方便取月末日期
import java.time.format.DateTimeFormatter;                                // DateTimeFormatter: Java 8时间API，线程安全的日期格式化工具（替代旧SimpleDateFormat）
import java.util.*;                                                      // java.util.*: 通配符导入（ArrayList、LinkedHashMap、Map、List、Collections等都来自这里）
import java.util.stream.Collectors;                                      // Collectors: Java Stream API的收集器工具类，toMap()/toList()等都是它提供的静态方法

/**
 * 工资条自动结算服务实现
 *
 * <p>自动项与幂等键：基本工资 BASIC_SALARY / 岗位工资 POST_SALARY /
 * 社保个人 SOCIAL_PERSONAL / 公积金个人 FUND_PERSONAL / 个税 TAX /
 * 无薪假 UNPAID_LEAVE / 迟到 LATE_DEDUCT / 旷工 ABSENT_DEDUCT / 全勤 FULL_ATTENDANCE，
 * bizKey = SALARY:{yyyyMM}:{userId}:{itemCode}，唯一索引防重。
 * 项目提成（COMMISSION:*）与人工录入项不在本服务管理范围，结算时原样保留。</p>
 */
/* ====== 类注解：Spring Service + Lombok构造器注入 ====== */
@Service                                                                 // @Service: Spring注解，把该类注册为IoC容器的Bean，Controller层@Autowired就能注入它
@RequiredArgsConstructor                                                // @RequiredArgsConstructor: Lombok注解，为所有final字段生成构造器参数，Spring自动注入依赖（构造器注入比@Autowired字段注入更安全，避免循环依赖）
public class SalarySettlementServiceImpl implements SalarySettlementService { // implements SalarySettlementService: 实现薪资结算Service接口，对外暴露方法

    /* ====== 常量 ====== */
    private static final String SOURCE_TYPE = "SALARY_SETTLE";            // SOURCE_TYPE: 工资项来源类型常量"自动结算"，写入每条自动生成的PayslipItem.sourceType字段
    private static final DateTimeFormatter PERIOD_FMT = DateTimeFormatter.ofPattern("yyyyMM"); // PERIOD_FMT: 月份周期格式化器，将年月转为"yyyyMM"格式字符串（如2026年4月→"202604"），用于拼幂等键bizKey

    /* ====== 依赖注入（final字段 + @RequiredArgsConstructor = 构造器注入） ====== */
    private final SalaryProfileMapper salaryProfileMapper;                 // salaryProfileMapper: 薪酬档案Mapper，查询每个员工的生效版本薪酬数据
    private final SalaryParamMapper salaryParamMapper;                     // salaryParamMapper: 薪酬参数Mapper，加载所有缴费比例/扣款标准/全勤奖金额
    private final SalaryTaxBracketMapper salaryTaxBracketMapper;           // salaryTaxBracketMapper: 个税税率档Mapper，按应纳税所得额找适用税率和速算扣除数
    private final PayslipMapper payslipMapper;                             // payslipMapper: 工资条主表Mapper，插入/更新/查询工资条
    private final PayslipItemMapper payslipItemMapper;                     // payslipItemMapper: 工资条明细项Mapper，插入自动计算项、删除旧自动项
    private final UserMapper userMapper;                                   // userMapper: 用户Mapper，获取公司所有在职员工（user_isoffice=1表示在职）
    private final JdbcTemplate jdbcTemplate;                               // jdbcTemplate: Spring JDBC模板，用于直接写SQL查询考勤模块数据（请假天数、迟到次数、旷工天数等）

    /* ======================================================================== */
    /*  settle: 薪资结算核心入口 —— 遍历所有在职员工，按当月考勤/档案/参数自动生成工资条   */
    /* ======================================================================== */
    @Override                                                              // @Override: 显式标注这是重写接口方法，编译器校验签名一致
    @Transactional(rollbackFor = Exception.class)                          // @Transactional(rollbackFor=Exception.class): 声明式事务，方法内所有DB操作在同一事务中，任何Exception都触发回滚（默认只回滚RuntimeException）
    public Map<String, Object> settle(Integer year, Integer month, Long operatorId) { // settle: 薪资批量结算方法
                                                                              // year: 结算年份
                                                                              // month: 结算月份
                                                                              // operatorId: 操作人ID（写入每条工资条的createBy字段）
        if (year == null || month == null || month < 1 || month > 12) {    // 参数校验：年份月份不能为空且月份必须在1-12之间
            throw new BusinessException("请选择正确的结算年月");              // throw BusinessException: 抛出业务异常，Controller层统一捕获返回错误提示给前端
        }
        Map<String, BigDecimal> params = loadParams();                     // loadParams(): 私有方法，加载aoa_salary_param全表为 Map<paramCode, paramValue>（方便后续用key取比例/金额）
        List<SalaryTaxBracket> brackets = salaryTaxBracketMapper.selectList( // selectList(): BaseMapper内置方法，执行SELECT * 查询，这里构造条件"按档位序号升序"
                new LambdaQueryWrapper<SalaryTaxBracket>().orderByAsc(SalaryTaxBracket::getBracketOrder)); // new LambdaQueryWrapper<SalaryTaxBracket>(): 创建条件构造器
                                                                                                            // .orderByAsc(SalaryTaxBracket::getBracketOrder): :: 是Java方法引用语法，SalaryTaxBracket::getBracketOrder 表示"SalaryTaxBracket类的getBracketOrder方法"，orderByAsc据此生成SQL ORDER BY bracket_order ASC
        if (brackets.isEmpty()) {                                          // isEmpty(): List接口方法，判断集合是否为空；税率表为空无法计算个税
            throw new BusinessException("个税税率表未配置，请先初始化 aoa_salary_tax_bracket"); // 未配置税率表直接报错退出结算
        }

        LocalDate monthEnd = YearMonth.of(year, month).atEndOfMonth();     // YearMonth.of(year, month): 构造指定年月对象（如YearMonth.of(2026,4)=2026年4月）
                                                                             // .atEndOfMonth(): 取该月最后一天，用于findProfile中找"生效日期≤月末"的档案版本
        String period = YearMonth.of(year, month).format(PERIOD_FMT);       // .format(PERIOD_FMT): 用上面定义的PERIOD_FMT格式器转为"yyyyMM"字符串（如"202604"），用于拼幂等键bizKey
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>() // 查所有在职员工
                .eq(User::getUserIsoffice, 1));                            // .eq(User::getUserIsoffice, 1): 构造SQL等于条件 WHERE user_isoffice = 1（在职标记=1表示正式员工）

        /* ====== 统计容器 ====== */
        int success = 0;                                                   // success: 成功结算的员工数量
        int locked = 0;                                                    // locked: 已发布工资条数量（跳过，已发布的不允许再自动结算覆盖）
        List<Map<String, Object>> skipped = new ArrayList<>();             // skipped: 结算跳过的员工列表（如无薪酬档案的员工，收集后返回给前端展示原因）
        BigDecimal grossTotal = BigDecimal.ZERO;                           // grossTotal: 所有员工的应发合计累加（用于结算汇总报表）
        BigDecimal deductTotal = BigDecimal.ZERO;                          // deductTotal: 所有员工的应扣合计累加
        BigDecimal netTotal = BigDecimal.ZERO;                              // netTotal: 所有员工的实发合计累加

        /* ====== 逐个员工结算 ====== */
        for (User u : users) {                                             // for (User u : users): 增强for循环，遍历每个在职员工
            SalaryProfile profile = findProfile(u.getUserId(), monthEnd);  // findProfile(): 私有方法，查该员工在结算月末之前的最新薪酬档案版本
            if (profile == null) {                                         // 薪酬档案为空则跳过该员工
                skipped.add(skipRow(u, "无薪酬档案，请先在薪酬档案中登记"));   // skipRow(): 私有方法，构造跳过原因Map；skipped.add()把跳过记录加进列表
                continue;                                                  // continue: 跳过本次循环剩余代码，直接进入下一个员工
            }
            Payslip payslip = findPayslip(u.getUserId(), year, month);     // findPayslip(): 私有方法，查该员工该月是否已有工资条（可能是之前手动建的、或上一轮自动结算过的）
            if (payslip != null && payslip.getPublished() != null && payslip.getPublished() == 1) { // 已有工资条且已发布 → 跳过（已发布工资条不允许自动结算覆盖）
                locked++;                                                  // locked计数器+1
                continue;                                                  // 跳过本次循环
            }

            /* ====== 保留用户手工/外部录入的明细项（COMMISSION提成、人工录入项） ====== */
            List<PayslipItem> kept = payslip == null ? Collections.emptyList() // Collections.emptyList(): 返回不可变空列表（payslip为null即该员工当月第一次结算，没有任何明细项需要保留）
                    : payslipItemMapper.selectList(new LambdaQueryWrapper<PayslipItem>() // payslipItemMapper.selectList(): 查询现有工资条的明细项
                            .eq(PayslipItem::getPayslipId, payslip.getPayslipId())      // .eq(): WHERE payslip_id = ? 只查当前工资条的明细
                            .and(w -> w.isNull(PayslipItem::getBizKey).or().notLike(PayslipItem::getBizKey, "SALARY:%"))); // .and(w -> ...): 嵌套条件构造器，Lambda参数w代表子查询条件
                                                                                                                           // .isNull(PayslipItem::getBizKey): WHERE biz_key IS NULL（人工录入项没有bizKey）
                                                                                                                           // .or(): 或
                                                                                                                           // .notLike(PayslipItem::getBizKey, "SALARY:%"): WHERE biz_key NOT LIKE 'SALARY:%'（排除自动结算项，保留提成等外部推入项）

            /* ====== 社保个人 = 社保缴费基数 × (养老个人比例 + 医疗个人比例 + 失业个人比例) ====== */
            BigDecimal social = profile.getSocialBase() == null ? BigDecimal.ZERO : profile.getSocialBase() // 三目运算：socialBase为null则按0处理
                    .multiply(rateSum(params, "SOCIAL_PENSION_RATE", "SOCIAL_MEDICAL_RATE", "SOCIAL_UNEMPLOYMENT_RATE")) // .multiply(): BigDecimal乘法；rateSum(): 私有方法，取三个比例参数并求和
                    .setScale(2, RoundingMode.HALF_UP);                    // .setScale(2, RoundingMode.HALF_UP): 保留2位小数、四舍五入（HALF_UP表示正好0.5时向上舍入）

            /* ====== 公积金个人 = 公积金缴费基数 × 公积金个人比例 ====== */
            BigDecimal fund = profile.getFundBase() == null ? BigDecimal.ZERO : profile.getFundBase() // 三目运算：fundBase为null按0处理
                    .multiply(rate(params, "FUND_RATE")).setScale(2, RoundingMode.HALF_UP); // rate(): 私有方法，取单个参数值；.multiply(): 乘比例；.setScale(): 保留2位小数

            /* ====== 无薪假扣款 = 无薪假天数 × 日工资（月薪 / 21.75） ====== */
            // 无薪假扣款：天数取自请假审批联动写入的考勤明细，日工资按月薪/21.75 折算
            BigDecimal unpaidLeaveDays = unpaidLeaveDays(u.getUserId(), year, month); // unpaidLeaveDays(): 私有方法（已有/**/注释），原生SQL查aoa_attendance_leave表的无薪假天数
            BigDecimal dailyWage = val(profile.getBasicSalary()).add(val(profile.getPostSalary())) // val(): 私有方法，null→BigDecimal.ZERO；.add(): 基本工资+岗位工资=月薪
                    .divide(new BigDecimal("21.75"), 2, RoundingMode.HALF_UP); // .divide("21.75", 2, HALF_UP): 月薪÷21.75=日工资（制度工作日21.75是法定月计薪天数），保留2位小数
            BigDecimal unpaidLeaveDeduct = dailyWage.multiply(unpaidLeaveDays).setScale(2, RoundingMode.HALF_UP); // 日工资×无薪假天数=无薪假扣款金额

            /* ====== 迟到/旷工扣款 ====== */
            // 出勤扣款：迟到按次、旷工按天，次数/天数都取当月 aoa_attends 的实际记录
            Map<String, Long> attendance = attendanceStats(u.getUserId(), year, month); // attendanceStats(): 私有方法（已有/**/注释），查当月迟到次数/早退次数/旷工天数
            long lateCount = attendance.getOrDefault("late", 0L);           // .getOrDefault("late", 0L): Map接口方法，key不存在时返回默认值0L；late=迟到次数
            long absentDays = attendance.getOrDefault("absent", 0L);         // absent=旷工天数
            BigDecimal lateRate = rate(params, "LATE_DEDUCT_PER_TIME");     // 取"每次迟到扣款金额"参数
            BigDecimal absentRate = rate(params, "ABSENT_DEDUCT_PER_DAY");   // 取"每天旷工扣款金额"参数
            BigDecimal lateDeduct = lateRate.multiply(BigDecimal.valueOf(lateCount)).setScale(2, RoundingMode.HALF_UP); // 每次迟到扣款 × 迟到次数 = 迟到扣款总额
            BigDecimal absentDeduct = absentRate.multiply(BigDecimal.valueOf(absentDays)).setScale(2, RoundingMode.HALF_UP); // 每天旷工扣款 × 旷工天数 = 旷工扣款总额

            /* ====== 全勤奖判定 ====== */
            // 全勤奖：当月无迟到/早退、无无薪假、无旷工才发 200；带薪假不影响
            BigDecimal fullAttendanceBonus = rate(params, "FULL_ATTENDANCE_BONUS"); // 取全勤奖金额参数（如200元）
            List<String> attendanceIssues = fullAttendanceIssues(unpaidLeaveDays, attendance); // fullAttendanceIssues(): 私有方法（已有/**/注释），返回不满足全勤的原因列表（空列表=满足全勤）
            boolean fullAttendance = attendanceIssues.isEmpty() && fullAttendanceBonus.signum() > 0; // .isEmpty(): List接口方法，返回true表示无缺勤问题
                                                                                                     // .signum(): BigDecimal方法，值>0返回1、=0返回0、<0返回-1；signum()>0表示全勤奖金额>0才考虑发放

            /* ====== 应发项合计EARN = 基本工资+岗位工资+全勤奖+保留手工录入的应发项 ====== */
            BigDecimal earnSum = val(profile.getBasicSalary()).add(val(profile.getPostSalary())) // 基本工资+岗位工资
                    .add(fullAttendance ? fullAttendanceBonus : BigDecimal.ZERO); // 三目：满足全勤则加全勤奖，否则加0
            for (PayslipItem item : kept) {                                 // 遍历保留的明细项（提成、手工录入项）
                if ("EARN".equalsIgnoreCase(item.getItemType())) {          // .equalsIgnoreCase(): 忽略大小写比较字符串，itemType=EARN表示应发项
                    earnSum = earnSum.add(item.getAmount() == null ? BigDecimal.ZERO : item.getAmount()); // 手工应发项金额累加到earnSum
                }
            }

            /* ====== 个税计算 ====== */
            BigDecimal threshold = params.getOrDefault("TAX_THRESHOLD", new BigDecimal("5000")); // .getOrDefault(): Map接口方法，key不存在时返回默认值5000（起征点）
            BigDecimal special = val(profile.getSpecialDeduction());         // special=专项附加扣除（子女教育、房贷等，null→0）
            // 迟到/旷工是按次/按天的固定金额扣款，只减少实发，不改变个税税基
            BigDecimal taxable = earnSum.subtract(unpaidLeaveDeduct).subtract(threshold) // 应纳税所得额=应发合计-无薪假扣款-起征点
                    .subtract(social).subtract(fund).subtract(special);      // -社保个人-公积金个人-专项附加扣除
            BigDecimal tax = BigDecimal.ZERO;                                // tax=个税，默认0
            if (taxable.signum() > 0) {                                      // 应纳税所得额>0才需要交税
                SalaryTaxBracket bracket = findBracket(brackets, taxable);  // findBracket(): 私有方法，在税率档位列表中找到适用档
                if (bracket != null) {                                       // 找到了适用税率档
                    tax = taxable.multiply(bracket.getRate()).subtract(bracket.getQuickDeduction()) // 个税=应纳税所得额×税率-速算扣除数（超额累进简化公式）
                            .setScale(2, RoundingMode.HALF_UP).max(BigDecimal.ZERO); // .max(BigDecimal.ZERO): 用max保证个税最小为0（避免负数）；.setScale(2): 保留2位小数
                }
            }

            /* ====== 构造自动生成的工资明细项列表 ====== */
            List<PayslipItem> autoItems = new ArrayList<>();                 // autoItems: 存放本员工本次结算自动生成的所有明细项
            autoItems.add(autoItem(payslip, period, u, profile, "BASIC_SALARY", "基本工资", "EARN", // autoItem(): 私有方法，构造一条自动明细项（含bizKey幂等键、sourceType溯源字段）
                    val(profile.getBasicSalary()), "薪酬档案自动取数", 10));   // 参数依次：payslip对象、period周期串、用户、档案、编码、名称、类型、金额、备注、排序号
            autoItems.add(autoItem(payslip, period, u, profile, "POST_SALARY", "岗位工资", "EARN",
                    val(profile.getPostSalary()), "薪酬档案自动取数", 20));
            autoItems.add(autoItem(payslip, period, u, profile, "SOCIAL_PERSONAL", "社保个人", "DEDUCT",
                    social, "社保基数×个人比例合计", 80));                     // social是上面算好的社保个人金额
            autoItems.add(autoItem(payslip, period, u, profile, "FUND_PERSONAL", "公积金个人", "DEDUCT",
                    fund, "公积金基数×个人比例", 85));
            if (unpaidLeaveDeduct.signum() > 0) {                             // signum()>0 即扣款金额>0，有扣才加这条明细
                autoItems.add(autoItem(payslip, period, u, profile, "UNPAID_LEAVE", "无薪假扣款", "DEDUCT",
                        unpaidLeaveDeduct, "无薪假 " + unpaidLeaveDays.stripTrailingZeros().toPlainString() // .stripTrailingZeros(): 去掉BigDecimal末尾多余的0（如2.0→2）；.toPlainString(): 转无科学计数法的纯数字字符串
                                + " 天 × 日工资 " + dailyWage, 88));
            }
            if (lateDeduct.signum() > 0) {                                    // 迟到扣款>0才加这条明细
                autoItems.add(autoItem(payslip, period, u, profile, "LATE_DEDUCT", "迟到扣款", "DEDUCT",
                        lateDeduct, "迟到 " + lateCount + " 次 × "
                                + lateRate.stripTrailingZeros().toPlainString() + " 元/次", 86));
            }
            if (absentDeduct.signum() > 0) {                                  // 旷工扣款>0才加这条明细
                autoItems.add(autoItem(payslip, period, u, profile, "ABSENT_DEDUCT", "旷工扣款", "DEDUCT",
                        absentDeduct, "旷工 " + absentDays + " 天 × "
                                + absentRate.stripTrailingZeros().toPlainString() + " 元/天", 87));
            }
            if (fullAttendance) {                                            // 满足全勤条件 → 加全勤奖明细（EARN应发）
                autoItems.add(autoItem(payslip, period, u, profile, "FULL_ATTENDANCE", "全勤奖", "EARN",
                        fullAttendanceBonus, "当月无迟到/早退、无无薪假、无旷工，全勤奖发放", 30));
            } else {                                                         // 未满足全勤 → 加"未达标"说明（DEDUCT，金额0但备注里列原因）
                autoItems.add(autoItem(payslip, period, u, profile, "FULL_ATTENDANCE_LOST", "全勤奖未达标", "DEDUCT",
                        BigDecimal.ZERO, "未发放全勤奖 " + fullAttendanceBonus.stripTrailingZeros().toPlainString()
                                + " 元：原因：" + String.join("、", attendanceIssues), 31)); // String.join("、", list): 用顿号把列表元素拼成字符串，显示缺勤原因
            }
            autoItems.add(autoItem(payslip, period, u, profile, "TAX", "个税", "DEDUCT",
                    tax, "应纳税所得额" + taxable.setScale(2, RoundingMode.HALF_UP), 90)); // taxable.setScale(2): 显示时保留2位小数

            /* ====== 写入数据库：新建工资条 或 替换旧自动明细项 ====== */
            if (payslip == null) {                                           // payslip为null → 该员工当月第一次结算，需要新建工资条主表
                payslip = new Payslip();                                     // new Payslip(): 新建工资条主表实体对象
                payslip.setUserId(u.getUserId());                            // setUserId(): 设置员工用户ID
                payslip.setEmployeeNo(u.getEmployeeNo());                    // setEmployeeNo(): 冗余存储工号（方便按工号查询，不需要联表）
                payslip.setEmployeeName(u.getUserRealname());                // setEmployeeName(): 冗余存储姓名
                payslip.setYear(year);                                       // setYear(): 设置年份
                payslip.setMonth(month);                                     // setMonth(): 设置月份
                payslip.setTitle(year + "年" + String.format("%02d", month) + "月工资条"); // String.format("%02d", month): 月份补零成2位（4→"04"）；title示例="2026年04月工资条"
                payslip.setPublished(0);                                     // setPublished(0): 初始状态=未发布
                payslip.setReadFlag(0);                                      // setReadFlag(0): 初始状态=未读
                payslip.setCreateBy(operatorId);                             // setCreateBy(): 创建人=操作人ID
                payslip.setCreateTime(LocalDateTime.now());                  // LocalDateTime.now(): 取当前时间作为创建时间
                payslip.setUpdateTime(LocalDateTime.now());                 // 同上，更新时间初始=创建时间
                payslipMapper.insert(payslip);                               // payslipMapper.insert(payslip): BaseMapper内置方法，执行INSERT INTO aoa_payslip，主键由数据库AUTO_INCREMENT生成后回填到payslip.payslipId
            } else {                                                         // payslip已存在 → 之前手动建过或上次自动结算过，只需要把旧的自动项删掉重插
                payslipItemMapper.delete(new LambdaQueryWrapper<PayslipItem>() // payslipItemMapper.delete(): BaseMapper内置方法，执行DELETE FROM ... WHERE ...
                        .eq(PayslipItem::getPayslipId, payslip.getPayslipId()) // WHERE payslip_id = ? 限定当前工资条
                        .likeRight(PayslipItem::getBizKey, "SALARY:"));       // .likeRight(PayslipItem::getBizKey, "SALARY:"): LIKE 'SALARY:%' 以"SALARY:"开头（SQL的"右侧匹配"）
            }
            for (PayslipItem item : autoItems) {                             // 遍历所有自动生成的明细项
                item.setPayslipId(payslip.getPayslipId());                   // 设置关联的工资条ID（新建时insert后已回填；旧工资条直接拿）
                payslipItemMapper.insert(item);                              // 逐条插入明细项
            }

            /* ====== 重算合计金额：应发合计 = 基本工资+岗位工资+全勤奖(若发放)+保留手工应发项 ====== */
            BigDecimal gross = val(profile.getBasicSalary()).add(val(profile.getPostSalary())) // gross=应发合计，先算月薪固定部分
                    .add(fullAttendance ? fullAttendanceBonus : BigDecimal.ZERO); // 三目加全勤奖
            BigDecimal deduct = social.add(fund).add(unpaidLeaveDeduct)       // deduct=应扣合计=社保+公积金+无薪假+迟到+旷工+个税
                    .add(lateDeduct).add(absentDeduct).add(tax);
            for (PayslipItem item : kept) {                                  // 遍历保留的手工/外部明细项
                if ("EARN".equalsIgnoreCase(item.getItemType())) {           // .equalsIgnoreCase(): 忽略大小写比较
                    gross = gross.add(item.getAmount() == null ? BigDecimal.ZERO : item.getAmount()); // 手工应发项金额累加到gross
                } else {                                                     // itemType不是EARN即DEDUCT
                    deduct = deduct.add(item.getAmount() == null ? BigDecimal.ZERO : item.getAmount()); // 手工应扣项金额累加到deduct
                }
            }
            payslip.setGrossAmount(gross);                                   // 把重算好的应发合计写回主表
            payslip.setDeductionAmount(deduct);                              // 把重算好的应扣合计写回主表
            payslip.setNetAmount(gross.subtract(deduct));                    // .subtract(): BigDecimal减法；实发合计=应发-应扣
            payslip.setUpdateTime(LocalDateTime.now());                      // 更新时间置为当前
            payslipMapper.updateById(payslip);                                // updateById(): BaseMapper内置方法，执行UPDATE aoa_payslip SET ... WHERE payslip_id = ?

            /* ====== 累加到汇总统计 ====== */
            success++;                                                       // 成功结算计数+1
            grossTotal = grossTotal.add(gross);                              // 应发总额累加
            deductTotal = deductTotal.add(deduct);                           // 应扣总额累加
            netTotal = netTotal.add(gross.subtract(deduct));                 // 实发总额累加
        }

        /* ====== 构建汇总报表返回 ====== */
        Map<String, Object> report = new LinkedHashMap<>();                  // LinkedHashMap: 有序HashMap，按put顺序存储key，保证返回JSON字段顺序可控
        report.put("year", year);                                            // report.put(): Map接口方法，键值对存入Map
        report.put("month", month);
        report.put("totalUsers", users.size());                              // users.size(): List接口方法，在职员工总数
        report.put("successCount", success);                                 // 成功结算人数
        report.put("lockedCount", locked);                                   // 已发布跳过人数
        report.put("skippedCount", skipped.size());                          // 跳过人数（无档案的）
        report.put("skipped", skipped);                                      // 跳过详情列表（含每个员工的跳过原因）
        report.put("grossTotal", grossTotal.setScale(2, RoundingMode.HALF_UP)); // grossTotal.setScale(2): 保留2位小数
        report.put("deductTotal", deductTotal.setScale(2, RoundingMode.HALF_UP));
        report.put("netTotal", netTotal.setScale(2, RoundingMode.HALF_UP));
        return report;                                                       // 返回Map，Controller层包装R.ok()后返回前端
    }

    /* ======================================================================== */
    /*  listProfiles: 分页查询员工薪酬档案列表（每个员工只取最新版本）                   */
    /* ======================================================================== */
    @Override                                                              // @Override: 重写接口方法
    public PageResult<Map<String, Object>> listProfiles(String keyword, long current, long size) { // keyword: 搜索关键词（按姓名/工号模糊匹配）；current: 当前页号；size: 每页条数
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>() // 查所有在职员工
                .eq(User::getUserIsoffice, 1)                               // :: : Java方法引用语法，User::getUserIsoffice 表示User类的getUserIsoffice方法
                .and(StringUtils.hasText(keyword),                          // .and(boolean, Consumer): 带条件的嵌套构造器，第一个参数为true才执行第二个参数的子构造
                        w -> w.like(User::getUserRealname, keyword).or().like(User::getEmployeeNo, keyword)) // w -> ... : Lambda表达式，子条件构造器
                                                                                                                   // .like(): WHERE user_realname LIKE '%keyword%'（姓名模糊匹配）
                                                                                                                   // .or(): 或
                                                                                                                   // 再.like(): OR employee_no LIKE '%keyword%'（工号模糊匹配）
                .orderByAsc(User::getEmployeeNo));                         // .orderByAsc(): 构造SQL按指定字段升序排序 ORDER BY employee_no ASC
        List<SalaryProfile> profiles = salaryProfileMapper.selectList(      // 查所有薪酬档案（用于后面按员工取最新版本）
                new LambdaQueryWrapper<SalaryProfile>()
                        .orderByDesc(SalaryProfile::getEffectiveFrom)       // .orderByDesc(): 构造SQL按指定字段降序排序 ORDER BY effective_from DESC
                        .orderByDesc(SalaryProfile::getProfileId));         // 次排序按profile_id降序（effectiveFrom相同时取较大ID，更新的记录）
        Map<Long, SalaryProfile> latest = new LinkedHashMap<>();            // latest: Map<userId, 该userId的最新SalaryProfile>；LinkedHashMap保持插入顺序
        for (SalaryProfile p : profiles) {                                  // 遍历所有档案记录（已按effectiveFrom降序，最新版本在前面）
            latest.putIfAbsent(p.getUserId(), p);                           // .putIfAbsent(key, value): Map接口方法，key不存在时才存入（保证每个userId只保留第一条=最新版本）
        }

        /* ====== 组装行数据 ====== */
        List<Map<String, Object>> rows = new ArrayList<>();                  // rows: 页面上要展示的完整数据行列表
        for (User u : users) {                                              // 遍历每个在职员工
            SalaryProfile p = latest.get(u.getUserId());                     // .get(): Map接口方法，按userId取最新档案；没有则返回null
            Map<String, Object> row = new LinkedHashMap<>();                 // row: 单个员工的页面展示行
            row.put("userId", u.getUserId());
            row.put("employeeNo", u.getEmployeeNo());
            row.put("realName", u.getUserRealname());
            row.put("hasProfile", p != null);                               // hasProfile: 是否有薪酬档案（布尔值，前端用来显示"未登记"标识）
            if (p != null) {                                                // 有档案才把档案详情塞进row
                row.put("profileId", p.getProfileId());
                row.put("basicSalary", p.getBasicSalary());
                row.put("postSalary", p.getPostSalary());
                row.put("socialBase", p.getSocialBase());
                row.put("fundBase", p.getFundBase());
                row.put("specialDeduction", p.getSpecialDeduction());
                row.put("effectiveFrom", p.getEffectiveFrom());
                row.put("remark", p.getRemark());
            }
            rows.add(row);                                                  // rows.add(): List接口方法，把该行加进列表
        }

        /* ====== 手动分页（因为先全量查出来再做Map聚合，不走MyBatis-Plus原生分页） ====== */
        int total = rows.size();                                            // total: 总记录数
        long sizeVal = size <= 0 ? 10 : size;                                // 每页条数，≤0时默认10
        long currentVal = Math.max(current, 1);                              // Math.max(current, 1): Math类静态方法，取较大值；current≤0时默认为第1页
        int from = (int) Math.min((currentVal - 1) * sizeVal, total);        // Math.min(): 取较小值；from=起始下标（(当前页-1)×每页条数），但不能超过total
        int to = (int) Math.min(from + sizeVal, total);                      // to=结束下标（from+sizeVal），但不能超过total
        return PageResult.of(rows.subList(from, to), (long) total, currentVal, sizeVal); // rows.subList(from, to): List接口方法，返回[from, to)区间的子列表；.of(): PageResult静态工厂方法，组装分页结果
    }

    /* ======================================================================== */
    /*  saveProfile: 保存一条薪酬档案（版本化：每次保存都INSERT新记录，不UPDATE旧记录） */
    /* ======================================================================== */
    @Override                                                              // @Override: 重写接口方法
    @Transactional(rollbackFor = Exception.class)                          // @Transactional(rollbackFor=Exception.class): 声明式事务，任何Exception都回滚
    public Long saveProfile(SalaryProfileDTO dto, Long operatorId) {        // dto: 前端传入的薪酬档案入参DTO；operatorId: 操作人ID
        if (dto.getUserId() == null) throw new BusinessException("请选择员工");     // 校验：userId不能为空
        User user = userMapper.selectById(dto.getUserId());                 // selectById(): BaseMapper内置方法，按主键查用户（验证员工真实存在）
        if (user == null) throw new BusinessException("员工不存在");              // 查不到则报错
        if (dto.getEffectiveFrom() == null) throw new BusinessException("请选择生效日期"); // 校验：生效日期必填
        if (val(dto.getBasicSalary()).signum() < 0 || val(dto.getPostSalary()).signum() < 0 // signum() < 0 表示BigDecimal值为负数
                || val(dto.getSocialBase()).signum() < 0 || val(dto.getFundBase()).signum() < 0
                || val(dto.getSpecialDeduction()).signum() < 0) {
            throw new BusinessException("金额不能为负数");                    // 任何金额字段为负数都报错
        }

        SalaryProfile profile = new SalaryProfile();                        // new SalaryProfile(): 新建薪酬档案实体
        profile.setUserId(dto.getUserId());                                // 从DTO复制字段到实体（DTO→Entity转换）
        profile.setBasicSalary(val(dto.getBasicSalary()));                 // val()把null→0（数据库里不存null方便后续计算）
        profile.setPostSalary(val(dto.getPostSalary()));
        profile.setSocialBase(val(dto.getSocialBase()));
        profile.setFundBase(val(dto.getFundBase()));
        profile.setSpecialDeduction(val(dto.getSpecialDeduction()));
        profile.setEffectiveFrom(dto.getEffectiveFrom());
        profile.setRemark(dto.getRemark());
        profile.setCreateBy(operatorId);                                    // 创建人ID=操作人
        profile.setCreateTime(LocalDateTime.now());                         // 创建时间=当前
        salaryProfileMapper.insert(profile);                                // insert(): BaseMapper内置方法，INSERT INTO aoa_salary_profile，主键AUTO_INCREMENT生成后回填到profile.profileId
        return profile.getProfileId();                                      // 返回新插入记录的主键ID
    }

    /* ======================================================================== */
    /*  getConfig: 查询系统薪酬配置（参数表 + 个税税率表），供前端"参数设置"页面使用     */
    /* ======================================================================== */
    @Override                                                              // @Override: 重写接口方法
    public Map<String, Object> getConfig() {
        List<SalaryParam> params = salaryParamMapper.selectList(             // selectList(null): BaseMapper内置方法，查全表（null表示无条件）
                new LambdaQueryWrapper<SalaryParam>().orderByAsc(SalaryParam::getParamId)); // .orderByAsc(): ORDER BY param_id ASC 按ID升序
        List<SalaryTaxBracket> brackets = salaryTaxBracketMapper.selectList(
                new LambdaQueryWrapper<SalaryTaxBracket>().orderByAsc(SalaryTaxBracket::getBracketOrder)); // .orderByAsc(): ORDER BY bracket_order ASC 按档位序号升序
        Map<String, Object> result = new LinkedHashMap<>();                  // LinkedHashMap: 有序Map，保证params在前、brackets在后返回
        result.put("params", params);                                        // 返回参数列表（缴费比例、扣款标准、全勤奖金额等）
        result.put("brackets", brackets);                                    // 返回税率档位列表
        return result;                                                       // 返回给Controller包装
    }

    /* ======================================================================== */
    /*  私有方法区                                                              */
    /* ======================================================================== */

    /** 生效日期 ≤ 结算月月末的最新档案版本 */
    private SalaryProfile findProfile(Long userId, LocalDate monthEnd) {    // 私有方法：按userId+月末日期找最新生效的薪酬档案版本
        List<SalaryProfile> list = salaryProfileMapper.selectList(
                new LambdaQueryWrapper<SalaryProfile>()
                        .eq(SalaryProfile::getUserId, userId)               // :: : Java方法引用语法，SalaryProfile::getUserId 表示该类的getUserId方法
                                                                             // .eq(SalaryProfile::getUserId, userId): 构造SQL WHERE user_id = ?
                        .le(SalaryProfile::getEffectiveFrom, monthEnd)      // .le(SalaryProfile::getEffectiveFrom, monthEnd): 构造SQL WHERE effective_from <= ?（生效日期≤结算月末）
                        .orderByDesc(SalaryProfile::getEffectiveFrom)       // .orderByDesc(SalaryProfile::getEffectiveFrom): ORDER BY effective_from DESC（最新的生效日期排最前）
                        .orderByDesc(SalaryProfile::getProfileId)           // 次排序 profile_id DESC（effectiveFrom相同则取ID大的）
                        .last("LIMIT 1"));                                  // .last("LIMIT 1"): 在SQL末尾追加 LIMIT 1（只取第一条=最新版本）
        return list.isEmpty() ? null : list.get(0);                          // isEmpty(): List接口判空；list.get(0): 取第一条（最新版本），空则返回null
    }

    private Payslip findPayslip(Long userId, Integer year, Integer month) { // 私有方法：查某员工某月份是否已有工资条
        List<Payslip> list = payslipMapper.selectList(new LambdaQueryWrapper<Payslip>()
                .eq(Payslip::getUserId, userId)                             // :: : Java方法引用语法，Payslip::getUserId 表示该类的getUserId方法
                .eq(Payslip::getYear, year)                                 // 链式.eq() 等价于SQL的 AND
                .eq(Payslip::getMonth, month)
                .last("LIMIT 1"));                                          // .last("LIMIT 1"): 追加 LIMIT 1 防止同月多条
        return list.isEmpty() ? null : list.get(0);
    }

    /** 本月已生效的无薪假天数（事假/病假），取自请假审批联动写入的考勤明细。 */
    private BigDecimal unpaidLeaveDays(Long userId, Integer year, Integer month) { // 私有方法：原生SQL查aoa_attendance_leave表的无薪假天数
        YearMonth ym = YearMonth.of(year, month);                            // YearMonth.of(year, month): 构造指定年月对象
        BigDecimal days = jdbcTemplate.queryForObject(                       // jdbcTemplate.queryForObject(sql, Class, args): Spring JDBC模板执行单值查询
                "SELECT COALESCE(SUM(leave_days), 0) FROM aoa_attendance_leave " +
                        "WHERE user_id = ? AND paid_type = 'UNPAID' AND apply_status = 'APPLIED' " +
                        "AND leave_date >= ? AND leave_date <= ?",           // SQL: COALESCE = MySQL函数，值为null时返回0；paid_type='UNPAID' 表示无薪假；apply_status='APPLIED' 只统计已审批通过的请假
                BigDecimal.class, userId, java.sql.Date.valueOf(ym.atDay(1)), // 参数依次：查询结果类型=BigDecimal.class；参数值3个userId、月初Date、月末Date
                java.sql.Date.valueOf(ym.atEndOfMonth()));                   // java.sql.Date.valueOf(LocalDate): LocalDate→JDBC Date转换；ym.atDay(1)=该月第一天；ym.atEndOfMonth()=该月最后一天
        return days == null ? BigDecimal.ZERO : days.setScale(2, RoundingMode.HALF_UP); // 空值安全处理；.setScale(2): 保留2位小数
    }

    /**
     * 当月实际考勤统计：迟到(am_status_key=11)、早退(pm_status_key=12)、旷工(status_key=14)。
     * 只统计 aoa_attends 里真实存在的记录，不推算、不补数。
     */
    private Map<String, Long> attendanceStats(Long userId, Integer year, Integer month) { // 私有方法：原生SQL查考勤表统计迟到/早退/旷工
        Map<String, Long> stats = new LinkedHashMap<>();                    // 初始化stats Map，所有key默认0
        stats.put("late", 0L);                                               // late=迟到次数，默认0
        stats.put("early", 0L);                                              // early=早退次数，默认0
        stats.put("absent", 0L);                                             // absent=旷工天数，默认0
        try {                                                                // try: 考勤表缺列或缺表时不让结算整体失败，按0处理
            YearMonth ym = YearMonth.of(year, month);
            Map<String, Object> row = jdbcTemplate.queryForMap(              // jdbcTemplate.queryForMap(sql, args): Spring JDBC模板执行单行单列查询，结果为Map<列名, 值>
                    "SELECT COALESCE(SUM(CASE WHEN am_status_key='11' THEN 1 ELSE 0 END), 0) AS lateCount, " // CASE WHEN: MySQL条件分支，am_status_key='11'(上午迟到)则计数1否则0
                            + "COALESCE(SUM(CASE WHEN pm_status_key='12' THEN 1 ELSE 0 END), 0) AS earlyCount, " // pm_status_key='12'(下午早退)
                            + "COALESCE(SUM(CASE WHEN status_key='14' THEN 1 ELSE 0 END), 0) AS absentDays " // status_key='14'(旷工整天)
                            + "FROM aoa_attends WHERE user_id=? AND attend_date>=? AND attend_date<=?",
                    userId, java.sql.Date.valueOf(ym.atDay(1)), java.sql.Date.valueOf(ym.atEndOfMonth())); // SQL参数
            stats.put("late", longValue(row.get("lateCount")));              // longValue(): 私有方法，Object转long（兼容JDBC返回Integer/Long/BigDecimal）
            stats.put("early", longValue(row.get("earlyCount")));
            stats.put("absent", longValue(row.get("absentDays")));
        } catch (Exception e) {
            // 考勤表缺列或暂无数据时按 0 处理，不让结算失败
        }
        return stats;
    }

    private long longValue(Object v) {                                      // 私有工具方法：Object→long（处理JDBC查询结果返回类型不确定的情况）
        return v instanceof Number n ? n.longValue() : 0L;                  // instanceof Number n: Java 16+ 模式匹配语法，如果v是Number子类(Integer/Long/BigDecimal)直接取.longValue()；否则返回0
    }

    /**
     * 全勤判定：无薪假、迟到、早退、旷工任一存在即不发全勤奖。
     * 带薪假（年假/婚假/产假/陪产假/调休）不进入判定，不影响全勤。
     */
    private List<String> fullAttendanceIssues(BigDecimal unpaidLeaveDays, Map<String, Long> attendance) { // 私有方法：返回不满足全勤的原因列表（空列表=全勤）
        List<String> issues = new ArrayList<>();                             // issues: 收集缺勤原因字符串
        if (unpaidLeaveDays.signum() > 0) {                                  // signum() > 0: BigDecimal值>0，有无薪假
            issues.add("无薪假 " + unpaidLeaveDays.stripTrailingZeros().toPlainString() + " 天"); // .stripTrailingZeros(): 去掉BigDecimal末尾多余0；.toPlainString(): 无科学计数法的纯数字字符串
        }
        long late = attendance.getOrDefault("late", 0L);                     // .getOrDefault("late", 0L): Map接口方法，key不存在时返回默认值0L
        long early = attendance.getOrDefault("early", 0L);
        long absent = attendance.getOrDefault("absent", 0L);
        if (late > 0) issues.add("迟到 " + late + " 次");                    // 迟到次数>0则加入原因
        if (early > 0) issues.add("早退 " + early + " 次");
        if (absent > 0) issues.add("旷工 " + absent + " 天");
        return issues;                                                       // 返回原因列表（空列表=全勤）
    }

    private SalaryTaxBracket findBracket(List<SalaryTaxBracket> brackets, BigDecimal taxable) { // 私有方法：遍历税率档位列表，找到应纳税所得额适用的档
        for (SalaryTaxBracket b : brackets) {                                // 遍历每个税率档（调用方已按bracketOrder升序排好）
            boolean aboveMin = taxable.compareTo(b.getMinAmount()) > 0;      // taxable.compareTo(minAmount): BigDecimal比较；>0 表示 taxable > minAmount（超过下限）
            boolean belowMax = b.getMaxAmount() == null || taxable.compareTo(b.getMaxAmount()) <= 0; // maxAmount==null 表示"不封顶档"（最后一档）直接适用；<=0 表示 taxable ≤ maxAmount
            if (aboveMin && belowMax) return b;                              // 同时满足>下限 且 ≤上限 → 该档适用，立即返回
        }
        return null;                                                         // 全部档位都不适用（理论上不会发生）
    }

    private PayslipItem autoItem(Payslip payslip, String period, User u, SalaryProfile profile, // 私有方法：构造一条自动生成的工资明细项（含幂等键、溯源字段）
                                 String code, String name, String type, BigDecimal amount, String remark, int sortOrder) { // 参数：payslip主表、period周期串、用户、档案、编码、名称、类型、金额、备注、排序号
        PayslipItem item = new PayslipItem();                                // new PayslipItem(): 新建明细项实体
        if (payslip != null) item.setPayslipId(payslip.getPayslipId());       // payslip非空则设置关联ID（新建payslip时payslipId可能还没回填，等外层insert后再补）
        item.setItemName(name);
        item.setItemCode(code);
        item.setItemType(type);
        item.setAmount(amount);
        item.setRemark(remark);
        item.setSortOrder(sortOrder);
        item.setBizKey("SALARY:" + period + ":" + u.getUserId() + ":" + code); // bizKey: 幂等键拼接规则="SALARY:"+周期+":"+userId+":"+编码，唯一索引防重复结算
        item.setSourceType(SOURCE_TYPE);                                     // sourceType="SALARY_SETTLE"（类顶部定义的常量）
        item.setSourceId(profile.getProfileId());                             // sourceId: 来源薪酬档案ID，实现跨表溯源
        return item;                                                         // 返回构造好的明细项
    }

    private Map<String, Object> skipRow(User u, String reason) {             // 私有工具方法：构造"被跳过员工"的原因Map
        Map<String, Object> row = new LinkedHashMap<>();                    // LinkedHashMap: 保证字段顺序
        row.put("userId", u.getUserId());
        row.put("employeeName", u.getUserRealname());
        row.put("employeeNo", u.getEmployeeNo());
        row.put("reason", reason);                                           // reason: 跳过原因描述（如"无薪酬档案"）
        return row;
    }

    private Map<String, BigDecimal> loadParams() {                           // 私有工具方法：加载aoa_salary_param全表为 Map<paramCode, paramValue>
        return salaryParamMapper.selectList(null).stream()                   // selectList(null): 查全表；.stream(): List转Java Stream流
                .collect(Collectors.toMap(SalaryParam::getParamCode, SalaryParam::getParamValue)); // .collect(Collectors.toMap(...)): Stream收集为Map
                                                                                                     // SalaryParam::getParamCode: :: 方法引用，作为Map的key提取器
                                                                                                     // SalaryParam::getParamValue: 作为Map的value提取器
    }

    private BigDecimal rateSum(Map<String, BigDecimal> params, String... codes) { // 私有工具方法：取多个参数值并求和（如社保养老+医疗+失业三个比例相加）
        BigDecimal sum = BigDecimal.ZERO;                                    // sum: 累加器初始为0
        for (String code : codes) sum = sum.add(rate(params, code));         // 逐个取参数值并累加
        return sum;
    }

    private BigDecimal rate(Map<String, BigDecimal> params, String code) {  // 私有工具方法：从params Map按code取参数值，null安全（不存在返回0）
        BigDecimal v = params.get(code);                                     // params.get(code): Map接口方法，按key取值
        return v == null ? BigDecimal.ZERO : v;                              // 三目运算：null→0，避免后续计算NPE
    }

    private BigDecimal val(BigDecimal v) {                                   // 私有工具方法：BigDecimal null安全转换（null→BigDecimal.ZERO）
        return v == null ? BigDecimal.ZERO : v;                               // 三目运算：null→0；所有金额字段计算前统一调用val()避免NPE
    }
}