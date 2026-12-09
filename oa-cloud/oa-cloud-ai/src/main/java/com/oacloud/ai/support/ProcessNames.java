package com.oacloud.ai.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 流程类型与状态的统一取名工具。
 *
 * <p>库里 {@code aoa_process.process_type} 同时存在两种写法：数字编码（20、21…）和英文键
 * （holiday、bursement…）。字典表只覆盖了数字编码，直接查字典会让英文键原样出现，
 * 周报和审批摘要里就会冒出「bursement 1 条」这种半成品文案。</p>
 *
 * <p>这里先查字典，再落到内置映射，最后才回退原始值；状态同理，并且把
 * 「已完成 / 已通过 / 已驳回 / 仍在流转」的判断也收在一处，避免各服务各写一套口径。</p>
 */
public final class ProcessNames {

    /** 状态：1待审批 2审批中 3已通过 4已拒绝 5已完成，20-26 为旧版编码 */
    private static final Map<String, String> STATUS = Map.ofEntries( // Map.ofEntries 是构造「不可变 Map」的工厂写法，括号里一串 Map.entry，每个 entry 就是一组键值对
            Map.entry("1", "待审批"),      // 新提交，等第一个审批人处理
            Map.entry("2", "审批中"),      // 已有人通过，仍在流转
            Map.entry("3", "已通过"),      // 审批链全部通过
            Map.entry("4", "已驳回"),      // 被任一审批人驳回
            Map.entry("5", "已完成"),      // 审批通过且业务已办结
            Map.entry("20", "审批中"),     // 旧版编码：审批中
            Map.entry("21", "已通过"),     // 旧版编码：已通过
            Map.entry("22", "已驳回"),     // 旧版编码：已驳回
            Map.entry("23", "已撤销"),     // 旧版编码：发起人主动撤销
            Map.entry("24", "待经理审批"), // 旧版编码：停在经理节点
            Map.entry("25", "待人事审批"), // 旧版编码：停在人事节点
            Map.entry("26", "待财务审批")); // 旧版编码：停在财务节点

    /** 类型：英文键是业务模块直接写入的，字典里没有对应行 */
    private static final Map<String, String> TYPE = Map.ofEntries( // 同样用 Map.ofEntries 拼一张 键=英文类型码 / 值=中文名 的对照表
            Map.entry("holiday", "请假申请"),      // 请假流程，库里写 holiday
            Map.entry("bursement", "报销申请"),    // 报销流程，库里写的是少一个 m 的 bursement
            Map.entry("evection", "出差申请"),     // 出差流程
            Map.entry("overtime", "加班申请"),     // 加班流程
            Map.entry("regular", "转正申请"),      // 转正流程
            Map.entry("resign", "离职申请"),       // 离职流程
            Map.entry("meeting_room", "会议室预约"), // 会议室预定流程
            Map.entry("notepaper", "用印申请"));   // 用印（盖章）流程

    /** 工具类只提供静态方法，私有构造避免被实例化。 */
    private ProcessNames() { }

    /** 终态：通过、已完成、驳回、撤销都不再流转 */
    public static boolean finished(String code) {
        String key = normalize(code); // 先统一成去空格的字符串，避免 null 或带空格导致比不中
        return List.of("3", "5", "21", "22", "23", "4").contains(key); // 3已通过/5已完成/21已通过/22已驳回/23已撤销/4已驳回 都算终态
    }

    /** 被驳回（区别于正常通过），驳回率统计用 */
    public static boolean rejected(String code) {
        String key = normalize(code); // 同样先归一化
        return "4".equals(key) || "22".equals(key); // 4 是新版驳回码，22 是旧版驳回码
    }

    /** 仍在流转：既没通过也没驳回，也没撤销 */
    public static boolean running(String code) {
        return !finished(code); // 不在终态里就是在流转中
    }

    /** 状态中文名：先查字典（管理员可自行改名），查不到用内置映射，最后回退原值 */
    public static String status(JdbcTemplate jdbc, Object code) {
        String key = normalize(code); // 状态码归一化
        if (key.isEmpty()) return ""; // 没有状态码就没有名字
        String fromDict = dict(jdbc, "process_status", key); // 先去数据字典查，管理员可以在字典里改显示名
        if (fromDict != null) return fromDict; // 字典里配了就优先用字典的名字
        return STATUS.getOrDefault(key, key); // 字典没有就用内置对照表，再没有就原样返回状态码
    }

    /** 类型中文名：先查字典，再查英文键映射，最后回退原值 */
    public static String type(JdbcTemplate jdbc, String code) {
        String key = code == null ? "" : code.trim(); // null 当空串，别的去掉首尾空格
        if (key.isEmpty()) return "流程"; // 没类型码时给个通用名，避免界面上出现空白
        String fromDict = dict(jdbc, "process_type", key); // 先查字典
        if (fromDict != null) return fromDict; // 字典配了就用字典
        return TYPE.getOrDefault(key.toLowerCase(Locale.ROOT), key); // 内置表按小写英文键匹配，都没命中就原样返回
    }

    /** 审批轨迹里的结果字段：库里既有 approved/pass，也有 reject/rejected，统一判断 */
    public static boolean flowRejected(Object status) {
        String value = Objects.toString(status, "").trim().toLowerCase(Locale.ROOT); // Objects.toString 把 null 变成指定的空串，再转小写统一比较
        // 注意：这里判断的是审批轨迹的结果字段，不是上面的流程状态码，2 在轨迹里表示驳回
        // 另外兼容 reject/rejected 开头和英文 no 两种旧写法
        return value.startsWith("reject") || "2".equals(value) || "no".equals(value);
    }

    /** 查数据字典：model 是字典分组（process_status / process_type），key 是编码；查不到返回 null。 */
    private static String dict(JdbcTemplate jdbc, String model, String key) {
        try { // 字典表缺失或字段异常都要兜住，不能让取名失败拖垮业务
            // 两个 ? 依次对应 dict_model 和 dict_key；字典缺这一行时 queryForList 返回空列表而不是报错
            List<String> values = jdbc.queryForList(
                    "SELECT dict_value FROM aoa_dict WHERE dict_model=? AND dict_key=?", // 从字典表取显示值
                    String.class, model, key); // 第二个参数是结果类型（转成 String），后面依次填进两个 ?
            // 取第一行：同一 model+key 正常只有一条；空值或空白视为没配，继续走内置映射
            if (!values.isEmpty() && values.get(0) != null && !values.get(0).isBlank()) return values.get(0);
        } catch (Exception ignored) { // ignored 表示异常对象不用处理，只想知道「失败了」
            // 字典表缺失或字段异常时按内置映射走，不影响主流程
        }
        return null; // 返回 null 表示字典没配，调用方继续用内置映射
    }

    /** 把状态码/类型码统一成去空格的字符串；null 视为空串，供上面所有映射查表。 */
    private static String normalize(Object value) {
        return value == null ? "" : String.valueOf(value).trim(); // null 转空串，其它转字符串再去首尾空格
    }
}
