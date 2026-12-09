package com.oacloud.ai.rag;

import com.alibaba.fastjson2.JSON;

import java.util.List;

/**
 * 向量计算公共方法。
 *
 * <p>知识库问答与全站搜索都要算余弦相似度，两处各写一份容易出现「同一对向量在
 * 两个页面得分不同」的问题，因此统一收在这里。方法全部无状态，仅做数值处理。</p>
 */
public final class VectorMath {

    /** 纯静态工具类，禁止实例化。 */
    private VectorMath() { }

    /**
     * 余弦相似度：只看方向不看长度，天然规避「长文档得分虚高」。
     * 两向量维度不一致时按较短的截断计算（不同 embedding 模型混存时会遇到），任一侧为零向量返回 0。
     */
    public static double cosine(List<Double> left, List<Double> right) {
        // 任一向量缺失或没有数字，相似度为 0
        if (left == null || right == null || left.isEmpty() || right.isEmpty()) return 0;
        // 两个向量长度不同时，只比到较短的那个
        int size = Math.min(left.size(), right.size());
        // dot 是对应位相乘再相加；normLeft、normRight 是各自平方和，用来算向量长度
        double dot = 0, normLeft = 0, normRight = 0;
        for (int index = 0; index < size; index++) { // index 是第几位数字，从头到尾逐位相乘
            double x = left.get(index), y = right.get(index); // 取两个向量同一位置上的数
            dot += x * y; // 累加点积（对应位相乘再相加）
            normLeft += x * x; // 累加左边向量的平方和
            normRight += y * y; // 累加右边向量的平方和
        }
        // 有一边全是 0 时不能做除法
        if (normLeft == 0 || normRight == 0) return 0;
        // 余弦相似度 = 点积 / （两个向量长度相乘），结果越接近 1 越相似
        return dot / (Math.sqrt(normLeft) * Math.sqrt(normRight));
    }

    /**
     * 反序列化库里存的向量（JSON 数组文本）。
     * 格式损坏返回 null，调用方应跳过该条而不是让整次检索失败。
     */
    public static List<Double> parse(Object raw) {
        // instanceof 同时判断类型并取出字符串；不是字符串或是空白就无法解析
        if (!(raw instanceof String value) || value.isBlank()) return null;
        try { // 解析失败会抛异常，所以整段包在 try 里
            // parseArray 的两个参数：JSON 数组文本，以及数组里每个元素要转成的类型
            return JSON.parseArray(value, Double.class);
        } catch (Exception ignored) { // ignored 表示这个异常对象不参与处理
            // 文本不是合法 JSON 时返回 null，让调用方跳过这一条
            return null;
        }
    }
}
