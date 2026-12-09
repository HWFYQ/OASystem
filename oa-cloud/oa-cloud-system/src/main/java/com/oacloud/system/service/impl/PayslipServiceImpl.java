package com.oacloud.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.system.entity.User;
import com.oacloud.system.mapper.UserMapper;
import com.oacloud.system.dto.PayslipDTO;
import com.oacloud.system.entity.Payslip;
import com.oacloud.system.entity.PayslipItem;
import com.oacloud.api.mail.MailClient;
import com.oacloud.system.mapper.PayslipItemMapper;
import com.oacloud.system.mapper.PayslipMapper;
import com.oacloud.system.service.PayslipService;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 工资条服务实现类：提供工资条CRUD、发布发送邮件、Excel批量导入、提成追加工资项等业务逻辑
 */
/* ====== 类注解与依赖注入 ====== */
@Service                                                                      // @Service: Spring注解，将该类注册为IoC容器可管理的Bean
@RequiredArgsConstructor                                                      // @RequiredArgsConstructor: Lombok注解，为所有final字段自动生成构造器（实现构造器注入）
public class PayslipServiceImpl implements PayslipService {                    // implements: 实现PayslipService接口，提供工资条业务逻辑

    private final PayslipMapper payslipMapper;                                // PayslipMapper: 工资条主表Mapper接口，操作aoa_payslip表
    private final PayslipItemMapper payslipItemMapper;                        // PayslipItemMapper: 工资条明细表Mapper接口，操作aoa_payslip_item表
    private final UserMapper userMapper;                                      // UserMapper: 用户表Mapper接口，操作aoa_user表
    private final MailClient mailClient;                                      // MailClient: 邮件服务Feign客户端（@FeignClient），跨微服务调用发送邮件/站内信
    private final PlatformTransactionManager transactionManager;               // PlatformTransactionManager: Spring事务管理器，用于编程式事务（TransactionTemplate）

    /* ====== 分页查询工资条列表：支持按员工姓名、年份、月份筛选 ====== */
    @Override                                                                   // @Override: 标记该方法是接口方法的实现
    public PageResult<Map<String, Object>> page(Page<Map<String, Object>> page, String employeeName, Integer year, Integer month) {
        LambdaQueryWrapper<Payslip> qw = new LambdaQueryWrapper<>();           // LambdaQueryWrapper: MyBatis-Plus的Lambda条件构造器，使用::方法引用避免硬写字段名，类型安全
        if (year != null) qw.eq(Payslip::getYear, year);                       // .eq(): 构造SQL等于条件 WHERE 字段 = 值；:: : Java方法引用语法，Payslip::getYear 表示Payslip类的getYear方法（MyBatis-Plus据此解析出表字段year）
        if (month != null) qw.eq(Payslip::getMonth, month);                    // 同上，构造月份等于条件
        if (StringUtils.hasText(employeeName)) {                               // StringUtils.hasText(): Spring工具方法，判断字符串非null且非空白字符
            List<Long> userIds = findUserIdsByRealName(employeeName);           // 私有方法：按姓名/用户名模糊匹配，返回符合条件的用户ID列表
            if (userIds.isEmpty()) {                                            // isEmpty(): 判断集合是否为空
                return PageResult.of(Collections.emptyList(), 0L, page.getCurrent(), page.getSize()); // Collections.emptyList(): 返回一个不可变的空List（防止null）；PageResult.of(): 静态工厂方法，封装分页返回结果（数据列表、总数、当前页、每页条数）
            }
            qw.in(Payslip::getUserId, userIds);                                // .in(): 构造SQL的IN条件 WHERE user_id IN (id1, id2, ...)
        }
        qw.orderByDesc(Payslip::getCreateTime);                                // .orderByDesc(): 构造SQL按指定字段降序排序 ORDER BY create_time DESC
        Page<Payslip> result = payslipMapper.selectPage(new Page<>(page.getCurrent(), page.getSize()), qw); // selectPage(): MyBatis-Plus分页查询方法；new Page<>(当前页码, 每页条数): MyBatis-Plus的分页参数对象
        if (result.getRecords().isEmpty()) {                                    // getRecords(): 获取当前页的数据记录列表
            return PageResult.of(Collections.emptyList(), result.getTotal(), result.getCurrent(), result.getSize()); // getTotal(): 获取总记录数（MyBatis-Plus自动执行COUNT(*)）
        }
        /* ====== 批量查询关联用户信息，避免N+1查询问题 ====== */
        Set<Long> userIds = result.getRecords().stream().map(Payslip::getUserId).filter(Objects::nonNull).collect(Collectors.toSet()); // .stream(): Java Stream API，将集合转为流以便链式处理；.map(): Stream中间操作，将每个Payslip映射为其userId；.filter(): Stream中间操作，过滤掉null值；Objects::nonNull: 方法引用，表示Objects类的nonNull静态方法，判断对象非空；Collectors.toSet(): Stream终端操作，将流收集为Set集合（自动去重）
        Map<Long, User> userMap = userMapper.selectBatchIds(userIds).stream().collect(Collectors.toMap(User::getUserId, u -> u)); // selectBatchIds(Set): MyBatis-Plus批量查询，根据主键集合一次性查出多条记录；Collectors.toMap(keyMapper, valueMapper): Stream终端操作，将流收集为Map（这里key=userId, value=User对象）；u -> u: Lambda表达式，箭头右边直接返回参数本身

        /* ====== 遍历工资条记录，组装返回行（工资条信息 + 用户附加信息） ====== */
        List<Map<String, Object>> rows = new ArrayList<>();                    // ArrayList: 可扩容的有序集合，用来存最终结果行
        for (Payslip p : result.getRecords()) {                                // 增强for循环，遍历当前页每条工资条记录
            Map<String, Object> row = new LinkedHashMap<>();                    // LinkedHashMap: 有序Map，保持put顺序，前端接收时字段顺序固定
            row.put("payslipId", p.getPayslipId());                             // 工资条主键ID
            row.put("userId", p.getUserId());                                   // 所属员工ID
            row.put("employeeNo", p.getEmployeeNo());                           // 工号
            row.put("employeeName", p.getEmployeeName());                       // 员工姓名
            row.put("year", p.getYear());                                       // 工资所属年份
            row.put("month", p.getMonth());                                     // 工资所属月份
            row.put("title", p.getTitle());                                     // 工资条标题（如"2026年09月工资条"）
            row.put("grossAmount", p.getGrossAmount());                         // 应发合计金额
            row.put("deductionAmount", p.getDeductionAmount());                 // 应扣合计金额
            row.put("netAmount", p.getNetAmount());                             // 实发合计金额 = 应发 - 应扣
            row.put("published", p.getPublished());                             // 发布状态码：0未发布，1已发布
            row.put("publishedText", p.getPublished() != null && p.getPublished() == 1 ? "是" : "否"); // 三元表达式：条件 ? 真值 : 假值，将状态码转为可读文本
            row.put("readFlag", p.getReadFlag());                               // 已读状态码：0未读，1已读
            row.put("readText", p.getReadFlag() != null && p.getReadFlag() == 1 ? "是" : "否");       // 已读状态文本
            row.put("readTime", p.getReadTime());                               // 员工查看（已读）时间
            row.put("createTime", p.getCreateTime());                           // 工资条创建时间
            User u = userMap.get(p.getUserId());                                // 从之前批量查出的Map中取对应用户对象，避免循环内重复查库
            row.put("deptName", u != null && u.getDeptId() != null ? "" : "-");   // 部门名称（暂未实现部门关联，先占位）
            rows.add(row);                                                      // 组装好的行加入结果列表
        }
        return PageResult.of(rows, result.getTotal(), result.getCurrent(), result.getSize()); // 返回封装好的分页结果
    }

