package com.oacloud.screen.support;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 大屏聚合结果的本地 TTL 缓存。
 *
 * <p>为什么不直接用 Redis：项目里 Redis 目前「仅引入依赖未实际使用」，单机开发环境很可能没起
 * Redis 服务。大屏只是只读统计快照，用进程内缓存既能挡掉重复扫表、又不引入任何外部依赖；
 * 集群部署时把这里换成 RedisTemplate 即可（接口保持一样）。</p>
 */
@Component
public class ScreenCache {

    /** 缓存有效期（毫秒），配置项 oa.screen.cache-seconds，默认 30 秒 */
    private final long ttlMillis;
    /** 进程内缓存存储（ConcurrentHashMap 保证并发安全） */
    private final Map<String, Entry> store = new ConcurrentHashMap<>();

    /**
     * @param cacheSeconds 缓存秒数（@Value 注入配置项，缺省 30 秒；配置 0 即禁用缓存）
     */
    public ScreenCache(@Value("${oa.screen.cache-seconds:30}") long cacheSeconds) {
        this.ttlMillis = Math.max(0, cacheSeconds) * 1000L;
    }

    /** 缓存未命中（或已过期）时执行 loader 并写回。ttl 配 0 表示禁用缓存。 */
    @SuppressWarnings("unchecked")
    public <T> T get(String key, Supplier<T> loader) {
        if (ttlMillis == 0) return loader.get();
        long now = System.currentTimeMillis();
        Entry entry = store.get(key);
        if (entry != null && now - entry.stamp < ttlMillis) {
            return (T) entry.value;
        }
        T value = loader.get();
        store.put(key, new Entry(value, System.currentTimeMillis()));
        return value;
    }

    public void clear() {
        store.clear();
    }

    private record Entry(Object value, long stamp) {
    }
}
