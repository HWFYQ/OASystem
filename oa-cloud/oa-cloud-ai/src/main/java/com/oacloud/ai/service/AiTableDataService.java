package com.oacloud.ai.service;

import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 表格数据自动回填：模型只声明"要导出哪类数据 + 查询条件/列名"，
 * 后端直接查业务系统拿真实数据组装 rows，模型不再自己拼二维表（否则经常只给表头不给数据）。
 */
@Service
@RequiredArgsConstructor
public class AiTableDataService {

    /** 业务服务内部客户端：考勤、任务、待办、公告等数据都从对应服务取 */
    private final OaInternalClient client;
    /** 直接查库：部分源（如考勤统计）直接按库内数据汇总，少一次服务往返 */
    private final JdbcTemplate jdbc;

    /**
     * 支持的数据源与默认列头。用户可通过 columns 参数指定想要的中文列，后端尽力映射真实字段。
     *
     * <p>Map.of(...) 是不可变 Map 的工厂写法：每个 "编码", List.of(列...), 就是一组「键 → 值」，
     * 键是数据源编码（调用方传 source 时用），值是默认中文列头、顺序就是导出时的列顺序。</p>
     */
    private static final Map<String, List<String>> HEADERS = Map.of(
            "ATTENDANCE", List.of("日期", "星期", "上班状态", "下班状态", "当日状态", "请假天数", "备注"),      // 考勤明细：逐日打卡记录
            "ATTENDANCE_STATS", List.of("姓名", "部门", "迟到次数", "早退次数", "旷工天数", "请假天数"),        // 考勤统计：按人汇总
            "TASKS", List.of("任务标题", "状态", "截止时间", "发布人"),                                        // 我收到的任务
            "TODO", List.of("流程标题", "类型", "发起人", "到达时间"),                                         // 我的待办流程
            "NOTICES", List.of("公告标题", "类型", "发布部门", "发布时间")                                     // 公告列表
    );

    /**
     * 按数据源查询并组装成「表头 + 数据行」的二维表，供 AI 生成表格草稿时直接使用。
     *
     * @param source  数据源
     * @param params  查询条件，如 {"year":2026,"month":10}
     * @param columns 用户想要的中文列名；为空则用默认列头
     */
    public List<List<String>> rows(Long userId, String source, Map<String, Object> params, List<String> columns) {
        // 数据源统一去空格转大写，兼容前端/模型传 attendance、Attendance 这类写法
        String key = source == null ? "" : source.trim().toUpperCase(Locale.ROOT);
        // 数据源白名单：只有 HEADERS 里登记的 5 类可导出，拦住模型随口拼出的表名或接口名
        if (!HEADERS.containsKey(key))
            throw new BusinessException("不支持的数据源：" + source + "，支持 ATTENDANCE/ATTENDANCE_STATS/TASKS/TODO/NOTICES");
        // params 为 null 时换成空 Map（Map.of() 是不可变空表），下面各处 p.get(...) 才不会空指针
        Map<String, Object> p = params == null ? Map.of() : params;
        // 用户指定 columns 时完全按他给的列导；没指定才用 HEADERS 里的默认中文列头
        List<String> headers = (columns == null || columns.isEmpty()) ? HEADERS.get(key) : columns;

        // 每个数据源走各自的服务或本地 SQL 取真实数据；key 已过白名单，不会出现任意来源
        // 后面的 200 是单次导出条数上限，够演示用，也避免一次把全表拉进内存
        List<Map<String, Object>> data = switch (key) {
            case "ATTENDANCE" -> attendance(userId, p);
            case "ATTENDANCE_STATS" -> attendanceStats(userId, p);
            case "TASKS" -> client.myReceivedTasks(userId, 200);
            case "TODO" -> client.myTodoProcesses(userId, 200);
            case "NOTICES" -> client.noticeList(userId, 200);
            // 白名单已挡住未知数据源，这里的 default 只是让 switch 语法完整，正常不会走到
            default -> List.of();
        };
        // data 里每行是各服务返回的 Map，按用户要的中文表头逐列解析；解析不到的列留空串
        List<List<String>> rows = new ArrayList<>();
        // 第一行放表头；new ArrayList<>(headers) 复制一份，避免后面往 rows 里写时改到 HEADERS 的固定列表
        rows.add(new ArrayList<>(headers));
        for (Map<String, Object> row : data) {
            List<String> line = new ArrayList<>();
            // 逐列按中文表头找真实字段，cell() 再统一转字符串并防公式注入
            for (String h : headers) line.add(cell(resolve(key, row, h)));
            rows.add(line);
        }
        // 只剩表头说明该数据源在当前条件下没有数据，直接提示，不导出空表
        if (rows.size() == 1) throw new BusinessException("该数据源暂无可导出的数据");
        return rows;
    }

