package com.oacloud.ai.rag;

import com.alibaba.fastjson2.JSON;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 文本向量化（Embedding）。
 *
 * <p><b>关键约束：对话模型不提供 Embedding 接口。</b>
 * 因此向量化必须单独配置一个 OpenAI 兼容的 embedding 服务
 * （OpenAI text-embedding-3-small、智谱 embedding-3、通义 text-embedding-v3、本地 Ollama 等）。</p>
 *
 * <p>未配置时 {@link #available()} 返回 false，调用方自动降级为关键词检索，
 * 保证知识库问答在没有 embedding 服务时依然可用（效果弱于向量检索）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmbeddingService {

    /** 直接读 aoa_system_setting 的 AI 分组，取 embedding 的地址/密钥/模型名 */
    private final JdbcTemplate jdbcTemplate;

    /** 是否已配置 embedding 服务：地址、密钥、模型名三者齐全才算可用。 */
    public boolean available() {
        EmbeddingConfig config = config(); // 先从数据库读出三项配置
        return !config.baseUrl().isBlank() && !config.apiKey().isBlank() && !config.model().isBlank(); // 三项都非空才认为可用；isBlank 连纯空格也算空
    }

    /**
     * 文本向量化；返回 null 表示未配置或调用失败（调用方应降级）。
     * 之所以"失败返回 null 而不是抛异常"，是为了让知识库在没有 embedding 服务时
     * 自动退回关键词检索，而不是整个问答功能报错。
     */
    public List<Double> embed(String text) {
        if (text == null || text.isBlank()) return null; // 空文本没有向量可算
        if (!available()) return null; // 没配 embedding 服务就直接返回 null，让调用方走关键词检索
        EmbeddingConfig config = config(); // 取地址、密钥、模型名
        try { // 网络异常、服务端 5xx 都在这里兜住，转成 null 降级
            Map<String, Object> body = new LinkedHashMap<>(); // 请求体用有序 Map 拼，方便排查时看日志
            body.put("model", config.model()); // 键 model：用哪个向量模型
            // 多数 embedding 接口对输入长度有上限，超过 8000 字符直接截断，避免请求被拒
            body.put("input", text.length() > 8000 ? text.substring(0, 8000) : text); // 键 input：要向量化的文本，太长就截断

            // 每次请求单独建连接工厂：向量化是低频调用，不必复用连接池
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
            // 连接超时 20 秒：向量服务一般在本网段，连不上就别耗着
            factory.setConnectTimeout(Duration.ofSeconds(20));
            // 读超时 60 秒：首次加载模型时服务端会慢，给足时间但不无限等
            factory.setReadTimeout(Duration.ofSeconds(60));

            // 直接走 OpenAI 兼容的 /embeddings 协议，换服务商只需改配置不用改代码
            Map<?, ?> response = RestClient.builder()
                    .requestFactory(factory)      // 用上面配好超时的工厂
                    .build()                      // 链式构造 RestClient
                    .post()                       // 向量化是 POST
                    .uri(config.baseUrl() + "/embeddings")              // 地址取配置里的 baseUrl 再拼 /embeddings
                    .header("Authorization", "Bearer " + config.apiKey())  // 密钥放 Authorization 头
                    .contentType(MediaType.APPLICATION_JSON)            // 请求体是 JSON
                    .body(body)                                         // {model, input} 两个键
                    .retrieve()                                         // 发请求，4xx/5xx 会抛异常
                    .body(Map.class);                                   // 响应体直接映射成 Map，取 data[0].embedding
            return extractVector(response); // 从响应里抠出向量数组
        } catch (Exception exception) { // exception 是捕获到的异常对象，下面记日志用
            log.warn("文本向量化失败，将降级为关键词检索", exception);
            return null; // 返回 null 让上层降级，不把异常抛给用户
        }
    }

    /** 读取当前 embedding 配置（来自 aoa_system_setting 表，组别为 AI）。 */
    public EmbeddingConfig config() {
        Map<String, String> settings = settings(); // 一次性读出 AI 组所有配置
        return new EmbeddingConfig(
                value(settings, "ai.rag.embeddingBaseUrl"), // 第 1 个字段：接口地址
                value(settings, "ai.rag.embeddingApiKey"), // 第 2 个字段：密钥
                value(settings, "ai.rag.embeddingModel")); // 第 3 个字段：模型名
    }

    /**
     * 从接口响应里抠出向量数组。
     * OpenAI 兼容格式是 {"data":[{"embedding":[...]}]}，这里逐层做类型校验，
     * 任何一层不符合预期就返回 null 交给上层降级，避免结构异常导致 NPE。
     */
    @SuppressWarnings("unchecked")
    private List<Double> extractVector(Map<?, ?> response) {
        // 响应顶层 data 是数组，正常只有一条（一次只向量化一段文本）；空数组视为失败
        Object data = response == null ? null : response.get("data");
        if (!(data instanceof List<?> list) || list.isEmpty()) return null; // instanceof 同时判断类型并取出变量 list；不是数组或空数组就失败
        Object first = list.get(0); // 取第一条结果
        if (!(first instanceof Map<?, ?> item)) return null; // 每条结果应该是个对象（Map），不是就失败
        Object vector = item.get("embedding"); // 键 embedding 就是向量数组
        if (!(vector instanceof List<?> values) || values.isEmpty()) return null; // 向量必须是非空数组，否则失败
        // fastjson 先转 JSON 再按 Double 解析，避免服务端返回整数时类型转换异常
        return JSON.parseArray(JSON.toJSONString(values), Double.class); // 第二个参数是数组元素类型：每个数都转成 Double
    }

    /** 一次性把 AI 组的所有配置读成 Map，避免每个配置项都查一次库。 */
    private Map<String, String> settings() {
        // 只查 AI 组：setting_key 是配置项名（如 ai.rag.embeddingModel），setting_value 是它的值
        return jdbcTemplate.query(
                "SELECT setting_key, setting_value FROM aoa_system_setting WHERE setting_group = 'AI'",
                rs -> { // rs 是结果集游标，由框架传进来
                    Map<String, String> values = new LinkedHashMap<>(); // 用有序 Map 收集配置项
                    while (rs.next()) values.put(rs.getString(1), rs.getString(2)); // getString(1) 是第 1 列（key），getString(2) 是第 2 列（value）
                    return values; // 返回整理好的配置表
                });
    }

    /** 取配置值并去空格，缺省返回空串（配合 available() 的三处 isBlank 判断）。 */
    private String value(Map<String, String> settings, String key) {
        String value = settings.get(key); // 按配置项名取值
        return value == null ? "" : value.trim(); // 没有这一项就给空串，有就去掉首尾空格
    }

    /** embedding 服务的三项配置：接口地址、密钥、模型名。 */
    public record EmbeddingConfig(String baseUrl, String apiKey, String model) { } // record 是只读数据类，圆括号里就是三个字段
}