    /* ====== 员工自助查询：查询当前登录用户已发布的工资条列表（含明细项） ====== */
    @Override                                                                   // @Override: 标记接口方法实现
    public List<Map<String, Object>> my(Long userId) {                          // Long userId: 当前登录用户ID
        LambdaQueryWrapper<Payslip> qw = new LambdaQueryWrapper<>();           // 构造Lambda条件构造器
        qw.eq(Payslip::getUserId, userId);                                       // .eq(): WHERE user_id = 当前用户ID
        qw.eq(Payslip::getPublished, 1);                                         // 只查已发布的（published=1），未发布的员工看不到
        qw.orderByDesc(Payslip::getYear).orderByDesc(Payslip::getMonth);         // .orderByDesc(): 先按年份降序，再按月份降序，最新的排前面
        List<Payslip> records = payslipMapper.selectList(qw);                    // selectList(): MyBatis-Plus查询列表方法，返回符合条件的所有记录
        if (records.isEmpty()) return Collections.emptyList();                   // 无记录直接返回空列表，避免后续空指针

        /* ====== 遍历工资条，逐条查询明细项并组装 ====== */
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Payslip p : records) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("payslipId", p.getPayslipId());                             // 工资条ID
            row.put("employeeName", p.getEmployeeName());                       // 员工姓名
            row.put("year", p.getYear());                                       // 所属年份
            row.put("month", p.getMonth());                                     // 所属月份
            row.put("title", p.getTitle());                                     // 标题
            row.put("grossAmount", p.getGrossAmount());                         // 应发合计
            row.put("deductionAmount", p.getDeductionAmount());                 // 应扣合计
            row.put("netAmount", p.getNetAmount());                             // 实发合计
            /* 查询该工资条的所有明细项，按sort_order升序排列 */
            List<PayslipItem> items = payslipItemMapper.selectList(              // PayslipItem: 工资条明细实体类
                    new LambdaQueryWrapper<PayslipItem>().eq(PayslipItem::getPayslipId, p.getPayslipId())
                            .orderByAsc(PayslipItem::getSortOrder));             // .orderByAsc(): 按指定字段升序排序 ORDER BY sort_order ASC
            row.put("items", items);                                             // 明细项列表塞入返回Map
            rows.add(row);
        }
        return rows;                                                            // 返回工资条列表（每条含明细）
    }

    /* ====== 私有方法：按姓名或用户名模糊匹配，返回符合条件的用户ID列表 ====== */
    private List<Long> findUserIdsByRealName(String name) {                     // private: 私有方法，仅本类内可见
        return userMapper.selectList(                                            // 使用全限定类名com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper避免import冲突
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<User>()
                        .like(User::getUserRealname, name)                       // .like(): 构造SQL模糊匹配 WHERE realname LIKE '%name%'
                        .or()                                                   // .or(): 条件或关系 OR
                        .like(User::getUserName, name)                          // 同时匹配用户名
        ).stream().map(User::getUserId).collect(Collectors.toList());           // Stream: 先查出用户列表→映射为userId流→收集为List
    }

    /* ====== 查询可选员工列表：所有在职员工，按工号升序 ====== */
    @Override
    public List<Map<String, Object>> listEmployees() {
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .eq(User::getUserIsoffice, 1)                                    // eq(user_isoffice, 1): 在职员工标记（离职为0）
                .orderByAsc(User::getEmployeeNo));                              // orderByAsc(employee_no): 按工号升序排列
        List<Map<String, Object>> rows = new ArrayList<>();
        for (User u : users) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", u.getUserId());                                   // 用户主键ID
            row.put("employeeNo", u.getEmployeeNo());                           // 工号
            row.put("realName", u.getUserRealname());                            // 真实姓名
            row.put("userName", u.getUserName());                                // 登录用户名
            rows.add(row);
        }
        return rows;
    }

    /* ====== 按年月汇总统计：条数、已发布数、应发/应扣/实发合计 ====== */
    @Override
    public Map<String, Object> summary(Integer year, Integer month) {
        LambdaQueryWrapper<Payslip> qw = new LambdaQueryWrapper<>();
        if (year != null) qw.eq(Payslip::getYear, year);                        // 年份筛选（null则不限）
        if (month != null) qw.eq(Payslip::getMonth, month);                     // 月份筛选（null则不限）
        List<Payslip> records = payslipMapper.selectList(qw);

        /* 遍历累加各项金额 */
        BigDecimal gross = BigDecimal.ZERO;                                      // BigDecimal: Java高精度十进制数，用于财务计算避免浮点误差；ZERO: 常量0
        BigDecimal deduct = BigDecimal.ZERO;
        BigDecimal net = BigDecimal.ZERO;
        int published = 0;
        for (Payslip p : records) {
            if (p.getGrossAmount() != null) gross = gross.add(p.getGrossAmount());           // .add(): BigDecimal加法（不可变，返回新对象）
            if (p.getDeductionAmount() != null) deduct = deduct.add(p.getDeductionAmount()); // 应扣累加
            if (p.getNetAmount() != null) net = net.add(p.getNetAmount());                   // 实发累加
            if (p.getPublished() != null && p.getPublished() == 1) published++;              // 已发布数自增
        }

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("totalCount", records.size());                                   // 总条数
        row.put("publishedCount", published);                                    // 已发布条数
        row.put("grossAmount", gross.setScale(2, java.math.RoundingMode.HALF_UP));   // setScale(2, HALF_UP): 保留2位小数，四舍五入
        row.put("deductionAmount", deduct.setScale(2, java.math.RoundingMode.HALF_UP));
        row.put("netAmount", net.setScale(2, java.math.RoundingMode.HALF_UP));
        return row;
    }

    /* ====== 查询工资条详情：主表信息 + 明细项列表 + 员工邮箱 ====== */
    @Override
    public Map<String, Object> getById(Long id) {
        Payslip p = payslipMapper.selectById(id);                                // selectById(): MyBatis-Plus按主键查询单条
        if (p == null) throw new BusinessException("工资条不存在");               // BusinessException: 自定义业务异常，Spring全局异常处理器捕获返回400
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("payslip", p);                                                // 主表对象放入结果
        List<PayslipItem> items = payslipItemMapper.selectList(
                new LambdaQueryWrapper<PayslipItem>().eq(PayslipItem::getPayslipId, id).orderByAsc(PayslipItem::getSortOrder)
        );                                                                       // 查询所有明细项并按sort_order排序
        result.put("items", items);
        User u = userMapper.selectById(p.getUserId());                            // 查出该工资条所属的员工
        if (u != null) {
            result.put("userName", u.getUserName());                              // 登录用户名
            result.put("userEmail", u.getCompanyEmail());                        // 公司邮箱（用于发送邮件的收件地址）
        }
        return result;
    }

    /* ====== 新增或更新工资条（自动重算合计金额） ====== */
    @Override                                                                   // 接口方法实现
    @Transactional(rollbackFor = Exception.class)                              // @Transactional: Spring声明式事务注解；rollbackFor=Exception.class: 指定所有Exception都回滚（默认只回滚RuntimeException）
    public Long saveOrUpdate(PayslipDTO dto, Long operatorId) {                 // PayslipDTO: 工资条数据传输对象（DTO），operatorId: 操作人ID
        /* 参数校验：员工ID、年月必填 */
        if (dto.getUserId() == null) throw new BusinessException("请选择员工");
        if (dto.getYear() == null || dto.getMonth() == null) throw new BusinessException("请选择工资所属年月");
        User user = userMapper.selectById(dto.getUserId());                    // 校验员工是否存在
        if (user == null) throw new BusinessException("员工不存在");

        /* ====== 唯一性校验：同一员工同一年月只能有一条工资条 ====== */
        LambdaQueryWrapper<Payslip> dupQw = new LambdaQueryWrapper<Payslip>()  // dupQw: 重复检测查询条件
                .eq(Payslip::getUserId, dto.getUserId())                         // 同一员工
                .eq(Payslip::getYear, dto.getYear())                            // 同一年份
                .eq(Payslip::getMonth, dto.getMonth());                         // 同一月份
        if (dto.getPayslipId() != null) dupQw.ne(Payslip::getPayslipId, dto.getPayslipId()); // .ne(): 不等于条件，更新时排除自身（否则会"查出自己"）
        if (payslipMapper.selectCount(dupQw) > 0) {                             // selectCount(): MyBatis-Plus查询符合条件的记录数
            throw new BusinessException("该员工当月工资条已存在");
        }

        /* ====== 构建工资条主表对象 ====== */
        Payslip payslip = new Payslip();                                        // new Payslip(): 工资条实体对象，用于存库
        payslip.setUserId(user.getUserId());                                    // 所属员工ID
        payslip.setEmployeeNo(user.getEmployeeNo());                            // 工号（冗余存储，方便查询）
        payslip.setEmployeeName(user.getUserRealname());                         // 姓名（冗余存储，方便查询）
        payslip.setYear(dto.getYear());                                          // 工资所属年份
        payslip.setMonth(dto.getMonth());                                        // 工资所属月份
        payslip.setTitle(dto.getYear() + "年" + String.format("%02d", dto.getMonth()) + "月工资条"); // String.format("%02d", m): 将月份格式化为2位，如9→"09"

        /* ====== 遍历明细项，累加计算应发合计和应扣合计 ====== */
        BigDecimal gross = BigDecimal.ZERO, deduct = BigDecimal.ZERO;          // gross: 应发合计；deduct: 应扣合计
        List<PayslipDTO.Item> inputItems = dto.getItems() == null ? Collections.emptyList() : dto.getItems(); // 空安全：null转为空List
        for (PayslipDTO.Item item : inputItems) {                                // 遍历前端传来的每个工资明细项
            if (item.getAmount() == null) item.setAmount(BigDecimal.ZERO);        // 金额null安全处理
            if ("DEDUCT".equalsIgnoreCase(item.getItemType())) {                  // "DEDUCT".equalsIgnoreCase(): 忽略大小写比较是否为应扣项
                deduct = deduct.add(item.getAmount());                           // 应扣累加
            } else {
                gross = gross.add(item.getAmount());                             // 应发累加（除了DEDUCT都算应发）
            }
        }
        payslip.setGrossAmount(gross);                                           // 应发合计
        payslip.setDeductionAmount(deduct);                                      // 应扣合计
        payslip.setNetAmount(gross.subtract(deduct));                            // .subtract(): BigDecimal减法；实发 = 应发 - 应扣

        /* ====== 更新或插入主表 ====== */
        if (dto.getPayslipId() != null) {                                        // PayslipId不为null → 是更新操作
            payslip.setPayslipId(dto.getPayslipId());                            // 带上主键ID
            payslip.setUpdateTime(LocalDateTime.now());                          // LocalDateTime.now(): Java 8时间API，获取当前系统时间
            payslipMapper.updateById(payslip);                                   // updateById(): MyBatis-Plus按主键更新（UPDATE ... WHERE id = ?）
            payslipItemMapper.delete(new LambdaQueryWrapper<PayslipItem>().eq(PayslipItem::getPayslipId, dto.getPayslipId())); // 删除旧明细项，后面重新插入（简化做法）
        } else {                                                                 // PayslipId为null → 是新增操作
            payslip.setPublished(0);                                              // 初始状态：未发布
            payslip.setReadFlag(0);                                               // 初始状态：未读
            payslip.setCreateBy(operatorId);                                     // 创建人
            payslip.setCreateTime(LocalDateTime.now());                           // 创建时间
            payslip.setUpdateTime(LocalDateTime.now());                           // 更新时间（首次=创建时间）
            payslipMapper.insert(payslip);                                        // insert(): MyBatis-Plus插入（INSERT INTO ...），插入后payslipId自动回填
        }

        /* ====== 插入明细项（更新时先删了旧的，这里重新插入） ====== */
        Long payslipId = payslip.getPayslipId();                                  // 获取主表ID（insert后自动生成）
        if (!inputItems.isEmpty()) {                                              // 有明细项才插入
            List<PayslipItem> saveItems = new ArrayList<>();
            int order = 1;                                                        // order: 默认排序号，从1开始自增
            for (PayslipDTO.Item item : inputItems) {
                PayslipItem pi = new PayslipItem();
                pi.setPayslipId(payslipId);                                       // 关联主表
                pi.setItemName(item.getItemName());                               // 项目名称（如"基本工资""社保个人"）
                pi.setItemCode(StringUtils.hasText(item.getItemCode()) ? item.getItemCode() : ""); // 项目编码（可选，无则空串）
                pi.setItemType(item.getItemType());                               // 类型：EARN应发 / DEDUCT应扣
                pi.setAmount(item.getAmount() == null ? BigDecimal.ZERO : item.getAmount()); // 金额null安全
                pi.setRemark(item.getRemark());                                   // 备注
                pi.setSortOrder(item.getSortOrder() != null ? item.getSortOrder() : order++); // 排序号：有传入用传入的，没有则自增
                saveItems.add(pi);
            }
            for (PayslipItem pi : saveItems) payslipItemMapper.insert(pi);        // 逐条插入明细项
        }
        return payslipId;                                                         // 返回主表ID
    }

    /* ====== 删除工资条（同时删除关联的明细项） ====== */
    @Override
    @Transactional(rollbackFor = Exception.class)                              // 事务注解：删主表和删明细必须同事务
    public boolean delete(Long id) {
        payslipItemMapper.delete(new LambdaQueryWrapper<PayslipItem>().eq(PayslipItem::getPayslipId, id)); // 先删明细（子表），外键约束要求先删子
        return payslipMapper.deleteById(id) > 0;                                   // 再删主表（父表）；deleteById()返回受影响行数，>0表示删除成功
    }

    /* ====== 发布单条工资条 + 发送邮件通知员工 ====== */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> publish(Long id, Long senderId) {
        Payslip p = payslipMapper.selectById(id);                                  // 查出工资条
        if (p == null) throw new BusinessException("工资条不存在");
        if (p.getPublished() == null || p.getPublished() != 1) {                  // 未发布时才更新状态
            p.setPublished(1);                                                     // 标记为已发布
            p.setUpdateTime(LocalDateTime.now());
            payslipMapper.updateById(p);                                           // 更新发布状态
        }
        User sender = senderId != null ? userMapper.selectById(senderId) : null;   // 查出发送人（用于邮件发件人显示）
        String error = sendOneMail(p, sender);                                     // 调用私有方法发送邮件，返回null表示成功
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mailSent", error == null);                                      // mailSent: 是否发送成功
        result.put("mailError", error);                                             // mailError: 失败原因（成功则为null）
        return result;
    }

    /* ====== 批量发布工资条 + 批量发送邮件 ====== */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public R<Map<String, Object>> batchSend(List<Long> ids, Long senderId) {        // List<Long> ids: 前端传过来的工资条ID列表
        if (CollectionUtils.isEmpty(ids)) return R.fail("请选择要发送的工资条");     // CollectionUtils.isEmpty(): Spring工具方法，判集合是否为null或空
        User sender = userMapper.selectById(senderId);                              // 查出发送人信息
        String senderName = sender != null ? sender.getUserRealname() : "财务";      // 发送人姓名（null则默认"财务"）

        /* 遍历每条工资条，逐条发布+发送邮件，记录成功/失败 */
        int success = 0;                                                            // success: 成功发送数
        int skip = 0;                                                               // skip: 跳过数（预留）
        List<String> errors = new ArrayList<>();                                    // errors: 失败原因列表
        for (Long id : ids) {
            Payslip p = payslipMapper.selectById(id);
            if (p == null) {
                errors.add("ID " + id + "：工资条不存在");
                continue;                                                           // continue: 跳过当前循环，进入下一条
            }
            if (p.getPublished() == null || p.getPublished() != 1) {                // 未发布则更新状态
                p.setPublished(1);
                p.setUpdateTime(LocalDateTime.now());
                payslipMapper.updateById(p);
            }
            User u = userMapper.selectById(p.getUserId());                          // 查出收件人（员工）
            String error = sendOneMail(p, sender);                                  // 发送邮件
            if (error == null) {
                success++;
            } else {                                                                // 发送失败
                String name = u != null ? u.getUserRealname() : p.getEmployeeName(); // 取员工姓名（冗余字段兜底）
                String no = u != null && StringUtils.hasText(u.getEmployeeNo()) ? u.getEmployeeNo() : p.getEmployeeNo();
                errors.add(name + "（" + no + "）：" + error);                       // 记录失败详情：姓名（工号）：原因
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", success);
        result.put("fail", errors.size());
        result.put("errors", errors);
        return R.ok(result);                                                        // R.ok(): 通用响应包装，code=200表示成功
    }

    /* ====== 私有方法：给单个员工发送工资条邮件（站内信，走邮件服务双轨分流），返回null表示成功，否则为错误原因 ====== */
    private String sendOneMail(Payslip p, User sender) {
        User u = userMapper.selectById(p.getUserId());                              // 收件人（员工）
        if (u == null) return "员工不存在，无法发送";
        if (!StringUtils.hasText(u.getCompanyEmail())) return "员工邮箱为空，无法发送"; // 没有邮箱就发不了
        /* 构造邮件参数 */
        List<PayslipItem> items = payslipItemMapper.selectList(                    // 查出该工资条的所有明细项
                new LambdaQueryWrapper<PayslipItem>().eq(PayslipItem::getPayslipId, p.getPayslipId()).orderByAsc(PayslipItem::getSortOrder)
        );
        Map<String, Object> params = new LinkedHashMap<>();                        // params: 邮件服务接收的参数Map
        params.put("inMailTitle", p.getTitle() + " - " + p.getEmployeeName());      // inMailTitle: 邮件标题
        params.put("inMailContent", buildMailContent(p, items));                    // inMailContent: 邮件HTML正文（私有方法构建）
        params.put("inMailPushUserId", sender != null ? sender.getUserId() : null); // inMailPushUserId: 发送人用户ID（站内信推送用）
        params.put("fromEmail", sender != null ? sender.getCompanyEmail() : "finance@company.com"); // fromEmail: 发件人邮箱
        params.put("reciverIds", Collections.singletonList(u.getUserId()));         // Collections.singletonList(): 创建一个只含一个元素的不可变List（收件人只有一人）
        try {                                                                       // try-catch: Feign调用可能抛异常
            mailClient.sendMail(params);                                            // mailClient: 邮件服务Feign客户端，sendMail(params): 远程调用发送邮件+站内信
            return null;                                                            // 返回null表示成功
        } catch (Exception e) {
            String reason = e.getMessage();                                         // e.getMessage(): 获取异常信息
            if (reason == null || reason.isEmpty()) reason = e.getClass().getSimpleName(); // 空则用异常类名兜底
            return "发送失败，" + reason;
        }
    }

    /* ====== 私有方法：构建工资条邮件的HTML正文（带样式的表格） ====== */
    private String buildMailContent(Payslip p, List<PayslipItem> items) {          // StringBuilder: 可变字符串拼接器，比直接String+高效
        StringBuilder sb = new StringBuilder();
        sb.append("<div style='font-family:Arial,Microsoft YaHei,sans-serif;font-size:14px;color:#333;'>"); // 外层div：统一字体字号颜色
        sb.append("<p>您好，").append(p.getEmployeeName()).append("，您的工资条已发布，详情如下：</p>");   // 问候语
        sb.append("<table style='border-collapse:collapse;width:100%;max-width:600px;margin-top:10px;'>"); // 表格外框样式
        sb.append("<tr style='background:#f2f6fc;'><th style='border:1px solid #dcdfe6;padding:8px;text-align:left;'>项目</th>"); // 表头行：浅灰背景
        sb.append("<th style='border:1px solid #dcdfe6;padding:8px;text-align:left;'>类型</th>");
        sb.append("<th style='border:1px solid #dcdfe6;padding:8px;text-align:right;'>金额</th></tr>");
        for (PayslipItem item : items) {                                            // 遍历每个明细项，拼一行HTML表格行
            String type = "DEDUCT".equalsIgnoreCase(item.getItemType()) ? "应扣" : "应发"; // "DEDUCT".equalsIgnoreCase(): 忽略大小写判断类型
            sb.append("<tr><td style='border:1px solid #dcdfe6;padding:8px;'>").append(item.getItemName()).append("</td>");
            sb.append("<td style='border:1px solid #dcdfe6;padding:8px;'>").append(type).append("</td>");
            sb.append("<td style='border:1px solid #dcdfe6;padding:8px;text-align:right;'>").append(item.getAmount()).append("</td></tr>");
        }
        sb.append("</table>");
        sb.append("<p>应发合计：<strong>").append(p.getGrossAmount()).append("</strong> &nbsp;|&nbsp; ");  // <strong>: HTML加粗标签
        sb.append("应扣合计：<strong>").append(p.getDeductionAmount()).append("</strong> &nbsp;|&nbsp; ");
        sb.append("实发工资：<strong style='color:#f56c6c;'>").append(p.getNetAmount()).append("</strong></p>"); // 实发金额用红色突出
        sb.append("<p style='color:#909399;font-size:12px;'>如有疑问，请联系财务部。</p>");
        sb.append("</div>");
        return sb.toString();                                                       // toString(): StringBuilder转为最终的HTML字符串
    }

    /* ==================== Excel 批量导入与模板 ==================== */

    /* ====== 生成工资条导入Excel模板（带表头+示例数据），返回byte数组供前端下载 ====== */
    @Override
    public byte[] generateTemplate() throws IOException {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) { // try-with-resources: 自动关闭资源；XSSFWorkbook: POI创建xlsx格式（Excel 2007+）；ByteArrayOutputStream: 内存输出流（不落盘）
            Sheet sheet = wb.createSheet("工资条导入模板");                      // Sheet: POI工作表对象；createSheet("名"): 创建名为"工资条导入模板"的工作表
            Row header = sheet.createRow(0);                                     // Row: POI行对象；createRow(0): 创建第0行（表头行，Excel行号从1开始但POI从0开始）
            String[] titles = {"工号", "姓名", "年份", "月份", "项目名称", "项目编码", "类型（应发/应扣）", "金额", "备注"}; // 表头列名数组
            for (int i = 0; i < titles.length; i++) {                           // 遍历表头列
                Cell cell = header.createCell(i);                                // Cell: POI单元格对象；createCell(i): 在该行创建第i列的单元格
                cell.setCellValue(titles[i]);                                    // setCellValue(): 设置单元格文本值
                Font font = wb.createFont();                                     // Font: POI字体对象（Workbook级，可复用）
                font.setBold(true);                                               // setBold(true): 设置字体加粗
                CellStyle style = wb.createCellStyle();                          // CellStyle: POI单元格样式对象（Workbook级，可复用）
                style.setFont(font);                                              // style.setFont(): 将加粗字体应用到样式
                cell.setCellStyle(style);                                         // cell.setCellStyle(): 将样式应用到当前单元格
            }
            /* ====== 示例数据：5行，展示不同员工+不同明细项类型 ====== */
            String[][] samples = {
                    {"ADM001", "周敏", "2026", "9", "基本工资", "BASIC_SALARY", "应发", "5000", "示例"},
                    {"ADM001", "周敏", "2026", "9", "岗位工资", "POST_SALARY", "应发", "1200", "示例"},
                    {"ADM001", "周敏", "2026", "9", "社保个人", "SOCIAL_PERSONAL", "应扣", "550", "示例"},
                    {"ADM002", "王五", "2026", "9", "基本工资", "BASIC_SALARY", "应发", "5500", "示例"},
                    {"ADM002", "王五", "2026", "9", "公积金个人", "FUND_PERSONAL", "应扣", "600", "示例"}
            };
            for (int r = 0; r < samples.length; r++) {                           // 遍历示例数据行
                Row row = sheet.createRow(r + 1);                                 // r+1: 跳过表头第0行，示例数据从第1行开始
                for (int c = 0; c < samples[r].length; c++) {                    // 遍历每行的每个单元格
                    row.createCell(c).setCellValue(samples[r][c]);                // 链式调用：创建单元格→设值
                }
            }
            /* ====== 自动调整列宽 ====== */
            for (int i = 0; i < titles.length; i++) {
                sheet.autoSizeColumn(i);                                          // autoSizeColumn(): POI根据单元格内容自动计算最佳列宽
                sheet.setColumnWidth(i, Math.max(sheet.getColumnWidth(i) + 1024, 3840)); // setColumnWidth(): 设置列宽（单位是1/256字符宽）；Math.max(): 取自适应宽+1024 和 最小宽度3840 的较大值（保证中文不被截断）
            }
            wb.write(out);                                                        // Workbook.write(OutputStream): 将整个Excel内容序列化写入输出流
            return out.toByteArray();                                             // ByteArrayOutputStream.toByteArray(): 将内存缓冲区转为byte数组返回给前端下载
        }
    }

    /* ====== Excel批量导入工资条：解析Excel→按员工+年月分组→逐组保存，返回成功/失败统计 ====== */
    @Override
    public R<Map<String, Object>> importFromExcel(MultipartFile file, Long operatorId) { // MultipartFile: Spring框架封装的HTTP上传文件对象；operatorId: 操作人ID，存库时记录创建人
        if (file == null || file.isEmpty()) return R.fail("请上传文件");            // isEmpty(): 判断上传文件大小是否为0
        String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT); // getOriginalFilename(): 浏览器上传的原始文件名；toLowerCase(Locale.ROOT): 全小写（Locale.ROOT不依赖系统区域设置，更安全）
        if (!filename.endsWith(".xlsx") && !filename.endsWith(".xls")) {          // endsWith(String): 判断字符串是否以指定后缀结尾
            return R.fail("请上传 .xls 或 .xlsx 格式的 Excel 文件");
        }

        List<String> errors = new ArrayList<>();                                  // errors: 收集每行的错误信息，最终返回给前端
        int success = 0;                                                          // success: 成功保存的工资条组数（一组=同一员工同一年月的所有明细项）
        try (Workbook wb = WorkbookFactory.create(file.getInputStream())) {      // WorkbookFactory.create(InputStream): POI工厂方法，自动根据文件头判断格式（.xls/.xlsx）创建对应Workbook；try-with-resources: 自动关闭IO流资源
            Sheet sheet = wb.getSheetAt(0);                                       // getSheetAt(int): 获取Excel文件中的第N个工作表（索引从0开始）
            Row headerRow = sheet.getRow(0);                                      // getRow(0): 取表头行（Excel第1行=POI第0行）
            if (headerRow == null) return R.fail("Excel 模板为空");

            /* ====== 解析表头 + 必填列校验 ====== */
            Map<String, Integer> colIndex = parseHeader(headerRow);                // parseHeader: 私有方法，解析表头返回{中文列名:列号}映射
            String[] required = {"工号", "年份", "月份", "项目名称", "类型", "金额"};  // 必填列名数组
            for (String req : required) {
                if (!colIndex.containsKey(req)) return R.fail("模板缺少必填列：" + req); // containsKey(): Map判key是否存在
            }

            /* ====== 遍历数据行，按 工号_年份_月份 分组 ====== */
            Map<String, TempGroup> groups = new LinkedHashMap<>();                // groups: 分组Map；key="工号_年_月"；value=TempGroup（含明细项列表）；LinkedHashMap: 保持插入顺序
            int lastRow = sheet.getLastRowNum();                                  // getLastRowNum(): 返回工作表最后一行的0-based行号
            for (int i = 1; i <= lastRow; i++) {                                  // 从第1行开始遍历（跳过第0行表头）
                Row row = sheet.getRow(i);
                if (row == null) continue;                                        // 空行跳过

                /* ====== 从Excel行中按列索引取各字段值 ====== */
                String employeeNo = getCellString(row.getCell(colIndex.get("工号")));  // row.getCell(int): 获取该行指定列号的单元格；getCellString(): 智能读Cell值为字符串
                String employeeName = colIndex.containsKey("姓名") ? getCellString(row.getCell(colIndex.get("姓名"))) : ""; // 姓名可选列，没就空串
                String yearText = getCellString(row.getCell(colIndex.get("年份")));
                String monthText = getCellString(row.getCell(colIndex.get("月份")));
                String itemName = getCellString(row.getCell(colIndex.get("项目名称")));
                String itemCode = colIndex.containsKey("项目编码") ? getCellString(row.getCell(colIndex.get("项目编码"))) : "";
                String typeText = getCellString(row.getCell(colIndex.get("类型")));
                BigDecimal amount = getCellAmount(row.getCell(colIndex.get("金额")));      // getCellAmount(): 私有方法，读Cell值为BigDecimal（金额专用，避免浮点精度问题）
                String remark = colIndex.containsKey("备注") ? getCellString(row.getCell(colIndex.get("备注"))) : "";

                if (employeeNo.isEmpty() && itemName.isEmpty()) continue;          // 工号和项目名都空 → 纯空行跳过

                /* ====== 当前行的错误前缀，用于错误提示定位 ====== */
                String prefix = "第" + (i + 1) + "行：";                            // Excel行号从1开始，POI的i从1开始，所以i+1就是Excel真实行号
                if (employeeNo.isEmpty()) { errors.add(prefix + "工号不能为空"); continue; } // continue: 跳过当前循环剩余代码，进入下一行
                if (yearText.isEmpty()) { errors.add(prefix + "年份不能为空"); continue; }
                if (monthText.isEmpty()) { errors.add(prefix + "月份不能为空"); continue; }
                if (itemName.isEmpty()) { errors.add(prefix + "项目名称不能为空"); continue; }
                if (typeText.isEmpty()) { errors.add(prefix + "类型不能为空"); continue; }
                if (amount == null) { errors.add(prefix + "金额格式错误"); continue; }

                /* ====== 解析年份和月份为Integer类型 ====== */
                Integer year;
                Integer month;
                try { year = Integer.valueOf(yearText); } catch (NumberFormatException e) { errors.add(prefix + "年份格式错误"); continue; } // Integer.valueOf(String): 字符串转Integer；NumberFormatException: 非数字格式异常
                try { month = Integer.valueOf(monthText); } catch (NumberFormatException e) { errors.add(prefix + "月份格式错误"); continue; }
                if (month < 1 || month > 12) { errors.add(prefix + "月份需在 1-12 之间"); continue; } // 月份范围1-12校验

                /* ====== 解析类型文本 + 按 工号_年_月 分组 + 构建明细项 ====== */
                String itemType = parseItemType(typeText);                         // parseItemType: "应发"/"EARN"→"EARN"，"应扣"/"DEDUCT"→"DEDUCT"
                if (itemType == null) { errors.add(prefix + "类型只能为“应发”或“应扣”"); continue; } // null表示解析失败

                String key = employeeNo + "_" + year + "_" + month;                // 分组键，同一员工同一年月的明细项归入同一组
                TempGroup group = groups.computeIfAbsent(key, k -> {                // computeIfAbsent: Map原子操作，key不存在时执行lambda创建TempGroup
                    TempGroup g = new TempGroup();
                    g.employeeNo = employeeNo;
                    g.employeeName = employeeName;
                    g.year = year;
                    g.month = month;
                    return g;
                });

                PayslipDTO.Item item = new PayslipDTO.Item();                      // PayslipDTO.Item: DTO内部类，表示一条工资明细项
                item.setItemName(itemName);
                item.setItemCode(itemCode);
                item.setItemType(itemType);
                item.setAmount(amount);
                item.setRemark(remark);
                item.setSortOrder(group.items.size() + 1);                         // sortOrder: 排序号，根据已加入该组的明细项数量+1
                group.items.add(item);
            }

            /* ====== 遍历每个分组：查员工 + 调用saveGroup事务保存 ====== */
            for (TempGroup group : groups.values()) {                               // values(): 获取Map所有value的Collection视图
                if (group.items.isEmpty()) continue;                                // 空分组跳过
                User user = userMapper.selectByEmployeeNo(group.employeeNo);        // selectByEmployeeNo: UserMapper自定义方法，按工号查用户
                if (user == null && !group.employeeName.isEmpty()) {                // 工号查不到 → 尝试用姓名兜底查询
                    List<User> list = userMapper.selectList(
                            new LambdaQueryWrapper<User>().eq(User::getUserRealname, group.employeeName).last("LIMIT 1")); // .last("LIMIT 1"): SQL末尾拼接，只取第一条（姓名不唯一）
                    if (!list.isEmpty()) user = list.get(0);
                }
                if (user == null) {
                    errors.add("工号" + group.employeeNo + "：找不到对应员工");
                    continue;
                }

                PayslipDTO dto = new PayslipDTO();
                dto.setUserId(user.getUserId());
                dto.setYear(group.year);
                dto.setMonth(group.month);
                dto.setItems(group.items);
                String error = saveGroup(dto, operatorId);                          // saveGroup: 私有方法，编程式事务包裹的单组保存
                if (error == null) {
                    success++;
                } else {
                    errors.add(user.getEmployeeNo() + " " + user.getUserRealname() + "（" + group.year + "年" + group.month + "月）：" + error);
                }
            }
        } catch (IOException e) {                                                    // IOException: POI读取文件流可能抛出的IO异常
            return R.fail("读取 Excel 失败：" + e.getMessage());                      // e.getMessage(): 获取异常的详细描述信息
        }

        /* 组装返回结果：成功数、失败数、错误详情列表 */
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", success);
        result.put("fail", errors.size());
        result.put("errors", errors);
        return R.ok(result);
    }

    /* ====== 私有方法：编程式事务保存一组工资条（一组=同一员工同一年月的所有明细项），返回null表示成功 ====== */
    private String saveGroup(PayslipDTO dto, Long operatorId) {
        TransactionTemplate tt = new TransactionTemplate(transactionManager);      // TransactionTemplate: Spring编程式事务模板，用于在try-catch里手动控制事务（比声明式@Transactional更灵活，能捕获内部异常后返回错误信息而非直接抛出）
        try {
            tt.execute(status -> {                                                 // tt.execute(): 执行事务体；status: TransactionStatus（事务状态对象，可手动setRollbackOnly回滚）
                saveOrUpdate(dto, operatorId);                                     // 调用已有的saveOrUpdate方法（该方法自身有@Transactional，会加入当前TransactionTemplate的事务中）
                return null;                                                       // 返回null表示成功，无返回值（void）
            });
            return null;                                                           // 返回null表示成功
        } catch (Exception e) {
            return e.getMessage();                                                 // 返回错误消息，不抛异常（让上层继续处理其他组）
        }
    }

    /* ====== 私有方法：解析Excel表头行，返回{中文列名: 列索引}的Map（同时放英文别名映射） ====== */
    private Map<String, Integer> parseHeader(Row row) {
        Map<String, Integer> map = new HashMap<>();                               // HashMap: 哈希表，key=列名，value=列号
        for (int i = 0; i <= row.getLastCellNum(); i++) {                         // getLastCellNum(): 返回行中最后一个单元格的列号（可能含空单元格）
            Cell cell = row.getCell(i, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL); // getCell(index, policy): RETURN_BLANK_AS_NULL: 空白单元格返回null
            if (cell == null) continue;
            String value = getCellString(cell).trim();                              // .trim(): 去除首尾空白字符（空格、制表符等）
            String norm = value.replaceAll("（.*）", "").replaceAll("\\(.*\\)", "").trim(); // replaceAll("（.*）", ""): 去掉中文括号里的备注；replaceAll("\\(.*\\)", ""): 去掉英文括号里的备注；\\(和\\): 正则转义括号；.*: 匹配任意字符
            if (norm.isEmpty()) continue;
            map.put(norm, i);                                                       // 放入{标准化列名: 列号}
            switch (norm) {                                                        // switch: Java多分支语句，匹配标准化后的列名
                case "工号": map.put("employeeNo", i); break;                       // case "工号": 匹配到"工号"时执行该分支；break: 跳出switch
                case "姓名": map.put("employeeName", i); break;
                case "年份": map.put("year", i); break;
                case "月份": map.put("month", i); break;
                case "项目名称": map.put("itemName", i); break;
                case "项目编码": map.put("itemCode", i); break;
                case "类型": map.put("itemType", i); break;
                case "金额": map.put("amount", i); break;
                case "备注": map.put("remark", i); break;
            }
        }
        return map;
    }

    /* ====== 私有方法：智能读取Excel单元格值为String（兼容数字、日期、公式、布尔等类型） ====== */
    private String getCellString(Cell cell) {
        if (cell == null) return "";
        return switch (cell.getCellType()) {                                       // switch 表达式（Java 14+）: 根据单元格类型分支；getCellType(): 返回CellType枚举值
            case STRING -> cell.getStringCellValue().trim();                        // case STRING: 返回字符串类型的值；->: 箭头表达式，直接返回结果（传统switch用冒号+break）
            case NUMERIC -> {                                                       // case NUMERIC: 数字类型单元格（可能是日期！POI中日期也存为数字）
                if (DateUtil.isCellDateFormatted(cell)) {                          // DateUtil.isCellDateFormatted(): POI工具方法，判断该数字单元格是否被格式化为日期
                    yield cell.getLocalDateTimeCellValue().toLocalDate().toString(); // yield: 在switch表达式代码块中返回值（类比传统方法里的return）；getLocalDateTimeCellValue(): 读日期时间值；toLocalDate(): 转日期；toString(): 输出"2026-09-01"格式
                }
                double d = cell.getNumericCellValue();                              // getNumericCellValue(): 读数值（double类型）
                yield d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d); // Math.rint(): 取最接近的整数（四舍六入五成双）；d==rint(d)判断是否为整数；是则去掉小数点后多余0
            }
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());            // case BOOLEAN: 布尔类型→"true"/"false"
            case FORMULA -> {                                                       // case FORMULA: 公式单元格，尝试读计算结果
                try {
                    yield String.valueOf(cell.getNumericCellValue());               // 先尝试按数字读计算结果
                } catch (Exception e) {
                    yield cell.getStringCellValue();                                 // 数字读失败则按字符串读（如文本公式）
                }
            }
            default -> "";                                                          // default: 其他类型（BLANK空白/ERROR错误/NOT_BLANK）返回空串
        };
    }

    /* ====== 私有方法：智能读取Excel单元格值为BigDecimal，用于金额字段 ====== */
    private BigDecimal getCellAmount(Cell cell) {
        if (cell == null) return null;
        try {
            return switch (cell.getCellType()) {
                case NUMERIC -> BigDecimal.valueOf(cell.getNumericCellValue());     // BigDecimal.valueOf(double): 安全地把double转BigDecimal（比new BigDecimal(double)推荐，避免二进制浮点精度问题）
                case FORMULA -> BigDecimal.valueOf(cell.getNumericCellValue());     // 公式单元格直接取计算后的数字值
                default -> new BigDecimal(getCellString(cell));                      // 其他类型：先转为字符串再构造BigDecimal（比如文本形式的"5000.00"）
            };
        } catch (Exception e) {
            return null;                                                             // 转换失败返回null，上层判null则报"金额格式错误"
        }
    }

    /* ====== 追加工资项：为指定员工指定月份的工资条追加一条提成明细项 ====== */
    @Override
    @Transactional(rollbackFor = Exception.class)                              // @Transactional: Spring声明式事务注解，rollbackFor=Exception.class指定所有Exception都回滚
    public Map<String, Object> appendCommissionItem(Map<String, Object> params, Long operatorId) { // params: 参数Map（来自RDM项目管理模块的提成发放调用）；operatorId: 操作人ID
        /* ====== 从params中安全提取各参数值 ====== */
        Long userId = convLong(params.get("userId"));                           // convLong: 私有工具方法，安全转Object为Long
        Integer year = convInt(params.get("year"));                              // convInt: 安全转Object为Integer
        Integer month = convInt(params.get("month"));
        BigDecimal amount = convDec(params.get("amount"));                      // convDec: 安全转Object为BigDecimal
        String bizKey = convStr(params.get("bizKey"));                          // convStr: 安全转Object为String
        /* ====== 必填参数校验 ====== */
        if (userId == null || year == null || month == null) {
            throw new BusinessException("提成发放参数不完整：员工与所属年月必填");
        }
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {          // compareTo(BigDecimal.ZERO): BigDecimal比较大小（不能用==，因为BigDecimal是对象）
            throw new BusinessException("提成金额必须大于 0");
        }
        if (!StringUtils.hasText(bizKey)) {                                      // StringUtils.hasText(): Spring工具，非null且非空白
            throw new BusinessException("缺少幂等键 bizKey，拒绝发放");
        }

        Map<String, Object> result = new HashMap<>();
        /* ====== 幂等校验：同一bizKey只入账一次，网络重试或重复点发放都不会重复加钱 ====== */
        Long exists = payslipItemMapper.selectCount(
                new LambdaQueryWrapper<PayslipItem>().eq(PayslipItem::getBizKey, bizKey)); // .eq(): WHERE biz_key = ?
        if (exists != null && exists > 0) {
            result.put("duplicated", true);                                       // duplicated: 标记为重复请求
            result.put("message", "该提成已发放过，未重复计入");
            return result;
        }

        /* ====== 校验员工是否存在 ====== */
        User user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException("员工不存在：" + userId);

        /* ====== 查询该员工当月工资条（不存在则自动创建一条空的） ====== */
        Payslip payslip = payslipMapper.selectOne(new LambdaQueryWrapper<Payslip>() // selectOne(): 查询单条，多条会抛TooManyResultsException
                .eq(Payslip::getUserId, userId)
                .eq(Payslip::getYear, year)
                .eq(Payslip::getMonth, month)
                .last("LIMIT 1"));                                                // .last("LIMIT 1"): 安全兜底，防止历史脏数据查出多条
        if (payslip == null) {                                                     // 工资条不存在 → 自动创建空壳
            payslip = new Payslip();
            payslip.setUserId(userId);
            payslip.setEmployeeNo(user.getEmployeeNo());                            // 冗余存储工号和姓名，方便后续查询
            payslip.setEmployeeName(user.getUserRealname());
            payslip.setYear(year);
            payslip.setMonth(month);
            payslip.setTitle(year + "年" + String.format("%02d", month) + "月工资条"); // String.format("%02d", m): 月份格式化为2位，如9→"09"
            payslip.setGrossAmount(BigDecimal.ZERO);                                // 初始合计为0
            payslip.setDeductionAmount(BigDecimal.ZERO);
            payslip.setNetAmount(BigDecimal.ZERO);
            payslip.setPublished(0);                                                 // 初始状态：未发布
            payslip.setReadFlag(0);                                                  // 初始状态：未读
            payslip.setCreateBy(operatorId);
            payslip.setCreateTime(LocalDateTime.now());
            payslip.setUpdateTime(LocalDateTime.now());
            payslipMapper.insert(payslip);                                           // insert(): 插入后payslipId自动回填
        } else if (payslip.getPublished() != null && payslip.getPublished() == 1) {
            /* 已发布的工资条是员工看过的事实，不能悄悄改数，只能红冲后重发 */
            throw new BusinessException("该员工 " + year + "-" + month + " 工资条已发布，提成需财务红冲后重新发放");
        }

        /* ====== 构建提成明细项并插入 ====== */
        PayslipItem item = new PayslipItem();
        item.setPayslipId(payslip.getPayslipId());                                   // 关联主表
        String itemName = convStr(params.get("itemName"));
        item.setItemName(StringUtils.hasText(itemName) ? itemName : "项目提成");    // itemName兜底：没传就用"项目提成"
        item.setItemCode("PROJECT_COMMISSION");                                     // itemCode: 提成项目的固定编码
        item.setItemType("EARN");                                                    // itemType: EARN=应发项（提成属于应发）
        item.setAmount(amount);
        item.setRemark(convStr(params.get("remark")));
        item.setSortOrder(90);                                                       // sortOrder: 提成项默认排到后面（90比大部分项大）
        item.setBizKey(bizKey);                                                      // bizKey: 幂等键，下次再来同一个就跳过
        item.setSourceType("RDM_COMMISSION");                                        // sourceType: 来源类型（RDM=项目管理模块）
        item.setSourceId(convLong(params.get("sourceId")));                          // sourceId: 来源单据ID（RDM项目提成单ID）
        payslipItemMapper.insert(item);

        /* ====== 重算工资条合计金额 ====== */
        recalcPayslipTotals(payslip.getPayslipId());                                 // recalcPayslipTotals: 私有方法，重新累加所有明细项的应发/应扣/实发

        /* ====== 返回成功结果 ====== */
        result.put("duplicated", false);
        result.put("payslipId", payslip.getPayslipId());
        result.put("itemId", item.getItemId());
        result.put("itemName", item.getItemName());
        return result;
    }

    /** 追加工资项后重算合计，保证应发 - 应扣 = 实发 */
    private void recalcPayslipTotals(Long payslipId) {
        List<PayslipItem> items = payslipItemMapper.selectList(
                new LambdaQueryWrapper<PayslipItem>().eq(PayslipItem::getPayslipId, payslipId));
        BigDecimal gross = BigDecimal.ZERO;
        BigDecimal deduct = BigDecimal.ZERO;
        for (PayslipItem i : items) {
            if (i.getAmount() == null) continue;
            if ("DEDUCT".equalsIgnoreCase(i.getItemType())) {
                deduct = deduct.add(i.getAmount());
            } else {
                gross = gross.add(i.getAmount());
            }
        }
        Payslip p = payslipMapper.selectById(payslipId);
        if (p == null) return;
        p.setGrossAmount(gross);
        p.setDeductionAmount(deduct);
        p.setNetAmount(gross.subtract(deduct));
        p.setUpdateTime(LocalDateTime.now());
        payslipMapper.updateById(p);
    }

    /* ====== 以下为 Object→基础类型 的安全转换工具方法（处理Feign调用传参类型不确定的情况） ====== */

    /* ====== Object → String：null安全，trim去空白 ====== */
    private static String convStr(Object v) {                                    // private static: 私有静态工具方法，不依赖实例
        return v == null ? null : String.valueOf(v).trim();                       // String.valueOf(Object): 万能转String，null→"null"字符串；v==null前置判空避免"null"
    }

    /* ====== Object → Long：兼容Number直接转型、String数字解析，异常都返回null ====== */
    private static Long convLong(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return null;                // isBlank(): Java 11+ 判空白（含全空格）
        if (v instanceof Number n) return n.longValue();                          // instanceof Number n: Java 16+ 模式匹配，如果是Number实例直接取longValue()
        try {
            return Long.valueOf(String.valueOf(v).trim());                        // 兜底：转String再转Long
        } catch (NumberFormatException e) {
            return null;                                                           // 解析失败返回null，不抛异常
        }
    }

    /* ====== Object → Integer：复用convLong，再long→int ====== */
    private static Integer convInt(Object v) {
        Long l = convLong(v);
        return l == null ? null : l.intValue();                                    // long.intValue(): 截取低32位
    }

    /* ====== Object → BigDecimal：兼容BigDecimal直接返回、Number转valueOf、String解析 ====== */
    private static BigDecimal convDec(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return null;
        if (v instanceof BigDecimal b) return b;                                   // instanceof BigDecimal b: 模式匹配，已经是BigDecimal直接返回
        if (v instanceof Number n) return BigDecimal.valueOf(n.doubleValue());      // 其他Number子类→先转double再BigDecimal.valueOf（安全）
        try {
            return new BigDecimal(String.valueOf(v).trim());                        // String形式→直接构造（保留精度）
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /* ====== 私有方法：解析Excel中"类型"列的文本为系统内部编码 ====== */
    private String parseItemType(String text) {
        String v = text.trim();
        if ("应扣".equals(v) || "DEDUCT".equalsIgnoreCase(v) || "扣".equals(v) || "扣款".equals(v) || "减".equals(v)) { // equalsIgnoreCase: 忽略大小写
            return "DEDUCT";                                                       // DEDUCT: 系统内部表示"应扣项"
        }
        if ("应发".equals(v) || "EARN".equalsIgnoreCase(v) || "发".equals(v) || "加".equals(v)) {
            return "EARN";                                                         // EARN: 系统内部表示"应发项"
        }
        return null;                                                               // 无法识别返回null，上层会报错误
    }

    /* ====== Excel导入时使用的临时分组内部类（static内部类，不持有外部类引用） ====== */
    private static class TempGroup {                                              // private static: 外部类内可见、静态内部类（不依赖外部类实例）
        String employeeNo;                                                         // 工号
        String employeeName;                                                       // 姓名（兜底用）
        Integer year;                                                              // 年份
        Integer month;                                                             // 月份
        final List<PayslipDTO.Item> items = new ArrayList<>();                    // final: 引用不可变；items: 该员工该月的所有明细项列表
    }
}