    /** 不指定列时的重载：沿用该数据源的默认中文列头。 */
    public List<List<String>> rows(Long userId, String source, Map<String, Object> params) {
        return rows(userId, source, params, List.of());
    }

    /** 查本人某月考勤明细：yearMonth 从参数解析出年月，再调考勤服务拿逐日记录。 */
    private List<Map<String, Object>> attendance(Long userId, Map<String, Object> p) {
        // yearMonth 返回 int[]{年, 月}，下标 0 是年、1 是月，按顺序传给考勤服务的 (userId, year, month)
        int[] ym = yearMonth(p);
        return client.monthAttendance(userId, ym[0], ym[1]);
    }

    /**
     * 考勤统计：按人聚合迟到/早退/旷工/请假天数。
     * scope=ALL 时导出所有在职员工——仅人事部可查；否则只导出本人。
     */
    private List<Map<String, Object>> attendanceStats(Long userId, Map<String, Object> p) {
        int[] ym = yearMonth(p);
        // 拼成库里 month_ofyear 的格式：%04d 年份补足 4 位、%02d 月份补足 2 位，如 2026-09
        String month = String.format("%04d-%02d", ym[0], ym[1]);
        // scope 支持 ALL / ALL_EMPLOYEES 两种写法，都表示导出全员；其余值一律按本人处理
        String scope = Objects.toString(p.get("scope"), "").trim().toUpperCase(Locale.ROOT);
        boolean all = "ALL".equals(scope) || "ALL_EMPLOYEES".equals(scope);

        String sql;
        Object[] args;
        // 两个分支共用同一组聚合列，只差 WHERE 条件，改统计口径时两边都要改
        if (all) {
            requireHr(userId); // 仅人事部能查全员
            // 表：aoa_user 员工、aoa_attends 每日考勤、aoa_dept 部门；唯一的 ? 是月份，如 2026-10
            // 状态码：11 迟到、12 早退、14 旷工；holiday_days 是当天请假天数，SUM 后即当月合计
            // u.user_isoffice=1 只统计在职员工，离职人员不进报表
            sql = "SELECT u.user_realname AS 姓名, d.dept_name AS 部门, "
                    + "SUM(CASE WHEN a.am_status_key='11' OR a.pm_status_key='11' THEN 1 ELSE 0 END) AS 迟到次数, "
                    + "SUM(CASE WHEN a.am_status_key='12' OR a.pm_status_key='12' THEN 1 ELSE 0 END) AS 早退次数, "
                    + "SUM(CASE WHEN a.status_key='14' THEN 1 ELSE 0 END) AS 旷工天数, "
                    + "COALESCE(SUM(a.holiday_days),0) AS 请假天数 "
                    + "FROM aoa_user u JOIN aoa_attends a ON a.user_id=u.user_id "
                    + "LEFT JOIN aoa_dept d ON u.dept_id=d.dept_id "
                    + "WHERE a.month_ofyear=? AND u.user_isoffice=1 "
                    + "GROUP BY u.user_id,u.user_realname,d.dept_name ORDER BY d.dept_name,u.user_realname";
            args = new Object[]{month};
        } else {
            // 本人分支的两个 ? 依次是月份和当前用户 userId，只聚合自己的考勤
            sql = "SELECT u.user_realname AS 姓名, d.dept_name AS 部门, "
                    + "SUM(CASE WHEN a.am_status_key='11' OR a.pm_status_key='11' THEN 1 ELSE 0 END) AS 迟到次数, "
                    + "SUM(CASE WHEN a.am_status_key='12' OR a.pm_status_key='12' THEN 1 ELSE 0 END) AS 早退次数, "
                    + "SUM(CASE WHEN a.status_key='14' THEN 1 ELSE 0 END) AS 旷工天数, "
                    + "COALESCE(SUM(a.holiday_days),0) AS 请假天数 "
                    + "FROM aoa_user u JOIN aoa_attends a ON a.user_id=u.user_id "
                    + "LEFT JOIN aoa_dept d ON u.dept_id=d.dept_id "
                    + "WHERE a.month_ofyear=? AND a.user_id=? "
                    + "GROUP BY u.user_id,u.user_realname,d.dept_name";
            args = new Object[]{month, userId};
        }
        // 结果行的键就是 SQL 里的中文别名（姓名/部门/迟到次数…），下面直接按别名转成 Map
        List<Map<String, Object>> result = jdbc.queryForList(sql, args);
        // 把数值转成干净的 Double/Long，便于前端展示
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : result) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("姓名", Objects.toString(r.get("姓名"), ""));
            m.put("部门", Objects.toString(r.get("部门"), ""));
            m.put("迟到次数", numberValue(r.get("迟到次数")));
            m.put("早退次数", numberValue(r.get("早退次数")));
            m.put("旷工天数", numberValue(r.get("旷工天数")));
            // 请假可能是半天，保留两位小数；迟到/早退/旷工是次数，统一转 Long
            Object hd = r.get("请假天数");
            m.put("请假天数", hd instanceof Number n ? Math.round(n.doubleValue() * 100) / 100.0 : 0d);
            out.add(m);
        }
        return out;
    }

    /** 仅人事部员工可导出全员考勤 */
    private void requireHr(Long userId) {
        // 没有独立权限码，按部门名是否含「人事」判断；部门改名或多部门兼职会误判，属演示版简化
        // 查当前用户的部门名：LEFT JOIN 保证没挂部门的用户也能返回 null，而不是整行查不到
        String dept = jdbc.query(
                "SELECT d.dept_name FROM aoa_user u LEFT JOIN aoa_dept d ON u.dept_id=d.dept_id WHERE u.user_id=?",
                rs -> rs.next() ? rs.getString(1) : null, userId);
        if (dept == null || !dept.contains("人事"))
            throw new BusinessException("权限不足：仅人事部员工可导出全员考勤统计，其他部门只能导出本人数据");
    }

    /** SUM 结果可能是 BigDecimal/Long/Double，统一转 Long 给前端；null 或非数字记 0。 */
    private static Object numberValue(Object value) {
        if (value instanceof Number n) return n.longValue();
        return 0L;
    }

    /** 单条考勤行按列名取值：支持中文列名直接命中（统计结果），也支持明细字段映射 */
    private Object resolve(String source, Map<String, Object> row, String header) {
        // 先按中文列名直接命中（统计结果已用中文键），再按数据源映射成英文字段，最后兜底算状态值
        if (row.containsKey(header)) return row.get(header); // 考勤统计已用中文列名装好
        String key = columnKey(source, header);
        if (row.containsKey(key)) return row.get(key);
        // 迟到次数等统计指标在明细里按状态算
        return switch (header) {
            case "迟到次数" -> (isStatus(row.get("am_status_key"), 11) || isStatus(row.get("pm_status_key"), 11)) ? 1 : 0;
            default -> "";
        };
    }

    /** 判断状态码是否等于期望值：库里可能是字符串 "11" 也可能是数字 11，统一转 int 再比。 */
    private static boolean isStatus(Object value, int expected) {
        if (value == null) return false;
        try { return Integer.parseInt(String.valueOf(value).trim()) == expected; }
        catch (Exception e) { return false; }
    }

    /** 解析要导出哪个月：period 支持 THIS_MONTH/LAST_MONTH，否则读 year+month，缺省为当前月。 */
    private static int[] yearMonth(Map<String, Object> p) {
        // period 优先级最高：LAST_MONTH 取上月，THIS_MONTH/CURRENT 取本月；都没有才读 year+month
        LocalDate now = LocalDate.now();
        String period = Objects.toString(p.get("period"), "").trim().toUpperCase(Locale.ROOT);
        if ("LAST_MONTH".equals(period)) {
            LocalDate last = now.minusMonths(1);
            return new int[]{last.getYear(), last.getMonthValue()};
        }
        if ("THIS_MONTH".equals(period) || "CURRENT".equals(period)) return new int[]{now.getYear(), now.getMonthValue()};
        // year/month 来自 params，转不成整数就回落到当前年月；月份超界直接报错，避免查出脏数据
        int year = number(p.get("year"), now.getYear());
        int month = number(p.get("month"), now.getMonthValue());
        if (month < 1 || month > 12) throw new BusinessException("月份需在1到12之间");
        return new int[]{year, month};
    }

    /** 中文列名 → 后端返回字段名 */
    private String columnKey(String source, String header) {
        // 键是「数据源:中文列名」：同一个中文列名在不同数据源含义不同（如「状态」），必须带前缀
        return switch (source + ":" + header) {
            case "ATTENDANCE:日期" -> "attend_date";      // 考勤日期 yyyy-MM-dd
            case "ATTENDANCE:星期" -> "weekOfday";        // 星期几（中文）
            case "ATTENDANCE:上班状态" -> "amStatusName"; // 上午打卡状态
            case "ATTENDANCE:下班状态" -> "pmStatusName"; // 下午打卡状态
            case "ATTENDANCE:当日状态" -> "statusName";   // 当日总体考勤结论
            case "ATTENDANCE:请假天数" -> "holidayDays";  // 当日请假天数
            case "ATTENDANCE:备注" -> "remark";           // 考勤备注（补卡原因等）
            case "TASKS:任务标题" -> "taskTitle";         // 我发布的任务标题
            case "TASKS:状态" -> "statusName";            // 任务状态中文
            case "TASKS:截止时间" -> "taskEndTime";       // 任务截止时间
            case "TASKS:发布人" -> "taskUserName";        // 任务发布人
            case "TODO:流程标题" -> "title";              // 待办流程标题
            case "TODO:类型" -> "processTypeName";        // 待办流程类型中文
            case "TODO:发起人" -> "userName";             // 待办发起人
            case "TODO:到达时间" -> "createTime";         // 待办到达时间
            case "NOTICES:公告标题" -> "title";           // 公告标题
            case "NOTICES:类型" -> "typeName";            // 公告类型中文
            case "NOTICES:发布部门" -> "deptName";        // 发布部门
            case "NOTICES:发布时间" -> "createTime";      // 公告发布时间
            // default 原样返回，兼容调用方直接传英文字段名或自定义列
            default -> header;
        };
    }

    /** 单元格统一转字符串，并对 = + @ - 开头的值加单引号，防止导出 CSV 后被当公式执行。 */
    private static String cell(Object value) {
        if (value == null) return "";
        String text = Objects.toString(value, "");
        // stripLeading 先跳过空格，防止 " =1+1" 这种前置空格绕过判断
        String leading = text.stripLeading();
        if (!leading.isEmpty() && "=+@-".indexOf(leading.charAt(0)) >= 0) return "'" + text; // 公式注入防护
        return text;
    }

    /** 参数转 int，空值或非数字用 fallback 兜底（例如 year/month 传了中文或空串）。 */
    private static int number(Object value, int fallback) {
        if (value == null) return fallback;
        try { return Integer.parseInt(String.valueOf(value).trim()); }
        catch (Exception e) { return fallback; }
    }
}
