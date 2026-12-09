package com.oacloud.ai.tool;

import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.ai.config.OaAiProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;

import java.util.List;
import java.util.Map;

/**
 * 系统管理工具箱：AI 可调用的系统类查询能力。
 *
 * <p>工资条查询走员工自助接口（/api/salary/payslip/my），
 * 后端按 X-User-Id 强过滤且只返回已发布的，AI 无法查询他人薪资。
 * 通讯录查询只返回姓名、部门与公司邮箱，用于把收件人解析成真实地址。
 * 管理员工资条（page）需要 salary:payslip:read 权限，不开放给 AI。
 */
@Slf4j
public class SystemTools {

    /** 业务服务内部客户端：工资条走员工自助接口、通讯录走邮件服务接口 */
    private final OaInternalClient client;
    /** AI 配置：取 tool-max-rows 控制一次返回多少条 */
    private final OaAiProperties properties;
    /** 当前登录人：工资条只能查本人，模型无法指定查别人 */
    private final Long userId;

    /** 构造器注入内部客户端、AI 配置与当前登录人：userId 由服务端传入，模型无法指定查谁。 */
    public SystemTools(OaInternalClient client, OaAiProperties properties, Long userId) {
        this.client = client;
        this.properties = properties;
        this.userId = userId;
    }

    /** 查本人已发布工资条并拼成文本（年月、应发、扣款、实发），最多展示 toolMaxRows 条，超出只报剩余条数。 */
    @Tool(description = "查询当前登录用户本人的工资条（仅已发布的），含应发、扣款、实发和明细项。"
            + "当用户问「我的工资」「工资条」「上月发了多少工资」时调用。"
            + "只能查本人的，无法查询他人薪资，也不要向用户承诺可以代查别人工资。")
    public String queryMyPayslips() {
        try {
            // 走员工自助接口，服务端按 X-User-Id 只返回本人且已发布的工资条，AI 侧没有查他人的入口
            List<Map<String, Object>> rows = client.myPayslips(userId, maxRows());
            if (rows == null || rows.isEmpty()) return "我的工资条：暂无已发布的工资条记录";
            // 只拼年月、工资条标题与三个金额；明细项留在工资条页面看，不把整份薪资明细带进对话上下文
            StringBuilder builder = new StringBuilder("我的工资条（共 ").append(rows.size()).append(" 条）");
            // 接口已按 maxRows 取数，这里再用 limit 兜一层：rows.size() 与配置不一致时循环也不会越界
            int limit = Math.min(rows.size(), maxRows());
            for (int i = 0; i < limit; i++) {
                Map<String, Object> row = rows.get(i);
                builder.append("\n").append(i + 1).append(". ")
                        .append(row.get("year")).append("年").append(row.get("month")).append("月")
                        .append("，").append(row.get("title"))
                        .append("，应发 ").append(row.get("grossAmount"))
                        .append("，扣款 ").append(row.get("deductionAmount"))
                        .append("，实发 ").append(row.get("netAmount"));
            }
            // 超出上限的部分只报条数，避免一次把所有工资条塞进提示词
            if (rows.size() > limit) builder.append("\n...另有 ").append(rows.size() - limit).append(" 条未展示");
            return builder.toString();
        } catch (Exception exception) {
            log.warn("AI 工具 queryMyPayslips 执行失败 userId={}", userId, exception);
            return exception.getMessage() == null || exception.getMessage().isBlank()
                    ? "服务暂时不可用" : exception.getMessage();
        }
    }

    /**
     * 查询可发邮件的公司联系人（姓名+部门+公司邮箱）。
     * 用户说「邮件通知研发部总监」这类按姓名/职位指代收件人时，先查通讯录解析出真实邮箱，
     * 严禁凭职位名编造邮箱地址。
     */
    @Tool(description = "查询公司通讯录（真实 userId、姓名、部门、公司邮箱）。"
            + "用户以姓名指代收件人或会议参会人时调用，结果里的 userId 是数据库真实编号，"
            + "创建会议、预约会议室、发消息时必须使用这里返回的 userId；匹配不到时如实告诉用户，禁止编造 userId 或邮箱。")
    public String searchContacts() {
        try {
            // 调邮件服务的通讯录接口：按当前用户可见范围返回可发信联系人，手机号等隐私字段接口侧就不返回
            List<Map<String, Object>> rows = client.mailContacts(userId);
            if (rows == null || rows.isEmpty()) return "通讯录：暂无可发邮件的联系人";
            StringBuilder builder = new StringBuilder("通讯录联系人（共 ").append(rows.size()).append(" 人，userId 为真实编号）：");
            // 通讯录只取用户编号/姓名/部门/公司邮箱，手机号、工号等隐私字段由接口侧就不返回
            // 最多列 100 人（接口侧最多取 200 人），超出只报总数，避免整份通讯录撑爆上下文
            int limit = Math.min(rows.size(), 100);
            for (int i = 0; i < limit; i++) {
                Map<String, Object> row = rows.get(i);
                // userId 必须展示：模型创建会议时要用这个真实编号，不能自己编 123456 这类数字
                builder.append("\n").append(i + 1).append(". ")
                        .append("userId=").append(row.get("userId")).append("，")
                        .append(row.get("realName"))
                        .append("（").append(row.get("deptName")).append("）：")
                        .append(row.get("companyEmail"));
            }
            if (rows.size() > limit) builder.append("\n...共 ").append(rows.size()).append(" 人，已列出前 ").append(limit);
            return builder.toString();
        } catch (Exception exception) {
            log.warn("AI 工具 searchContacts 执行失败 userId={}", userId, exception);
            return exception.getMessage() == null || exception.getMessage().isBlank()
                    ? "通讯录服务暂时不可用" : exception.getMessage();
        }
    }

    /** 单次展示上限取自配置 oa.ai.tool-max-rows，配成 0 或负数时兜底为 1 条。 */
    private int maxRows() {
        // 配置缺失时会是 0 或负数，兜底为 1 条，避免下游 limit 传 0 查不到任何数据
        return Math.max(1, properties.getToolMaxRows());
    }
}
