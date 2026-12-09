package com.oacloud.attendance.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 人脸打卡：识别能力抽象层
 *
 * <p>打卡时已经知道是谁（X-User-Id），所以永远走 1:1 比对 —— 比 1:N 搜索更快也更准，
 * 不需要在全员里搜一张脸。</p>
 *
 * <p>抽这一层是为了换识别方案时不动业务代码：
 * 浏览器端提特征（BROWSER）、本地 SDK（ARCSOFT）、自托管服务（COMPREFACE）
 * 都实现这个接口，AttendServiceImpl 只认接口。切换时数据库和前端流程都不用改，
 * 唯一要注意的是换算法后 aoa_user_face.algorithm 变了，旧特征失效需要员工重新录入。</p>
 */
public interface FaceService {

    /** 方案标识，落 aoa_user_face.provider */
    String provider();

    /**
     * 特征算法标识（含版本），落 aoa_user_face.algorithm。
     * 改这个值意味着旧特征全部作废，员工需要重新录入。
     */
    String algorithm();

    /** 查询某人的底库状态 */
    FaceStatus status(Long userId);

    /** 录入或更新底库特征 */
    void enroll(Long userId, FaceSample sample, Long operatorId);

    /** 删除底库：员工要求删除个人信息时必须能删干净 */
    void delete(Long userId);

    /**
     * 1:1 比对
     *
     * @param threshold 当次生效的相似度阈值，由调用方按管理员配置解析后传入
     * @return similarity 为 null 表示压根没比上（未录入 / 前端没给特征 / 算法对不上），
     *         这种情况走"未录入"或"取不到画面"的处理分支，不算"比对失败"
     */
    FaceResult compare(Long userId, FaceSample sample, double threshold);

    /**
     * 一次人脸校验的输入。
     *
     * <p>两种给法：descriptorBase64（Float32Array 的原始字节做 Base64，体积小、精度无损），
     * 或 descriptor（普通数字数组，方便调试和第三方接入）。两种都给时以 base64 为准。</p>
     */
    record FaceSample(String imageBase64,
                      String descriptorBase64,
                      List<Double> descriptor,
                      BigDecimal quality,
                      Boolean liveness,
                      String nonce) {

        /** 是否带了可用于比对的特征 */
        public boolean hasDescriptor() {
            return (descriptorBase64 != null && !descriptorBase64.isBlank())
                    || (descriptor != null && !descriptor.isEmpty());
        }
    }

    /**
     * 从前端入参构造 FaceSample：descriptorBase64 优先于 descriptor。
     * 打卡接口和录入接口收到的参数结构一致，统一在这里解析，省得两处各写一遍。
     */
    static FaceSample fromMap(Map<String, Object> params) {
        if (params == null) {
            return new FaceSample(null, null, null, null, null, null);
        }
        return new FaceSample(
                str(params.get("imageBase64")),
                str(params.get("descriptorBase64")),
                toDoubleList(params.get("descriptor")),
                decimal(params.get("quality")),
                params.get("liveness") == null ? null : Boolean.valueOf(params.get("liveness").toString()),
                str(params.get("nonce")));
    }

    private static String str(Object value) {
        return value == null ? null : value.toString();
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(value.toString().trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static List<Double> toDoubleList(Object value) {
        if (!(value instanceof List<?> list) || list.isEmpty()) {
            return null;
        }
        return list.stream()
                .map(item -> item == null ? 0d : Double.valueOf(item.toString()))
                .toList();
    }

    /** 底库状态 */
    record FaceStatus(boolean enrolled, String provider, String algorithm, LocalDateTime enrolledAt) {}

    /** 比对结论 */
    record FaceResult(boolean verified, BigDecimal similarity, String message) {}
}
