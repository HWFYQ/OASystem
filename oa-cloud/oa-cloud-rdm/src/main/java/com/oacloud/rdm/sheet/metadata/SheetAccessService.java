package com.oacloud.rdm.sheet.metadata;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 表级权限：唯一判定点。
 *
 * <h3>为什么要有这个</h3>
 * <p>{@code sheet:view:read} 是个很宽的权限（研发三个角色都有）。在它之上不加表级隔离，
 * 任何研发同学都能在表格页翻到别人建的「薪资核定」「人员谈话记录」——这不是"共享"，是漏。</p>
 *
 * <h3>四种级别</h3>
 * <ul>
 *   <li>{@code MANAGE}：全局表管理员（{@code sheet:table:manage}）或该表 owner。可改名、改可见性、授权、删除；</li>
 *   <li>{@code WRITE}：ACL 里 {@code can_write=1}。可改数据、可提交表单；</li>
 *   <li>{@code READ}：组织内可见（visibility=ORG）或 ACL 里 {@code can_read=1}。只读；</li>
 *   <li>{@code NONE}：看不见，列表里根本不出现。</li>
 * </ul>
 *
 * <h3>两个容易搞错的地方</h3>
 * <p><b>一、ORG 表的写权限不来自表级配置。</b>可见性是 ORG 表示"大家都能看"，
 * 能不能写仍由全局 {@code sheet:record:write} 决定——否则给某张表设了 ORG，
 * 就等于把它变成了人人都能改的表，这与"共享视图"的直觉不符。所以
 * {@link #requireWrite} 对 ORG 表会再查一次全局写权限码。</p>
 *
 * <p><b>二、owner 恒为 MANAGE。</b>建表人必须能管自己的表，哪怕没被授予任何 ACL，
 * 否则建完表改不了名、删不掉，只能求管理员——这不合理。</p>
 *
 * <p>只做表级，不做行级：自建表没有统一的业务语义（谁是"我的记录"取决于表设计），
 * 硬加一层只会让人困惑。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SheetAccessService {

    /** 全局表管理员：可管理所有表，可查看所有私有表 */
    public static final String PERM_TABLE_MANAGE = "sheet:table:manage";
    /** 写数据/提交表单的全局权限码 */
    public static final String PERM_RECORD_WRITE = "sheet:record:write";

    public static final String VIS_ORG = "ORG";
    public static final String VIS_PRIVATE = "PRIVATE";
    public static final String VIS_ACL = "ACL";

    public enum Level { NONE, READ, WRITE, MANAGE }

    private final JdbcTemplate jdbcTemplate;
    private final PermissionGuard permissionGuard;

    /* ==================== 判定 ==================== */

    /**
     * 表对某人的权限级别。
     *
     * @param permCodes 调用方已缓存的权限码（Controller 里 {@code permissionGuard.permissionCodes(userId)}），
     *                  传 null 表示"没查过"，此时按无权限处理——宁可少给，不可多给
     */
    public Level level(Map<String, Object> table, Long userId, List<String> permCodes) {
        if (table == null || userId == null) return Level.NONE;
        if (permCodes != null && permCodes.contains(PERM_TABLE_MANAGE)) return Level.MANAGE;

        Long ownerId = asLong(table.get("owner_id"));
        if (ownerId != null && ownerId.equals(userId)) return Level.MANAGE;

        String visibility = str(table.get("visibility"), VIS_ORG);
        if (VIS_PRIVATE.equals(visibility)) return Level.NONE;
        if (VIS_ACL.equals(visibility)) return aclLevel(asLong(table.get("table_id")), userId);
        return Level.READ;
    }

    /** ACL 表：一次查询同时命中"直接授权给本人"和"授权给本人角色" */
    private Level aclLevel(Long tableId, Long userId) {
        if (tableId == null) return Level.NONE;
        List<Long> roleIds = permissionGuard.effectiveRoleIds(userId);
        StringBuilder sql = new StringBuilder(
                "SELECT MAX(can_write) AS w, MAX(can_read) AS r FROM sheet_table_acl " +
                        "WHERE table_id = ? AND ((subject_type = 'USER' AND subject_id = ?)");
        List<Object> args = new ArrayList<>();
        args.add(tableId);
        args.add(userId);
        if (roleIds != null && !roleIds.isEmpty()) {
            sql.append(" OR (subject_type = 'ROLE' AND subject_id IN (")
                    .append(String.join(",", roleIds.stream().map(ignored -> "?").toList()))
                    .append("))");
            args.addAll(roleIds);
        }
        sql.append(")");
        Map<String, Object> row = jdbcTemplate.queryForMap(sql.toString(), args.toArray());
        long write = asLong(row.get("w")) == null ? 0 : asLong(row.get("w"));
        long read = asLong(row.get("r")) == null ? 0 : asLong(row.get("r"));
        if (write > 0) return Level.WRITE;
        if (read > 0) return Level.READ;
        return Level.NONE;
    }

    public void requireRead(Map<String, Object> table, Long userId, List<String> permCodes) {
        if (level(table, userId, permCodes) == Level.NONE) {
            throw new BusinessException("无权查看该表：" + label(table));
        }
    }

    /**
     * 能不能写数据（改单元格 / 提交表单 / 跑 AI 字段）。
     *
     * <p>ORG 表额外要求全局写权限码：可见性只回答"能不能看"，不回答"能不能改"。</p>
     */
    public boolean canWrite(Map<String, Object> table, Long userId, List<String> permCodes) {
        Level lv = level(table, userId, permCodes);
        if (lv == Level.WRITE || lv == Level.MANAGE) return true;
        if (lv == Level.READ && VIS_ORG.equals(str(table.get("visibility"), VIS_ORG))) {
            return permCodes != null && permCodes.contains(PERM_RECORD_WRITE);
        }
        return false;
    }

    /** 写数据 / 提交表单：不满足时给出"为什么不行"，别让人对着 403 猜 */
    public void requireWrite(Map<String, Object> table, Long userId, List<String> permCodes) {
        if (canWrite(table, userId, permCodes)) return;
        Level lv = level(table, userId, permCodes);
        if (lv == Level.NONE) throw new BusinessException("无权访问该表：" + label(table));
        if (lv == Level.READ && VIS_ORG.equals(str(table.get("visibility"), VIS_ORG))) {
            throw new BusinessException("权限不足：" + PERM_RECORD_WRITE + "（无法编辑该表数据）");
        }
        throw new BusinessException("你对这张表只有查看权限，不能修改数据：" + label(table));
    }

    /** 改表结构 / 改名 / 改可见性 / 授权 / 删除：只有 owner 与全局管理员 */
    public void requireManage(Map<String, Object> table, Long userId, List<String> permCodes) {
        if (level(table, userId, permCodes) != Level.MANAGE) {
            throw new BusinessException("只有建表人或表管理员才能管理这张表：" + label(table));
        }
    }

    public boolean isOwner(Map<String, Object> table, Long userId) {
        Long ownerId = asLong(table.get("owner_id"));
        return ownerId != null && ownerId.equals(userId);
    }

    public boolean isGlobalAdmin(List<String> permCodes) {
        return permCodes != null && permCodes.contains(PERM_TABLE_MANAGE);
    }

    /**
     * 过滤出当前用户能看的表。
     *
     * <p>对 ORG 表零查询开销；只有 ACL 表才回表查授权，所以表多了也不会 N 次往返。</p>
     */
    public List<Map<String, Object>> filterReadable(List<Map<String, Object>> tables, Long userId,
                                                    List<String> permCodes) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> t : tables) {
            if (level(t, userId, permCodes) != Level.NONE) out.add(t);
        }
        return out;
    }

    private String label(Map<String, Object> table) {
        String name = str(table.get("table_name"), null);
        String code = str(table.get("table_code"), null);
        if (name != null && !name.isBlank()) return name;
        return code == null ? "未知表" : code;
    }

    private static Long asLong(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.longValue();
        try {
            return Long.valueOf(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String str(Object o, String fallback) {
        return o == null ? fallback : String.valueOf(o);
    }
}
