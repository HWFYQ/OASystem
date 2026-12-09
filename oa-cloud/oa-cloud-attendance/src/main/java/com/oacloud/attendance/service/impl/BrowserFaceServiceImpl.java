package com.oacloud.attendance.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.oacloud.attendance.entity.UserFace;
import com.oacloud.attendance.mapper.UserFaceMapper;
import com.oacloud.attendance.service.FaceService;
import com.oacloud.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

/**
 * 浏览器端提特征的人脸比对实现（第一阶段方案）
 *
 * <p>流程：浏览器用人脸模型提取出特征向量，把向量连同打卡请求一起发给后端；
 * 这里只负责存特征、算相似度、跟阈值比。好处是零安装零授权，本机 localhost 就能跑。</p>
 *
 * <p>必须说清楚的边界：这一步的相似度是"前端算好送来的"，服务端无法分辨它是不是真的
 * 从摄像头那一帧算出来的。所以此实现只能防"顺手代打卡"，防不住懂技术的人伪造请求。
 * 真要硬性防伪，就把识别挪到服务端（换 ARCSOFT / COMPREFACE 实现），业务代码不用改。</p>
 */
@Service
@RequiredArgsConstructor
public class BrowserFaceServiceImpl implements FaceService {

    /** face-api.js 风格的特征维度 */
    private static final int FEATURE_DIM = 128;
    private static final String PROVIDER = "BROWSER";
    private static final String ALGORITHM = "FACEAPI-128F";

    private final UserFaceMapper userFaceMapper;

    @Override
    public String provider() {
        return PROVIDER;
    }

    @Override
    public String algorithm() {
        return ALGORITHM;
    }

    @Override
    public FaceStatus status(Long userId) {
        UserFace face = select(userId);
        if (face == null || face.getFaceFeature() == null) {
            return new FaceStatus(false, null, null, null);
        }
        return new FaceStatus(true, face.getProvider(), face.getAlgorithm(), face.getCreateTime());
    }

    @Override
    public void enroll(Long userId, FaceSample sample, Long operatorId) {
        if (sample == null || !sample.hasDescriptor()) {
            throw new BusinessException("未获取到人脸特征，请正对摄像头重新录入");
        }
        float[] feature = extractFeature(sample);

        UserFace face = selectAny(userId);
        LocalDateTime now = LocalDateTime.now();
        boolean exists = face != null;
        if (!exists) {
            face = new UserFace();
            face.setUserId(userId);
            face.setCreateBy(operatorId != null ? operatorId : userId);
            face.setCreateTime(now);
        }
        face.setFaceFeature(toBytes(feature));
        face.setAlgorithm(ALGORITHM);
        face.setProvider(PROVIDER);
        face.setStatus(1);
        face.setFailCount(0);
        face.setLastFailTime(null);
        face.setUpdateBy(operatorId != null ? operatorId : userId);
        face.setUpdateTime(now);
        // 第一期不落人脸原图，库里只留特征：合规上比存照片安全，底图以后需要再加
        face.setFaceImagePath(null);

        if (exists) {
            userFaceMapper.updateById(face);
        } else {
            userFaceMapper.insert(face);
        }
    }

    @Override
    public void delete(Long userId) {
        LambdaQueryWrapper<UserFace> qw = new LambdaQueryWrapper<>();
        qw.eq(UserFace::getUserId, userId);
        // 物理删除：员工要求删除个人信息时，不能只在业务上"停用"
        userFaceMapper.delete(qw);
    }

    @Override
    public FaceResult compare(Long userId, FaceSample sample, double threshold) {
        UserFace face = select(userId);
        if (face == null || face.getFaceFeature() == null) {
            return new FaceResult(false, null, "未录入人脸底库");
        }
        if (face.getAlgorithm() != null && !ALGORITHM.equals(face.getAlgorithm())) {
            return new FaceResult(false, null, "底库特征是旧算法生成的，请重新录入人脸");
        }
        if (sample == null || !sample.hasDescriptor()) {
            return new FaceResult(false, null, "未获取到人脸特征");
        }
        float[] live = extractFeature(sample);
        float[] stored = toFloats(face.getFaceFeature());
        if (stored.length != live.length) {
            return new FaceResult(false, null, "特征维度不一致，请重新录入人脸");
        }
        double similarity = cosine(stored, live);
        BigDecimal score = BigDecimal.valueOf(similarity).setScale(4, RoundingMode.HALF_UP);
        boolean passed = similarity >= threshold;
        return new FaceResult(passed, score,
                passed ? "人脸校验通过" : "人脸比对不通过（相似度 " + score + "，要求 ≥ " + threshold + "）");
    }

    /**
     * 取"当前有效"的底库：被人事重置(status=0)的行等同不存在，
     * 打卡侧因此会走"未录入"分支，要求员工重新录入。
     */
    private UserFace select(Long userId) {
        LambdaQueryWrapper<UserFace> qw = new LambdaQueryWrapper<>();
        qw.eq(UserFace::getUserId, userId).eq(UserFace::getStatus, 1).last("LIMIT 1");
        return userFaceMapper.selectOne(qw);
    }

    /** 不看状态的取行：录入时复用同一条记录更新，避免撞 user_id 唯一索引 */
    private UserFace selectAny(Long userId) {
        LambdaQueryWrapper<UserFace> qw = new LambdaQueryWrapper<>();
        qw.eq(UserFace::getUserId, userId).last("LIMIT 1");
        return userFaceMapper.selectOne(qw);
    }

    /** 余弦相似度：两边都按 L2 归一化后再点乘，结果落在 [-1,1]，同一个人通常 >0.6 */
    private static double cosine(float[] a, float[] b) {
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        if (na == 0 || nb == 0) {
            return 0;
        }
        return dot / (Math.sqrt(na) * Math.sqrt(nb));
    }

    /** 把入参里的特征统一成 float[]：base64 优先，其次是数字数组 */
    private static float[] extractFeature(FaceSample sample) {
        if (sample.descriptorBase64() != null && !sample.descriptorBase64().isBlank()) {
            try {
                return toFloats(Base64.getDecoder().decode(stripDataUrl(sample.descriptorBase64())));
            } catch (IllegalArgumentException exception) {
                throw new BusinessException("人脸特征格式不正确，请重新录入");
            }
        }
        List<Double> values = sample.descriptor();
        if (values == null || values.isEmpty()) {
            throw new BusinessException("未获取到人脸特征，请正对摄像头重新录入");
        }
        float[] feature = new float[values.size()];
        for (int i = 0; i < values.size(); i++) {
            feature[i] = values.get(i) == null ? 0f : values.get(i).floatValue();
        }
        return checkDim(feature);
    }

    private static float[] checkDim(float[] feature) {
        if (feature.length != FEATURE_DIM) {
            throw new BusinessException("人脸特征维度异常（期望 " + FEATURE_DIM + "，实际 " + feature.length + "）");
        }
        return feature;
    }

    private static String stripDataUrl(String value) {
        String v = value.trim();
        int comma = v.indexOf(',');
        // 容错：前端可能把 data:application/octet-stream;base64,xxx 整个传过来
        return (comma > 0 && v.startsWith("data:")) ? v.substring(comma + 1) : v;
    }

    private static byte[] toBytes(float[] values) {
        ByteBuffer buffer = ByteBuffer.allocate(Float.BYTES * values.length).order(ByteOrder.LITTLE_ENDIAN);
        buffer.asFloatBuffer().put(values);
        return buffer.array();
    }

    private static float[] toFloats(byte[] bytes) {
        FloatBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
        float[] values = new float[buffer.remaining()];
        buffer.get(values);
        return values;
    }
}
