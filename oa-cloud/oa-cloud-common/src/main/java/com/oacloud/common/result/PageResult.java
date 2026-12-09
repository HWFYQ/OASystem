package com.oacloud.common.result;

import java.io.Serializable;
import java.util.List;

/**
 * 分页结果封装 (显式 getter/setter)
 *
 * <p>承载 MyBatis-Plus 分页查询的输出，字段名与前端分页表格组件的预期对齐
 * （records/total/current/size），一般包裹在 {@link R} 的 data 中返回。</p>
 *
 * @param <T> 当前页记录类型
 */
public class PageResult<T> implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 当前页数据 */
    private List<T> records;

    /** 总记录数 */
    private Long total;

    /** 总页数 */
    private Long pages;

    /** 当前页码 */
    private Long current;

    /** 每页大小 */
    private Long size;

    public PageResult() {}

    public PageResult(List<T> records, Long total, Long pages, Long current, Long size) {
        this.records = records;
        this.total = total;
        this.pages = pages;
        this.current = current;
        this.size = size;
    }

    /**
     * 由分页查询结果构造分页对象，总页数自动计算。
     *
     * @param records 当前页数据
     * @param total   总记录数
     * @param current 当前页码（从 1 开始）
     * @param size    每页大小
     */
    public static <T> PageResult<T> of(List<T> records, Long total, Long current, Long size) {
        // 计算总页数：能整除则直接相除，否则向上取整（+1）；total/size 为空或 size=0 时记 0
        Long pages = (total == null || size == null || size == 0) ? 0L
                : (total % size == 0 ? total / size : total / size + 1);
        return new PageResult<>(records, total, pages, current, size);
    }

    public List<T> getRecords() { return records; }
    public void setRecords(List<T> records) { this.records = records; }
    public Long getTotal() { return total; }
    public void setTotal(Long total) { this.total = total; }
    public Long getPages() { return pages; }
    public void setPages(Long pages) { this.pages = pages; }
    public Long getCurrent() { return current; }
    public void setCurrent(Long current) { this.current = current; }
    public Long getSize() { return size; }
    public void setSize(Long size) { this.size = size; }
}
