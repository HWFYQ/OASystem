package com.oacloud.attendance.service.impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.api.notice.NoticeClient;
import com.oacloud.attendance.entity.Attend;
import com.oacloud.attendance.entity.AttendanceSetting;
import com.oacloud.attendance.entity.AttendanceVerify;
import com.oacloud.attendance.dto.AttendanceAdminOverview;
import com.oacloud.attendance.mapper.AttendMapper;
import com.oacloud.attendance.mapper.AttendanceSettingMapper;
import com.oacloud.attendance.mapper.AttendanceVerifyMapper;
import com.oacloud.attendance.service.AttendService;
import com.oacloud.attendance.service.FaceService;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.Timestamp;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 考勤打卡服务实现 - 精简表 aoa_attends
 * 关键逻辑：
 *  - 每天一条记录，am_time(上班) / pm_time(下班)
 *  - 上下班时间由 aoa_attendance_setting 配置
 *  - 上班、下班分别保存状态，避免两次打卡共用一个状态
 *  - 缺卡(当日未打卡) → status_key=13
 *  - 正常 → status_key=10
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AttendServiceImpl implements AttendService {

    private final AttendMapper attendMapper;
    private final AttendanceSettingMapper attendanceSettingMapper;
    private final PermissionGuard permissionGuard;
    private final JdbcTemplate jdbcTemplate;
    private final NoticeClient noticeClient;
    private final AttendanceVerifyMapper verifyMapper;
    private final FaceService faceService;

    /* ===== 打卡位置校验 =====
     * 正式配置由管理员在后台「考勤管理 → 打卡位置」维护，落库 aoa_attendance_setting；
     * 库里从未配过时回退到 application.yml 的 attendance.location.*，保证升级前后行为一致。 */
    @Value("${attendance.location.enabled:true}")
    private boolean fallbackLocationEnabled;
    @Value("${attendance.location.name:公司}")
    private String fallbackLocationName;
    /** 公司中心点经度（WGS-84） */
    @Value("${attendance.location.longitude:0}")
    private double fallbackLongitude;
    /** 公司中心点纬度（WGS-84） */
    @Value("${attendance.location.latitude:0}")
    private double fallbackLatitude;
    /** 允许打卡的半径（米） */
    @Value("${attendance.location.radius-meters:500}")
    private int fallbackRadiusMeters;
    /** 拿不到定位或精度不足时是否拒绝打卡：false=放行但标记为未校验 */
    @Value("${attendance.location.block-when-unavailable:false}")
    private boolean fallbackBlockWhenUnavailable;

    /* ===== 人脸打卡校验 =====
     * 与定位同套路：管理员在后台「考勤管理」维护，落库 aoa_attendance_setting，
     * 管理员从未配过时才回退到 application.yml 的 attendance.face.*。 */
    @Value("${attendance.face.enabled:false}")
    private boolean fallbackFaceEnabled;
    @Value("${attendance.face.provider:BROWSER}")
    private String fallbackFaceProvider;
    /** 相似度阈值：大于等于该值判定为同一个人 */
    @Value("${attendance.face.threshold:0.60}")
    private double fallbackFaceThreshold;
    /** 是否要求活体检测（眨眼等）通过 */
    @Value("${attendance.face.liveness-enabled:true}")
    private boolean fallbackFaceLivenessEnabled;
    /** 员工没录过人脸时：false=放行并在备注里提示，true=拒绝打卡 */
    @Value("${attendance.face.require-enroll:false}")
    private boolean fallbackFaceRequireEnroll;
    /** 人脸不通过或取不到画面时：true=拒绝打卡 */
    @Value("${attendance.face.block-when-failed:true}")
    private boolean fallbackFaceBlockWhenFailed;
    /** 核验单挂起超过 N 天仍未核验视为超期（只提醒催办，不自动放行也不自动判定不通过） */
    @Value("${attendance.verify.overdue-days:7}")
    private int verifyOverdueDays;

    /** 上班类型（字典 attend_type：8=上班考勤） */
    private static final int TYPE_ON_DUTY = 8;
    /** 下班类型（字典 attend_type：9=下班考勤） */
    private static final int TYPE_OFF_DUTY = 9;
    /** 状态：正常 */
    private static final int STATUS_NORMAL = 10;
    /** 状态：迟到 */
    private static final int STATUS_LATE = 11;
    /** 状态：早退 */
    private static final int STATUS_EARLY_LEAVE = 12;
    /** 状态：缺卡 */
    private static final int STATUS_MISSING = 13;
    /** 状态：旷工（工作日上下班均未打卡） */
    private static final int STATUS_ABSENT = 14;
    /** 状态：请假（审批通过后当天无打卡时写入） */
    private static final int STATUS_LEAVE = 15;

    /** 旷工预警默认阈值（天） */
    private static final int DEFAULT_ABSENT_THRESHOLD_DAYS = 3;
    /** 旷工预警统计窗口（天） */
    private static final int ABSENT_WINDOW_DAYS = 30;
    /** 接收旷工预警的角色编码：人事专员 */
    private static final String HR_SPECIALIST_ROLE = "HR_SPECIALIST";
    /** 系统预警通知使用的通知类型：404 紧急通知 */
    private static final long WARNING_NOTICE_TYPE = 404L;
    /** 通知状态：41 已发布 */
    private static final long NOTICE_STATUS_PUBLISHED = 41L;

    private static final long SETTING_ID = 1L;
    private static final String DEFAULT_WORK_START_TIME = "09:00";
    private static final String DEFAULT_WORK_END_TIME = "18:00";
    private static final String DEFAULT_RULE_NAME = "标准工作制";
    private static final String DEFAULT_WORK_DAYS = "1,2,3,4,5";
    private static final String DEFAULT_CHECK_IN_START_TIME = "07:00";
    private static final String DEFAULT_CHECK_IN_END_TIME = "09:00";
    private static final String DEFAULT_CHECK_OUT_START_TIME = "18:00";
    private static final String DEFAULT_CHECK_OUT_END_TIME = "20:00";
    private static final int MAX_GRACE_MINUTES = 120;
    /** 打卡半径的取值范围与默认值（米）：上限放宽到 100 公里，方便按"全市/全省可打卡"配置 */
    private static final int MIN_LOCATION_RADIUS_METERS = 50;
    private static final int MAX_LOCATION_RADIUS_METERS = 100000;
    private static final int DEFAULT_LOCATION_RADIUS_METERS = 800;
    /** 打卡中心点未配置时的兜底名称 */
    private static final String DEFAULT_LOCATION_NAME = "公司";
    /** 人脸相似度阈值的取值范围与兜底值：放开上下限之外时按兜底值走，避免误配导致全员打不上卡 */
    private static final double MIN_FACE_THRESHOLD = 0.30;
    private static final double MAX_FACE_THRESHOLD = 0.95;
    private static final double DEFAULT_FACE_THRESHOLD = 0.60;
    private static final String DEFAULT_FACE_PROVIDER = "BROWSER";
    /** 当前真正写好了实现的方案；加入新实现（如 ARCSOFT）后把它加到这里就能在后台选 */
    private static final Set<String> SUPPORTED_FACE_PROVIDERS = Set.of("BROWSER");
    /** 打卡现场图默认保留天数 */
    private static final int DEFAULT_FACE_RETENTION_DAYS = 90;
    private static final List<Integer> OVERVIEW_RANGES = List.of(7, 14, 30);
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter TIMESTAMP_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> attend(Map<String, Object> params) {
        Long userId = params.get("userId") != null ? Long.valueOf(params.get("userId").toString()) : null;
        if (userId == null) {
            throw new BusinessException("用户ID不能为空");
        }

        ZonedDateTime now = ZonedDateTime.now(BUSINESS_ZONE);
        int hour = now.getHour();
        Integer typeKey = params.get("typeId") != null
                ? Integer.valueOf(params.get("typeId").toString())
                : (hour < 12 ? TYPE_ON_DUTY : TYPE_OFF_DUTY);
        if (typeKey != TYPE_ON_DUTY && typeKey != TYPE_OFF_DUTY) {
            throw new BusinessException("打卡类型无效");
        }

        AttendanceSetting setting = getAttendanceSetting();
        if (!Objects.equals(setting.getEnabled(), 1)) {
            throw new BusinessException("考勤规则当前已停用，暂不可打卡");
        }
        if (!parseWorkDays(setting.getWorkDays()).contains(now.getDayOfWeek().getValue())) {
            throw new BusinessException("今天不是规则设定的工作日，无需打卡");
        }
        String workStartTime = setting.getWorkStartTime();
        String workEndTime = setting.getWorkEndTime();
        LocalTime lateThreshold = LocalTime.parse(workStartTime, TIME_FORMATTER)
                .plusMinutes(defaultInteger(setting.getLateGraceMinutes(), 0));
        LocalTime earlyLeaveThreshold = LocalTime.parse(workEndTime, TIME_FORMATTER)
                .minusMinutes(defaultInteger(setting.getEarlyLeaveGraceMinutes(), 0));

        // 可打卡时间只限制"最早时间"：到点后才能打卡；
        // 过了窗口结束时间不再拒绝打卡，照常记录并交给迟到/早退规则判定（超时只能走补卡反而不合理）
        LocalTime currentTime = now.toLocalTime();
        LocalTime checkInStart = LocalTime.parse(setting.getCheckInStartTime(), TIME_FORMATTER);
        LocalTime checkOutStart = LocalTime.parse(setting.getCheckOutStartTime(), TIME_FORMATTER);
        if (typeKey == TYPE_ON_DUTY) {
            if (currentTime.isBefore(checkInStart)) {
                throw new BusinessException("上班打卡尚未开始，请在 " + setting.getCheckInStartTime() + " 后再试");
            }
        } else {
            if (currentTime.isBefore(checkOutStart)) {
                throw new BusinessException("下班打卡尚未开始，请在 " + setting.getCheckOutStartTime() + " 后再试");
            }
        }

        LocalDate today = now.toLocalDate();
        String punchType = typeKey == TYPE_ON_DUTY ? AttendanceVerify.PUNCH_AM : AttendanceVerify.PUNCH_PM;

        // 人脸校验排在位置校验前面：先确认是本人，再判断人在不在打卡范围内
        FaceConfig faceConfig = resolveFaceConfig(setting);
        FaceCheck face = verifyFace(userId, params, faceConfig, today, punchType);

        // 位置校验：超出公司半径直接拒绝；拿不到定位按配置决定放行还是拒绝
        LocationConfig locationConfig = resolveLocationConfig(setting);
        LocationCheck location = verifyLocation(params, locationConfig);

        // 查询当天是否已有记录（aoa_attends 每天一条）
        LambdaQueryWrapper<Attend> qw = new LambdaQueryWrapper<>();
        qw.eq(Attend::getUserId, userId).eq(Attend::getAttendDate, today);
        Attend exist = attendMapper.selectOne(qw);

        String hmNow = now.toLocalTime().format(TIME_FORMATTER);
        String timestampNow = now.toLocalDateTime().format(TIMESTAMP_FORMATTER);
        boolean isRepeat = false;

        if (exist == null) {
            // 新建当天的考勤记录
            exist = new Attend();
            exist.setUserId(userId);
            exist.setAttendDate(today);
            exist.setMonthOfyear(today.format(DateTimeFormatter.ofPattern("yyyy-MM")));
            exist.setWeekOfday(getWeekOfDayCn());
            exist.setAttendHmtime(hmNow);
            fillFromParams(exist, params);
            appendRemark(exist, location.note());
            appendRemark(exist, face.note());
            applyFaceResult(exist, typeKey, face);

            if (typeKey == TYPE_ON_DUTY) {
                exist.setAmTime(timestampNow);
                exist.setAmStatusKey(now.toLocalTime().isAfter(lateThreshold) ? STATUS_LATE : STATUS_NORMAL);
                exist.setTypeKey(TYPE_ON_DUTY);
            } else {
                exist.setPmTime(timestampNow);
                exist.setPmStatusKey(now.toLocalTime().isBefore(earlyLeaveThreshold) ? STATUS_EARLY_LEAVE : STATUS_NORMAL);
                exist.setTypeKey(TYPE_OFF_DUTY);
            }
            recomputeOverallStatus(exist);
            attendMapper.insert(exist);
        } else {
            // 更新当天记录
            fillFromParams(exist, params);
            appendRemark(exist, location.note());
            appendRemark(exist, face.note());
            applyFaceResult(exist, typeKey, face);
            exist.setAttendHmtime(hmNow);
            if (typeKey == TYPE_ON_DUTY) {
                if (exist.getAmTime() != null && !exist.getAmTime().isEmpty()) {
                    isRepeat = true;
                } else {
                    exist.setAmTime(timestampNow);
                    exist.setAmStatusKey(now.toLocalTime().isAfter(lateThreshold) ? STATUS_LATE : STATUS_NORMAL);
                    recomputeOverallStatus(exist);
                    exist.setTypeKey(TYPE_ON_DUTY);
                    attendMapper.updateById(exist);
                }
            } else {
                // 当天已经打过上班卡时，下班打卡不能早于上班打卡时间，避免出现"下班比上班还早"的记录
                LocalTime amPunched = parseTimestampTime(exist.getAmTime());
                if (amPunched != null && currentTime.isBefore(amPunched)) {
                    throw new BusinessException("下班打卡不能早于今天的上班打卡时间（" + timeOnly(exist.getAmTime()) + "）");
                }
                if (exist.getPmTime() != null && !exist.getPmTime().isEmpty()) {
                    isRepeat = true;
                } else {
                    exist.setPmTime(timestampNow);
                    exist.setPmStatusKey(now.toLocalTime().isBefore(earlyLeaveThreshold) ? STATUS_EARLY_LEAVE : STATUS_NORMAL);
                    recomputeOverallStatus(exist);
                    exist.setTypeKey(TYPE_OFF_DUTY);
                    attendMapper.updateById(exist);
                }
            }
        }

        // 定位未校验的打卡交给人事专员核验，同一条打卡只建一次单
        if (!isRepeat) {
            createVerifyTaskIfNeeded(exist, location, locationConfig, punchType);
        }

        // 保持返回字段名与旧接口一致
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("attendsId", exist.getAttendsId());
        result.put("typeId", exist.getTypeKey() != null ? exist.getTypeKey().longValue() : (long) typeKey);
        result.put("typeName", typeKey == TYPE_ON_DUTY ? "上班打卡" : "下班打卡");
        Integer punchStatus = typeKey == TYPE_ON_DUTY ? exist.getAmStatusKey() : exist.getPmStatusKey();
        result.put("statusId", punchStatus != null ? punchStatus.longValue() : (long) STATUS_NORMAL);
        result.put("statusName", statusName(punchStatus));
        result.put("attendsTime", timestampNow);
        result.put("attendHmtime", exist.getAttendHmtime());
        result.put("weekOfday", exist.getWeekOfday());
        result.put("attendsIp", exist.getIp());
        result.put("repeat", isRepeat);
        // 位置校验结论回给前端，打卡后能直接看到距离与是否校验过
        result.put("locationEnabled", locationConfig.enabled());
        result.put("locationName", locationConfig.name());
        result.put("locationRadiusMeters", locationConfig.radiusMeters());
        result.put("locationVerified", location.verified());
        result.put("locationNote", location.note());
        // 人脸校验结论回给前端，打卡后能直接看到相似度与是否校验过
        result.put("faceEnabled", faceConfig.enabled());
        result.put("faceVerified", face.verified());
        if (face.similarity() != null) {
            result.put("faceSimilarity", face.similarity());
        }
        result.put("faceNote", face.note());
        if (location.distanceMeters() != null) {
            result.put("distanceMeters", (long) Math.round(location.distanceMeters()));
        }
        if (isRepeat) {
            result.put("message", "今日" + (typeKey == TYPE_ON_DUTY ? "上班" : "下班") + "已打卡，不可重复打卡");
        }
        return result;
    }

    /** 保留旧 status_key 作为当天汇总状态，明细展示使用两个独立状态字段。 */
    private void recomputeOverallStatus(Attend attend) {
        if (Objects.equals(attend.getAmStatusKey(), STATUS_LATE)) {
            attend.setStatusKey(STATUS_LATE);
        } else if (Objects.equals(attend.getPmStatusKey(), STATUS_EARLY_LEAVE)) {
            attend.setStatusKey(STATUS_EARLY_LEAVE);
        } else {
            attend.setStatusKey(STATUS_NORMAL);
        }
    }

    private String statusName(Integer sk) {
        if (sk == null) return "正常";
        return switch (sk) {
            case STATUS_NORMAL -> "正常";
            case STATUS_LATE -> "迟到";
            case STATUS_EARLY_LEAVE -> "早退";
            case STATUS_MISSING -> "缺卡";
            case STATUS_ABSENT -> "旷工";
            case STATUS_LEAVE -> "请假";
            default -> "未知";
        };
    }

    private String getWeekOfDayCn() {
        String[] weeks = {"星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六"};
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone(BUSINESS_ZONE));
        return weeks[cal.get(Calendar.DAY_OF_WEEK) - 1];
    }

    private void fillFromParams(Attend a, Map<String, Object> params) {
        if (params.get("attendsIp") != null) a.setIp(params.get("attendsIp").toString());
        else if (a.getIp() == null) a.setIp("127.0.0.1");
        if (params.get("attendsRemark") != null) a.setRemark(params.get("attendsRemark").toString());
        if (params.get("holidayDays") != null) a.setHolidayDays(Double.valueOf(params.get("holidayDays").toString()));
        if (params.get("holidayStart") != null) {
            try {
                long t = Long.parseLong(params.get("holidayStart").toString());
                a.setHolidayStart(new Date(t));
            } catch (Exception ignored) {}
        }
    }

    /** 位置校验结论：verified=确实校验过且在范围内；note 会写进考勤备注，核验单里留档便于追溯 */
    private record LocationCheck(boolean verified, Double distanceMeters, Double accuracy, String note) {}

    /** 一次打卡实际生效的定位配置：来自管理员后台配置，库里没配过时回退 yml */
    private record LocationConfig(boolean enabled, String name, double longitude, double latitude,
                                  int radiusMeters, boolean blockWhenUnavailable) {}

    /** 人脸校验结论：similarity 为 null 表示这次压根没比上（未录入/取不到画面/算法变更），不等于"比对失败" */
    private record FaceCheck(boolean verified, BigDecimal similarity, String note) {}

    /** 一次打卡实际生效的人脸配置：管理员后台优先，缺省回退 yml */
    private record FaceConfig(boolean enabled, String provider, double threshold, boolean livenessEnabled,
                              boolean requireEnroll, boolean blockWhenFailed) {}

    /** 取本次打卡生效的人脸配置：库里没配过时回退 application.yml */
    private FaceConfig resolveFaceConfig(AttendanceSetting setting) {
        boolean enabled = setting.getFaceEnabled() != null
                ? setting.getFaceEnabled() == 1 : fallbackFaceEnabled;
        String provider = StringUtils.hasText(setting.getFaceProvider())
                ? setting.getFaceProvider().trim() : fallbackFaceProvider;
        double threshold = setting.getFaceThreshold() != null
                ? setting.getFaceThreshold().doubleValue() : fallbackFaceThreshold;
        if (threshold < MIN_FACE_THRESHOLD || threshold > MAX_FACE_THRESHOLD) {
            threshold = DEFAULT_FACE_THRESHOLD;
        }
        boolean liveness = setting.getFaceLivenessEnabled() != null
                ? setting.getFaceLivenessEnabled() == 1 : fallbackFaceLivenessEnabled;
        boolean requireEnroll = setting.getFaceRequireEnroll() != null
                ? setting.getFaceRequireEnroll() == 1 : fallbackFaceRequireEnroll;
        boolean block = setting.getFaceBlockWhenFailed() != null
                ? setting.getFaceBlockWhenFailed() == 1 : fallbackFaceBlockWhenFailed;
        return new FaceConfig(enabled, provider, threshold, liveness, requireEnroll, block);
    }

    /**
     * 打卡人脸校验：先活体，再 1:1 比对。
     *
     * <p>跟位置校验不同，人脸没过一律直接拒绝，不走核验单 —— 人脸这条没有"人工复核"的意义，
     * 位置不对才需要人事专员判断（见 createVerifyTaskIfNeeded）。</p>
     *
     * <p>每一步都会写 aoa_attendance_face_log，包括放行时的"未录入"：
     * 事后要能说清楚某次打卡到底是验过了还是没验。</p>
     */
    private FaceCheck verifyFace(Long userId, Map<String, Object> params, FaceConfig config,
                                 LocalDate today, String punchType) {
        if (!config.enabled()) {
            return new FaceCheck(false, null, null);
        }
        FaceService.FaceSample sample = FaceService.fromMap(params);
        long startedAt = System.currentTimeMillis();

        FaceService.FaceStatus enrolled = faceService.status(userId);
        if (!enrolled.enrolled()) {
            String note = "人脸未录入，本次未做人脸校验";
            writeFaceLog(userId, today, punchType, false, null, config, sample, note, elapsed(startedAt), params);
            if (config.requireEnroll()) {
                throw new BusinessException("尚未录入人脸，无法打卡，请先完成人脸录入");
            }
            return new FaceCheck(false, null, note);
        }

        // 活体排在比对前面：先确认镜头前是活人，再谈长得像不像
        if (config.livenessEnabled() && !Boolean.TRUE.equals(sample.liveness())) {
            String note = "未通过活体检测";
            writeFaceLog(userId, today, punchType, false, null, config, sample, note, elapsed(startedAt), params);
            throw new BusinessException("活体检测未通过，请正对摄像头重新打卡");
        }

        FaceService.FaceResult result = faceService.compare(userId, sample, config.threshold());
        if (result.similarity() == null) {
            // 没比上：前端没给特征、维度不对、或算法变了。跟"长得不像"是两回事
            String note = "人脸校验未完成：" + result.message();
            writeFaceLog(userId, today, punchType, false, null, config, sample, note, elapsed(startedAt), params);
            if (config.blockWhenFailed()) {
                throw new BusinessException(note);
            }
            return new FaceCheck(false, null, note);
        }
        boolean verified = result.verified();
        writeFaceLog(userId, today, punchType, verified, result.similarity(), config, sample,
                result.message(), elapsed(startedAt), params);
        if (!verified) {
            if (config.blockWhenFailed()) {
                throw new BusinessException(result.message());
            }
            return new FaceCheck(false, result.similarity(), result.message());
        }
        return new FaceCheck(true, result.similarity(), result.message());
    }

    /** 写人脸校验流水。流水写失败只记日志，不能反过来把打卡卡住 */
    private void writeFaceLog(Long userId, LocalDate today, String punchType, boolean verified,
                              BigDecimal similarity, FaceConfig config, FaceService.FaceSample sample,
                              String message, long elapsedMs, Map<String, Object> params) {
        try {
            jdbcTemplate.update(
                    "INSERT INTO aoa_attendance_face_log(user_id, attend_date, punch_type, verified, similarity, " +
                            "threshold, liveness, quality, provider, elapsed_ms, message, image_path, ip) " +
                            "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    userId, Date.valueOf(today), punchType, verified ? 1 : 0, similarity,
                    BigDecimal.valueOf(config.threshold()).setScale(3, RoundingMode.HALF_UP),
                    sample == null || sample.liveness() == null ? null : (Boolean.TRUE.equals(sample.liveness()) ? 1 : 0),
                    sample == null ? null : sample.quality(),
                    faceService.provider(),
                    (int) Math.min(Integer.MAX_VALUE, elapsedMs),
                    message == null ? null : (message.length() > 200 ? message.substring(0, 200) : message),
                    null,
                    params.get("attendsIp") == null ? null : params.get("attendsIp").toString());
        } catch (Exception exception) {
            log.warn("写人脸校验流水失败，userId={}, date={}, reason={}", userId, today, exception.getMessage());
        }
    }

    private static long elapsed(long startedAt) {
        return System.currentTimeMillis() - startedAt;
    }

    /**
     * 取本次打卡生效的定位配置：管理员后台配置优先，缺省项回退 application.yml。
     */
    private LocationConfig resolveLocationConfig(AttendanceSetting setting) {
        boolean enabled = setting.getLocationEnabled() != null
                ? setting.getLocationEnabled() == 1 : fallbackLocationEnabled;
        String name = StringUtils.hasText(setting.getLocationName())
                ? setting.getLocationName().trim() : (StringUtils.hasText(fallbackLocationName) ? fallbackLocationName : DEFAULT_LOCATION_NAME);
        int radius = setting.getLocationRadiusMeters() != null && setting.getLocationRadiusMeters() >= MIN_LOCATION_RADIUS_METERS
                ? setting.getLocationRadiusMeters() : (fallbackRadiusMeters > 0 ? fallbackRadiusMeters : DEFAULT_LOCATION_RADIUS_METERS);
        boolean block = setting.getLocationBlockWhenUnavailable() != null
                ? setting.getLocationBlockWhenUnavailable() == 1 : fallbackBlockWhenUnavailable;
        // 中心点没配过时退回 yml；yml 也没有就退化成"不校验"，避免因为缺配置导致全员打不了卡
        boolean hasCenter = setting.getLocationLongitude() != null && setting.getLocationLatitude() != null;
        double longitude = hasCenter ? setting.getLocationLongitude() : fallbackLongitude;
        double latitude = hasCenter ? setting.getLocationLatitude() : fallbackLatitude;
        if (!isPlausibleCoordinate(latitude, longitude)) {
            enabled = false;
        }
        return new LocationConfig(enabled, name, longitude, latitude, radius, block);
    }

    /**
     * 打卡位置校验：要求打卡点落在公司坐标半径内。
     *
     * <p>拿不到定位（未授权 / 非 HTTPS 环境 / 超时）或定位精度比半径还粗时，结论不可信，
     * 按 blockWhenUnavailable 决定拒绝还是放行；放行的一律标成"未校验"记进备注。</p>
     */
    private LocationCheck verifyLocation(Map<String, Object> params, LocationConfig config) {
        if (!config.enabled()) {
            return new LocationCheck(false, null, null, null);
        }
        Double lat = toDouble(params.get("latitude"));
        Double lng = toDouble(params.get("longitude"));
        Double accuracy = toDouble(params.get("accuracy"));
        String untrusted = null;
        if (lat == null || lng == null || !isPlausibleCoordinate(lat, lng)) {
            untrusted = "未能获取打卡位置";
        } else if (accuracy != null && accuracy > config.radiusMeters()) {
            // 精度比允许半径还粗，算出来的距离没有参考价值，不能算校验通过
            untrusted = "定位精度不足（±" + (long) Math.round(accuracy) + "米）";
        }
        if (untrusted != null) {
            if (config.blockWhenUnavailable()) {
                throw new BusinessException("打卡位置校验未通过：" + untrusted + "，请开启定位后重试");
            }
            return new LocationCheck(false, null, accuracy, "定位未校验：" + untrusted);
        }
        double distance = haversine(lat, lng, config.latitude(), config.longitude());
        if (distance > config.radiusMeters()) {
            throw new BusinessException("打卡位置不在" + config.name() + "范围内，当前距离约 "
                    + (long) Math.round(distance) + "米（允许 " + config.radiusMeters() + "米）");
        }
        return new LocationCheck(true, distance, accuracy,
                "定位校验通过：距" + config.name() + "约 " + (long) Math.round(distance) + "米");
    }

    /** 两点球面距离（米）：浏览器上报的坐标与公司坐标同为 WGS-84，可直接计算 */
    private static double haversine(double lat1, double lng1, double lat2, double lng2) {
        final double earthRadius = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * earthRadius * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }

    /** 经纬度合法性：越界或 (0,0) 都视为无效定位 */
    private static boolean isPlausibleCoordinate(double lat, double lng) {
        return lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180 && (lat != 0 || lng != 0);
    }

    private Double toDouble(Object value) {
        if (value == null) return null;
        try {
            double v = Double.parseDouble(value.toString().trim());
            return Double.isNaN(v) || Double.isInfinite(v) ? null : v;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** 把位置校验结论追加到备注，管理员在考勤记录里能看到 */
    private static void appendRemark(Attend a, String note) {
        if (note == null || note.isBlank()) return;
        String old = a.getRemark();
        a.setRemark(old == null || old.isBlank() ? note : old + "；" + note);
    }

    /**
     * 把人脸校验结论落到考勤记录：上下班各自单独记，跟 am/pm 状态字段一个思路（一天一条记录）。
     * 人脸功能关着的时候不写任何值，保持历史数据干净。
     */
    private static void applyFaceResult(Attend a, int typeKey, FaceCheck face) {
        if (face == null || (face.similarity() == null && face.note() == null)) return;
        Integer verified = face.verified() ? 1 : 0;
        if (typeKey == TYPE_ON_DUTY) {
            a.setAmFaceVerified(verified);
            a.setAmFaceSimilarity(face.similarity());
        } else {
            a.setPmFaceVerified(verified);
            a.setPmFaceSimilarity(face.similarity());
        }
    }

    @Override
    public PageResult<Map<String, Object>> getAttendPage(Page<Attend> page, Long userId, String attendDate,
                                                         String startDate, String endDate, Integer statusKey) {
        LambdaQueryWrapper<Attend> qw = new LambdaQueryWrapper<>();
        if (userId != null) qw.eq(Attend::getUserId, userId);
        if (attendDate != null && !attendDate.isEmpty()) qw.eq(Attend::getAttendDate, LocalDate.parse(attendDate));
        if (startDate != null && !startDate.isEmpty()) qw.ge(Attend::getAttendDate, LocalDate.parse(startDate));
        if (endDate != null && !endDate.isEmpty()) qw.le(Attend::getAttendDate, LocalDate.parse(endDate));
        if (statusKey != null) qw.eq(Attend::getStatusKey, statusKey);
        qw.orderByDesc(Attend::getAttendDate);

        Page<Attend> p = attendMapper.selectPage(page, qw);
        List<Map<String, Object>> records = new ArrayList<>();
        for (Attend a : p.getRecords()) {
            Map<String, Object> m = new LinkedHashMap<>(JSON.parseObject(JSON.toJSONString(a), Map.class));
            // 兼容旧字段
            m.put("attends_user_id", a.getUserId());
            m.put("attendsIp", a.getIp());
            m.put("attendsRemark", a.getRemark());
            m.put("attendsTime", a.getAttendDate() != null ? a.getAttendDate().toString() : null);
            m.put("statusId", a.getStatusKey() != null ? a.getStatusKey().longValue() : null);
            m.put("typeId", a.getTypeKey() != null ? a.getTypeKey().longValue() : null);
            m.put("user_name", null); // 关联字段留给前端或网关聚合
            m.put("user_realname", null);
            records.add(m);
        }
        return PageResult.of(records, p.getTotal(), p.getCurrent(), p.getSize());
    }

    @Override
    public List<Map<String, Object>> getMonthAttends(Long userId, Integer year, Integer month) {
        YearMonth ym = YearMonth.of(year, month);
        LambdaQueryWrapper<Attend> qw = new LambdaQueryWrapper<>();
        qw.eq(Attend::getUserId, userId)
          .ge(Attend::getAttendDate, ym.atDay(1))
          .le(Attend::getAttendDate, ym.atEndOfMonth())
          .orderByAsc(Attend::getAttendDate);
        List<Attend> list = attendMapper.selectList(qw);
        Map<LocalDate, Map<String, Object>> leaveByDate = leaveByDate(userId, year, month);

        List<Map<String, Object>> result = new ArrayList<>();
        for (Attend a : list) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("attendsId", a.getAttendsId());
            m.put("userId", a.getUserId());
            m.put("attend_date", a.getAttendDate() != null ? a.getAttendDate().toString() : null);
            m.put("attend_time_str", a.getAmTime() != null ? a.getAmTime() : a.getPmTime());
            m.put("amTime", a.getAmTime());
            m.put("pmTime", a.getPmTime());
            m.put("amStatusKey", a.getAmStatusKey());
            m.put("amStatusName", statusName(a.getAmStatusKey()));
            m.put("pmStatusKey", a.getPmStatusKey());
            m.put("pmStatusName", statusName(a.getPmStatusKey()));
            m.put("attendHmtime", a.getAttendHmtime());
            m.put("weekOfday", a.getWeekOfday());
            m.put("statusId", a.getStatusKey() != null ? a.getStatusKey().longValue() : null);
            m.put("statusName", statusName(a.getStatusKey()));
            m.put("typeId", a.getTypeKey() != null ? a.getTypeKey().longValue() : null);
            m.put("ip", a.getIp());
            m.put("remark", a.getRemark());
            m.put("holidayDays", a.getHolidayDays());
            Map<String, Object> leave = a.getAttendDate() == null ? null : leaveByDate.get(a.getAttendDate());
            if (leave != null) {
                m.put("leaveDays", leave.get("days"));
                m.put("leaveTypes", leave.get("types"));
                m.put("paidType", leave.get("paidType"));
            }
            result.add(m);
        }
        return result;
    }

    /** 本月已生效的请假明细（按工作日展开），供考勤展示与统计下钻共用。 */
    private List<Map<String, Object>> monthLeaveRows(Long userId, Integer year, Integer month) {
        YearMonth ym = YearMonth.of(year, month);
        return jdbcTemplate.queryForList(
                "SELECT process_id, leave_date, holiday_type, leave_days, paid_type, start_time, end_time " +
                        "FROM aoa_attendance_leave " +
                        "WHERE user_id = ? AND apply_status = 'APPLIED' AND leave_date >= ? AND leave_date <= ? " +
                        "ORDER BY leave_date",
                userId, java.sql.Date.valueOf(ym.atDay(1)), java.sql.Date.valueOf(ym.atEndOfMonth()));
    }

    private LocalDate leaveDate(Object value) {
        if (value instanceof LocalDate ld) return ld;
        if (value instanceof java.sql.Date sd) return sd.toLocalDate();
        if (value instanceof java.util.Date ud) return new java.sql.Date(ud.getTime()).toLocalDate();
        try { return LocalDate.parse(value.toString()); } catch (Exception e) { return null; }
    }

    /** 按日期汇总请假：一天可能多种假，天数相加、类型拼接、带薪优先。 */
    private Map<LocalDate, Map<String, Object>> leaveByDate(Long userId, Integer year, Integer month) {
        Map<LocalDate, Map<String, Object>> byDate = new LinkedHashMap<>();
        for (Map<String, Object> row : monthLeaveRows(userId, year, month)) {
            LocalDate day = leaveDate(row.get("leave_date"));
            if (day == null) continue;
            double days = row.get("leave_days") instanceof Number n ? n.doubleValue() : 0d;
            String type = Objects.toString(row.get("holiday_type"), "请假");
            String paid = Objects.toString(row.get("paid_type"), "UNPAID");
            Map<String, Object> slot = byDate.computeIfAbsent(day, k -> new LinkedHashMap<>());
            slot.put("days", ((Number) slot.getOrDefault("days", 0d)).doubleValue() + days);
            String types = Objects.toString(slot.get("types"), "");
            slot.put("types", types.isEmpty() ? type : types + "/" + type);
            if ("PAID".equals(paid) || "PAID".equals(slot.get("paidType"))) slot.put("paidType", "PAID");
            else slot.put("paidType", "UNPAID");
        }
        return byDate;
    }

    @Override
    public Map<String, Object> getMonthAttendStats(Long userId, Integer year, Integer month) {
        List<Map<String, Object>> list = getMonthAttends(userId, year, month);
        Map<String, Object> stats = new LinkedHashMap<>();
        long totalCount = 0;
        long normalCount = 0, lateCount = 0, earlyLeaveCount = 0, missingCount = 0;
        long onDutyCount = 0, offDutyCount = 0;
        double holidayDays = 0d;
        for (Map<String, Object> m : list) {
            if (m.get("amTime") != null) {
                totalCount++;
                onDutyCount++;
                Integer status = integerValue(m.get("amStatusKey"), STATUS_NORMAL);
                if (status == STATUS_LATE) lateCount++;
                else normalCount++;
            }
            if (m.get("pmTime") != null) {
                totalCount++;
                offDutyCount++;
                Integer status = integerValue(m.get("pmStatusKey"), STATUS_NORMAL);
                if (status == STATUS_EARLY_LEAVE) earlyLeaveCount++;
                else normalCount++;
            }
            if (m.get("amTime") == null && m.get("pmTime") == null
                    && integerValue(m.get("statusId"), STATUS_NORMAL) == STATUS_MISSING) {
                missingCount++;
            }
            if (m.get("holidayDays") != null) holidayDays += Double.parseDouble(m.get("holidayDays").toString());
        }

        List<Map<String, Object>> leaveRows = monthLeaveRows(userId, year, month);
        double paidLeaveDays = 0d, unpaidLeaveDays = 0d;
        Map<String, Double> typeDays = new LinkedHashMap<>();
        Map<String, String> typePaid = new LinkedHashMap<>();
        for (Map<String, Object> row : leaveRows) {
            double days = row.get("leave_days") instanceof Number n ? n.doubleValue() : 0d;
            String type = Objects.toString(row.get("holiday_type"), "请假");
            String paid = Objects.toString(row.get("paid_type"), "UNPAID");
            typeDays.merge(type, days, Double::sum);
            typePaid.put(type, paid);
            if ("PAID".equals(paid)) paidLeaveDays += days;
            else unpaidLeaveDays += days;
        }
        List<Map<String, Object>> leaveDetails = new ArrayList<>();
        typeDays.forEach((type, days) -> {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("type", type);
            d.put("days", Math.round(days * 100) / 100.0);
            d.put("paidType", typePaid.get(type));
            d.put("paidTypeName", "PAID".equals(typePaid.get(type)) ? "带薪" : "无薪");
            leaveDetails.add(d);
        });
        stats.put("totalCount", totalCount);
        stats.put("normalCount", normalCount);
        stats.put("lateCount", lateCount);
        stats.put("earlyLeaveCount", earlyLeaveCount);
        stats.put("missingCount", missingCount);
        stats.put("onDutyCount", onDutyCount);
        stats.put("offDutyCount", offDutyCount);
        stats.put("holidayDays", holidayDays);
        stats.put("leaveDays", Math.round((paidLeaveDays + unpaidLeaveDays) * 100) / 100.0);
        stats.put("paidLeaveDays", Math.round(paidLeaveDays * 100) / 100.0);
        stats.put("unpaidLeaveDays", Math.round(unpaidLeaveDays * 100) / 100.0);
        stats.put("leaveCount", leaveRows.size());
        stats.put("leaveDetails", leaveDetails);
        stats.put("year", year);
        stats.put("month", month);
        stats.put("userId", userId);
        return stats;
    }

    @Override
    public AttendanceSetting getAttendanceSetting() {
        AttendanceSetting setting = attendanceSettingMapper.selectById(SETTING_ID);
        if (setting == null) {
            setting = new AttendanceSetting();
            setting.setSettingId(SETTING_ID);
            setting.setWorkStartTime(DEFAULT_WORK_START_TIME);
            setting.setWorkEndTime(DEFAULT_WORK_END_TIME);
        }
        applySettingDefaults(setting);
        fillRuleView(setting);
        return setting;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AttendanceSetting updateAttendanceSetting(Map<String, Object> params, Long requesterId) {
        permissionGuard.require(requesterId, "system:attendance:setting");
        AttendanceSetting previous = getAttendanceSetting();
        String workStartTime = normalizeTime(params.get("workStartTime"), "上班时间");
        String workEndTime = normalizeTime(params.get("workEndTime"), "下班时间");
        LocalTime workStart = LocalTime.parse(workStartTime, TIME_FORMATTER);
        LocalTime workEnd = LocalTime.parse(workEndTime, TIME_FORMATTER);
        if (!workStart.isBefore(workEnd)) {
            throw new BusinessException("上班时间必须早于下班时间");
        }
        String ruleName = normalizeRuleName(params.getOrDefault("ruleName", previous.getRuleName()));
        String workDays = normalizeWorkDays(params.getOrDefault("workDays", previous.getWorkDays()));
        int lateGraceMinutes = normalizeGraceMinutes(
                params.getOrDefault("lateGraceMinutes", previous.getLateGraceMinutes()), "迟到宽限时间");
        int earlyLeaveGraceMinutes = normalizeGraceMinutes(
                params.getOrDefault("earlyLeaveGraceMinutes", previous.getEarlyLeaveGraceMinutes()), "早退宽限时间");
        int enabled = params.containsKey("enabled") ? normalizeEnabled(params.get("enabled")) : previous.getEnabled();
        String checkInStartTime = params.containsKey("checkInStartTime")
                ? normalizeTime(params.get("checkInStartTime"), "上班可打卡开始时间")
                : previous.getCheckInStartTime();
        String checkInEndTime = params.containsKey("checkInEndTime")
                ? normalizeTime(params.get("checkInEndTime"), "上班可打卡结束时间")
                : previous.getCheckInEndTime();
        String checkOutStartTime = params.containsKey("checkOutStartTime")
                ? normalizeTime(params.get("checkOutStartTime"), "下班可打卡开始时间")
                : previous.getCheckOutStartTime();
        String checkOutEndTime = params.containsKey("checkOutEndTime")
                ? normalizeTime(params.get("checkOutEndTime"), "下班可打卡结束时间")
                : previous.getCheckOutEndTime();

        LocalTime cis = LocalTime.parse(checkInStartTime, TIME_FORMATTER);
        LocalTime cie = LocalTime.parse(checkInEndTime, TIME_FORMATTER);
        LocalTime cos = LocalTime.parse(checkOutStartTime, TIME_FORMATTER);
        LocalTime coe = LocalTime.parse(checkOutEndTime, TIME_FORMATTER);
        if (!cis.isBefore(cie)) {
            throw new BusinessException("上班可打卡开始时间必须早于结束时间");
        }
        if (!cos.isBefore(coe)) {
            throw new BusinessException("下班可打卡开始时间必须早于结束时间");
        }
        if (cie.isAfter(workStart)) {
            throw new BusinessException("上班可打卡结束时间不能晚于上班时间");
        }
        if (cie.isAfter(cos)) {
            throw new BusinessException("上班打卡开始区间不能晚于下班打卡开始时间");
        }

        long workMinutes = Duration.between(workStart, workEnd).toMinutes();
        if (lateGraceMinutes >= workMinutes || earlyLeaveGraceMinutes >= workMinutes) {
            throw new BusinessException("宽限时间必须小于每日工作时长");
        }

        AttendanceSetting setting = new AttendanceSetting();
        setting.setSettingId(SETTING_ID);
        setting.setWorkStartTime(workStartTime);
        setting.setWorkEndTime(workEndTime);
        setting.setRuleName(ruleName);
        setting.setWorkDays(workDays);
        setting.setLateGraceMinutes(lateGraceMinutes);
        setting.setEarlyLeaveGraceMinutes(earlyLeaveGraceMinutes);
        setting.setEnabled(enabled);
        setting.setAbsentThresholdDays(normalizeAbsentThreshold(
                params.getOrDefault("absentThresholdDays", previous.getAbsentThresholdDays())));
        setting.setAbsentNotifyEnabled(params.containsKey("absentNotifyEnabled")
                ? normalizeEnabled(params.get("absentNotifyEnabled")) : previous.getAbsentNotifyEnabled());
        setting.setCheckInStartTime(checkInStartTime);
        setting.setCheckInEndTime(checkInEndTime);
        setting.setCheckOutStartTime(checkOutStartTime);
        setting.setCheckOutEndTime(checkOutEndTime);

        // 打卡定位：管理员在后台维护，未传的字段沿用原值
        int locationEnabledValue = params.containsKey("locationEnabled")
                ? normalizeEnabled(params.get("locationEnabled")) : defaultInteger(previous.getLocationEnabled(), 1);
        String locationNameValue = normalizeLocationName(params.getOrDefault("locationName", previous.getLocationName()));
        Double locationLongitudeValue = params.containsKey("locationLongitude")
                ? normalizeCoordinate(params.get("locationLongitude"), "打卡中心经度", 180) : previous.getLocationLongitude();
        Double locationLatitudeValue = params.containsKey("locationLatitude")
                ? normalizeCoordinate(params.get("locationLatitude"), "打卡中心纬度", 90) : previous.getLocationLatitude();
        int locationRadiusMetersValue = normalizeRadiusMeters(
                params.getOrDefault("locationRadiusMeters", previous.getLocationRadiusMeters()));
        int locationBlockValue = params.containsKey("locationBlockWhenUnavailable")
                ? normalizeEnabled(params.get("locationBlockWhenUnavailable"))
                : defaultInteger(previous.getLocationBlockWhenUnavailable(), 0);
        if (locationEnabledValue == 1 && (locationLongitudeValue == null || locationLatitudeValue == null
                || !isPlausibleCoordinate(locationLatitudeValue, locationLongitudeValue))) {
            throw new BusinessException("启用打卡位置校验时，必须配置有效的打卡中心经纬度");
        }
        setting.setLocationEnabled(locationEnabledValue);
        setting.setLocationName(locationNameValue);
        setting.setLocationLongitude(locationLongitudeValue);
        setting.setLocationLatitude(locationLatitudeValue);
        setting.setLocationRadiusMeters(locationRadiusMetersValue);
        setting.setLocationBlockWhenUnavailable(locationBlockValue);

        // 人脸打卡配置：同样是"库里为准、yml 兜底"，这里只负责落库
        int faceEnabledValue = params.containsKey("faceEnabled")
                ? normalizeEnabled(params.get("faceEnabled")) : defaultInteger(previous.getFaceEnabled(), 0);
        String faceProviderValue = normalizeFaceProvider(
                params.getOrDefault("faceProvider", previous.getFaceProvider()));
        BigDecimal faceThresholdValue = normalizeFaceThreshold(
                params.getOrDefault("faceThreshold", previous.getFaceThreshold()));
        int faceLivenessValue = params.containsKey("faceLivenessEnabled")
                ? normalizeEnabled(params.get("faceLivenessEnabled")) : defaultInteger(previous.getFaceLivenessEnabled(), 1);
        int faceRequireEnrollValue = params.containsKey("faceRequireEnroll")
                ? normalizeEnabled(params.get("faceRequireEnroll")) : defaultInteger(previous.getFaceRequireEnroll(), 0);
        int faceBlockValue = params.containsKey("faceBlockWhenFailed")
                ? normalizeEnabled(params.get("faceBlockWhenFailed")) : defaultInteger(previous.getFaceBlockWhenFailed(), 1);
        int faceRetentionDaysValue = params.containsKey("faceRetentionDays")
                ? normalizeRetentionDays(params.get("faceRetentionDays")) : defaultInteger(previous.getFaceRetentionDays(), 90);
        setting.setFaceEnabled(faceEnabledValue);
        setting.setFaceProvider(faceProviderValue);
        setting.setFaceThreshold(faceThresholdValue);
        setting.setFaceLivenessEnabled(faceLivenessValue);
        setting.setFaceRequireEnroll(faceRequireEnrollValue);
        setting.setFaceBlockWhenFailed(faceBlockValue);
        setting.setFaceRetentionDays(faceRetentionDaysValue);

        setting.setUpdatedBy(requesterId);
        setting.setUpdateTime(LocalDateTime.now(BUSINESS_ZONE));
        if (attendanceSettingMapper.selectById(SETTING_ID) == null) {
            attendanceSettingMapper.insert(setting);
        } else {
            attendanceSettingMapper.updateById(setting);
        }
        writeSettingAudit(previous, setting, requesterId);
        fillRuleView(setting);
        return setting;
    }

    @Override
    public AttendanceAdminOverview getAttendanceAdminOverview(Integer requestedDays, Long requesterId) {
        permissionGuard.require(requesterId, "system:attendance:setting");
        int days = requestedDays != null && OVERVIEW_RANGES.contains(requestedDays) ? requestedDays : 7;
        AttendanceSetting setting = getAttendanceSetting();
        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        LocalDate startDate = today.minusDays(days - 1L);
        long affectedUsers = countAffectedUsers();
        boolean workday = Objects.equals(setting.getEnabled(), 1)
                && parseWorkDays(setting.getWorkDays()).contains(today.getDayOfWeek().getValue());

        return new AttendanceAdminOverview(
                LocalDateTime.now(BUSINESS_ZONE),
                days,
                setting,
                findUpdaterName(setting.getUpdatedBy()),
                affectedUsers,
                loadTodaySummary(today, workday, affectedUsers),
                loadDailyTrend(startDate, days),
                loadRecentRecords(),
                listAbsentWarnings(days)
        );
    }

    private String normalizeTime(Object value, String fieldName) {
        if (value == null || value.toString().trim().isEmpty()) {
            throw new BusinessException(fieldName + "不能为空");
        }
        try {
            return LocalTime.parse(value.toString().trim(), TIME_FORMATTER).format(TIME_FORMATTER);
        } catch (DateTimeParseException e) {
            throw new BusinessException(fieldName + "格式必须为 HH:mm");
        }
    }

    private String normalizeRuleName(Object value) {
        String name = value == null ? "" : value.toString().trim();
        if (name.isEmpty()) throw new BusinessException("规则名称不能为空");
        if (name.length() > 100) throw new BusinessException("规则名称不能超过 100 个字符");
        return name;
    }

    private String normalizeWorkDays(Object value) {
        Set<Integer> days = new TreeSet<>();
        if (value instanceof Collection<?> collection) {
            collection.forEach(item -> addWorkDay(days, item));
        } else if (value != null) {
            Arrays.stream(value.toString().split(",")).forEach(item -> addWorkDay(days, item));
        }
        if (days.isEmpty()) throw new BusinessException("至少选择一个工作日");
        return String.join(",", days.stream().map(String::valueOf).toList());
    }

    private void addWorkDay(Set<Integer> days, Object value) {
        try {
            int day = Integer.parseInt(String.valueOf(value).trim());
            if (day < 1 || day > 7) throw new NumberFormatException();
            days.add(day);
        } catch (NumberFormatException exception) {
            throw new BusinessException("工作日取值必须为 1 到 7");
        }
    }

    private int normalizeGraceMinutes(Object value, String fieldName) {
        try {
            int minutes = value == null ? 0 : Integer.parseInt(value.toString());
            if (minutes < 0 || minutes > MAX_GRACE_MINUTES) {
                throw new BusinessException(fieldName + "必须在 0 到 " + MAX_GRACE_MINUTES + " 分钟之间");
            }
            return minutes;
        } catch (NumberFormatException exception) {
            throw new BusinessException(fieldName + "必须为整数");
        }
    }

    private int normalizeAbsentThreshold(Object value) {
        try {
            int days = value == null ? DEFAULT_ABSENT_THRESHOLD_DAYS : Integer.parseInt(value.toString());
            if (days < 1 || days > ABSENT_WINDOW_DAYS) {
                throw new BusinessException("旷工预警阈值必须在 1 到 " + ABSENT_WINDOW_DAYS + " 天之间");
            }
            return days;
        } catch (NumberFormatException exception) {
            throw new BusinessException("旷工预警阈值必须为整数");
        }
    }

    private int normalizeEnabled(Object value) {
        if (value instanceof Boolean enabled) return enabled ? 1 : 0;
        if (value instanceof Number number) return number.intValue() == 0 ? 0 : 1;
        return "true".equalsIgnoreCase(String.valueOf(value)) || "1".equals(String.valueOf(value)) ? 1 : 0;
    }

    private String normalizeLocationName(Object value) {
        String name = value == null ? "" : value.toString().trim();
        if (name.isEmpty()) return DEFAULT_LOCATION_NAME;
        if (name.length() > 100) throw new BusinessException("打卡位置名称不能超过 100 个字符");
        return name;
    }

    private int normalizeRadiusMeters(Object value) {
        try {
            int meters = value == null ? DEFAULT_LOCATION_RADIUS_METERS : Integer.parseInt(value.toString().trim());
            if (meters < MIN_LOCATION_RADIUS_METERS || meters > MAX_LOCATION_RADIUS_METERS) {
                throw new BusinessException("打卡允许半径必须在 " + MIN_LOCATION_RADIUS_METERS
                        + " 到 " + MAX_LOCATION_RADIUS_METERS + " 米之间");
            }
            return meters;
        } catch (NumberFormatException exception) {
            throw new BusinessException("打卡允许半径必须为整数");
        }
    }

    /**
     * 人脸相似度阈值：太松等于没校验，太紧会把本人判成不通过，可用区间大致 0.55~0.70。
     * 阈值没必要精确到小数点后很多位，统一存 3 位。
     */
    private BigDecimal normalizeFaceThreshold(Object value) {
        try {
            double threshold = value == null ? DEFAULT_FACE_THRESHOLD : Double.parseDouble(value.toString().trim());
            if (threshold < MIN_FACE_THRESHOLD || threshold > MAX_FACE_THRESHOLD) {
                throw new BusinessException("人脸相似度阈值必须在 " + MIN_FACE_THRESHOLD
                        + " 到 " + MAX_FACE_THRESHOLD + " 之间");
            }
            return BigDecimal.valueOf(threshold).setScale(3, RoundingMode.HALF_UP);
        } catch (NumberFormatException exception) {
            throw new BusinessException("人脸相似度阈值必须为数字");
        }
    }

    /** 识别方案白名单：现阶段只开放已经写好实现的方案，免得配置看着生效其实没人干活 */
    private static String normalizeFaceProvider(Object value) {
        String provider = value == null ? null : value.toString().trim().toUpperCase(Locale.ROOT);
        if (!StringUtils.hasText(provider)) {
            return DEFAULT_FACE_PROVIDER;
        }
        if (!SUPPORTED_FACE_PROVIDERS.contains(provider)) {
            throw new BusinessException("暂不支持的人脸识别方案：" + provider
                    + "（当前可用：" + String.join("/", SUPPORTED_FACE_PROVIDERS) + "）");
        }
        return provider;
    }

    /** 现场图保留天数：1~365 天，超范围自动收敛而不是报错，避免管理员被挡在门外 */
    private static int normalizeRetentionDays(Object value) {
        try {
            int days = value == null ? DEFAULT_FACE_RETENTION_DAYS : Integer.parseInt(value.toString().trim());
            return Math.max(1, Math.min(365, days));
        } catch (NumberFormatException exception) {
            throw new BusinessException("打卡现场图保留天数必须为整数天");
        }
    }

    /** 经纬度：经度 ±180、纬度 ±90；留空表示不配置 */
    private Double normalizeCoordinate(Object value, String fieldName, double limit) {
        if (value == null || value.toString().trim().isEmpty()) return null;
        try {
            double coordinate = Double.parseDouble(value.toString().trim());
            if (Math.abs(coordinate) > limit) {
                throw new BusinessException(fieldName + "取值必须在 ±" + limit + " 之间");
            }
            return coordinate;
        } catch (NumberFormatException exception) {
            throw new BusinessException(fieldName + "必须为数字");
        }
    }

    private void applySettingDefaults(AttendanceSetting setting) {
        if (setting.getRuleName() == null || setting.getRuleName().isBlank()) setting.setRuleName(DEFAULT_RULE_NAME);
        if (setting.getWorkDays() == null || setting.getWorkDays().isBlank()) setting.setWorkDays(DEFAULT_WORK_DAYS);
        if (setting.getLateGraceMinutes() == null) setting.setLateGraceMinutes(0);
        if (setting.getEarlyLeaveGraceMinutes() == null) setting.setEarlyLeaveGraceMinutes(0);
        if (setting.getEnabled() == null) setting.setEnabled(1);
        if (setting.getAbsentThresholdDays() == null || setting.getAbsentThresholdDays() < 1) {
            setting.setAbsentThresholdDays(DEFAULT_ABSENT_THRESHOLD_DAYS);
        }
        if (setting.getAbsentNotifyEnabled() == null) setting.setAbsentNotifyEnabled(1);
        if (!StringUtils.hasText(setting.getCheckInStartTime())) setting.setCheckInStartTime(DEFAULT_CHECK_IN_START_TIME);
        if (!StringUtils.hasText(setting.getCheckInEndTime())) setting.setCheckInEndTime(DEFAULT_CHECK_IN_END_TIME);
        if (!StringUtils.hasText(setting.getCheckOutStartTime())) setting.setCheckOutStartTime(DEFAULT_CHECK_OUT_START_TIME);
        if (!StringUtils.hasText(setting.getCheckOutEndTime())) setting.setCheckOutEndTime(DEFAULT_CHECK_OUT_END_TIME);
        applyLocationDefaults(setting);
        applyFaceDefaults(setting);
    }

    /** 打卡定位：库里没配过时把 yml 中的现值补上，管理员打开后台就能看到当前实际生效的参数 */
    private void applyLocationDefaults(AttendanceSetting setting) {
        if (setting.getLocationEnabled() == null) setting.setLocationEnabled(fallbackLocationEnabled ? 1 : 0);
        if (!StringUtils.hasText(setting.getLocationName())) {
            setting.setLocationName(StringUtils.hasText(fallbackLocationName) ? fallbackLocationName : DEFAULT_LOCATION_NAME);
        }
        if (setting.getLocationLongitude() == null) setting.setLocationLongitude(fallbackLongitude);
        if (setting.getLocationLatitude() == null) setting.setLocationLatitude(fallbackLatitude);
        if (setting.getLocationRadiusMeters() == null || setting.getLocationRadiusMeters() < MIN_LOCATION_RADIUS_METERS) {
            setting.setLocationRadiusMeters(fallbackRadiusMeters > 0 ? fallbackRadiusMeters : DEFAULT_LOCATION_RADIUS_METERS);
        }
        if (setting.getLocationBlockWhenUnavailable() == null) {
            setting.setLocationBlockWhenUnavailable(fallbackBlockWhenUnavailable ? 1 : 0);
        }
    }

    /** 人脸打卡：同样是"库里没配过就把 yml 的现值补上"，管理员打开后台看到的就是当前真正生效的值 */
    private void applyFaceDefaults(AttendanceSetting setting) {
        if (setting.getFaceEnabled() == null) setting.setFaceEnabled(fallbackFaceEnabled ? 1 : 0);
        if (!StringUtils.hasText(setting.getFaceProvider())) setting.setFaceProvider(fallbackFaceProvider);
        if (setting.getFaceThreshold() == null) setting.setFaceThreshold(BigDecimal.valueOf(fallbackFaceThreshold));
        if (setting.getFaceLivenessEnabled() == null) setting.setFaceLivenessEnabled(fallbackFaceLivenessEnabled ? 1 : 0);
        if (setting.getFaceRequireEnroll() == null) setting.setFaceRequireEnroll(fallbackFaceRequireEnroll ? 1 : 0);
        if (setting.getFaceBlockWhenFailed() == null) setting.setFaceBlockWhenFailed(fallbackFaceBlockWhenFailed ? 1 : 0);
        if (setting.getFaceRetentionDays() == null) setting.setFaceRetentionDays(DEFAULT_FACE_RETENTION_DAYS);
    }

    /**
     * 计算打卡规则的展示信息：迟到/早退判定时间 + 规则文案。
     * 规则口径统一在后端推导，前端只负责渲染，不再自行拼装。
     */
    private void fillRuleView(AttendanceSetting setting) {
        LocalTime workStart = LocalTime.parse(setting.getWorkStartTime(), TIME_FORMATTER);
        LocalTime workEnd = LocalTime.parse(setting.getWorkEndTime(), TIME_FORMATTER);
        String lateText = workStart.plusMinutes(defaultInteger(setting.getLateGraceMinutes(), 0)).format(TIME_FORMATTER);
        LocalTime earlyLeave = workEnd.minusMinutes(defaultInteger(setting.getEarlyLeaveGraceMinutes(), 0));
        String earlyLeaveText = earlyLeave.format(TIME_FORMATTER);
        setting.setLateThresholdTime(lateText);
        setting.setEarlyLeaveThresholdTime(earlyLeaveText);

        StringBuilder tip = new StringBuilder();
        tip.append("上班 ").append(setting.getCheckInStartTime()).append(" 起可打卡，")
                .append(lateText).append(" 前打卡记为正常，之后记为迟到；");
        tip.append("下班 ").append(setting.getCheckOutStartTime()).append(" 起可打卡，");
        // 下班可打卡开始时间不早于早退判定时间时早退不可能发生，提示里就不写这一条
        if (LocalTime.parse(setting.getCheckOutStartTime(), TIME_FORMATTER).isBefore(earlyLeave)) {
            tip.append(earlyLeaveText).append(" 前打卡记为早退，之后记为正常；");
        } else {
            tip.append("打卡记为正常；");
        }
        tip.append("逾时未打卡记为旷工。");
        setting.setRuleTip(tip.toString());
        setting.setLocationTip(buildLocationTip(setting));
        setting.setFaceTip(buildFaceTip(setting));
    }

    /** 打卡范围说明：由后端按定位配置推导，前端（管理员后台/员工打卡页）直接展示，不自行拼装 */
    private String buildLocationTip(AttendanceSetting setting) {
        if (!Objects.equals(setting.getLocationEnabled(), 1)) {
            return "未启用打卡位置校验";
        }
        if (setting.getLocationLongitude() == null || setting.getLocationLatitude() == null
                || !isPlausibleCoordinate(setting.getLocationLatitude(), setting.getLocationLongitude())) {
            return "打卡位置校验已启用，但尚未配置打卡中心坐标，当前不会拦截打卡";
        }
        String name = StringUtils.hasText(setting.getLocationName())
                ? setting.getLocationName().trim() : DEFAULT_LOCATION_NAME;
        int radius = setting.getLocationRadiusMeters() != null && setting.getLocationRadiusMeters() > 0
                ? setting.getLocationRadiusMeters() : DEFAULT_LOCATION_RADIUS_METERS;
        String tip = "需在" + name + " " + radius + " 米范围内打卡";
        return Objects.equals(setting.getLocationBlockWhenUnavailable(), 1)
                ? tip + "，未获取到定位时无法打卡"
                : tip + "，未获取到定位时记为未校验并交人事专员核验";
    }

    /** 人脸打卡说明：跟位置口径一样，由后端按当前人脸配置推导，管理员后台直接展示 */
    private String buildFaceTip(AttendanceSetting setting) {
        if (!Objects.equals(setting.getFaceEnabled(), 1)) {
            return "未启用人脸打卡";
        }
        StringBuilder tip = new StringBuilder(
                DEFAULT_FACE_PROVIDER.equals(setting.getFaceProvider()) ? "浏览器端人脸识别" : "人脸识别");
        BigDecimal threshold = setting.getFaceThreshold();
        if (threshold != null) {
            tip.append("，相似度达 ").append(threshold.setScale(2, RoundingMode.HALF_UP)).append(" 判定为本人");
        }
        tip.append(Objects.equals(setting.getFaceLivenessEnabled(), 1) ? "，需眨眼活体检测" : "，未要求活体检测");
        tip.append(Objects.equals(setting.getFaceRequireEnroll(), 1) ? "；未录入人脸不能打卡" : "；未录入人脸仍可打卡");
        tip.append(Objects.equals(setting.getFaceBlockWhenFailed(), 1) ? "，校验不通过拒绝打卡" : "，校验不通过照样放行");
        return tip.toString();
    }

    private Set<Integer> parseWorkDays(String value) {
        Set<Integer> result = new LinkedHashSet<>();
        String normalized = value == null || value.isBlank() ? DEFAULT_WORK_DAYS : value;
        for (String item : normalized.split(",")) {
            try {
                int day = Integer.parseInt(item.trim());
                if (day >= 1 && day <= 7) result.add(day);
            } catch (NumberFormatException ignored) {
                log.warn("忽略无效的考勤工作日配置: {}", item);
            }
        }
        return result;
    }

    private long countAffectedUsers() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_user u LEFT JOIN aoa_role_ r ON r.role_id = u.role_id " +
                        "WHERE u.user_isoffice = 1 AND u.account_status = 'ACTIVE' " +
                        "AND COALESCE(r.role_code, '') <> 'SYS_ADMIN'",
                Long.class);
        return count == null ? 0L : count;
    }

    private String findUpdaterName(Long userId) {
        if (userId == null) return null;
        return jdbcTemplate.query("SELECT COALESCE(user_realname, user_name) FROM aoa_user WHERE user_id = ?",
                rs -> rs.next() ? rs.getString(1) : null, userId);
    }

    private AttendanceAdminOverview.TodaySummary loadTodaySummary(LocalDate date, boolean workday, long affectedUsers) {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT " +
                        "COALESCE(SUM(CASE WHEN a.am_time IS NOT NULL THEN 1 ELSE 0 END), 0) checkedInUsers, " +
                        "COALESCE(SUM(CASE WHEN a.pm_time IS NOT NULL THEN 1 ELSE 0 END), 0) checkedOutUsers, " +
                        "COALESCE(SUM(CASE WHEN a.am_status_key = '11' THEN 1 ELSE 0 END), 0) lateUsers, " +
                        "COALESCE(SUM(CASE WHEN a.pm_status_key = '12' THEN 1 ELSE 0 END), 0) earlyLeaveUsers, " +
                        "COALESCE(SUM(CASE WHEN a.status_key = '14' THEN 1 ELSE 0 END), 0) absentUsers " +
                        "FROM aoa_attends a JOIN aoa_user u ON u.user_id = a.user_id " +
                        "LEFT JOIN aoa_role_ r ON r.role_id = u.role_id " +
                        "WHERE a.attend_date = ? AND u.user_isoffice = 1 AND u.account_status = 'ACTIVE' " +
                        "AND COALESCE(r.role_code, '') <> 'SYS_ADMIN'",
                Date.valueOf(date));
        long checkedIn = number(row.get("checkedInUsers"));
        long expectedUsers = workday ? affectedUsers : 0L;
        return new AttendanceAdminOverview.TodaySummary(
                workday,
                expectedUsers,
                checkedIn,
                number(row.get("checkedOutUsers")),
                number(row.get("lateUsers")),
                number(row.get("earlyLeaveUsers")),
                Math.max(0L, expectedUsers - checkedIn),
                number(row.get("absentUsers"))
        );
    }

    private List<AttendanceAdminOverview.DailyTrend> loadDailyTrend(LocalDate startDate, int days) {
        Map<LocalDate, long[]> rows = new LinkedHashMap<>();
        for (int index = 0; index < days; index++) {
            rows.put(startDate.plusDays(index), new long[]{0L, 0L, 0L, 0L});
        }
        jdbcTemplate.query(
                "SELECT a.attend_date, COUNT(*) participants, " +
                        "SUM(CASE WHEN COALESCE(a.am_status_key, '10') <> '11' " +
                        "AND COALESCE(a.pm_status_key, '10') <> '12' THEN 1 ELSE 0 END) normalUsers, " +
                        "SUM(CASE WHEN a.am_status_key = '11' THEN 1 ELSE 0 END) lateUsers, " +
                        "SUM(CASE WHEN a.pm_status_key = '12' THEN 1 ELSE 0 END) earlyLeaveUsers " +
                        "FROM aoa_attends a JOIN aoa_user u ON u.user_id = a.user_id " +
                        "LEFT JOIN aoa_role_ r ON r.role_id = u.role_id " +
                        "WHERE a.attend_date >= ? AND u.user_isoffice = 1 AND u.account_status = 'ACTIVE' " +
                        "AND COALESCE(r.role_code, '') <> 'SYS_ADMIN' GROUP BY a.attend_date ORDER BY a.attend_date",
                rs -> {
                    LocalDate date = rs.getDate("attend_date").toLocalDate();
                    if (rows.containsKey(date)) {
                        rows.put(date, new long[]{rs.getLong("participants"), rs.getLong("normalUsers"),
                                rs.getLong("lateUsers"), rs.getLong("earlyLeaveUsers")});
                    }
                },
                Date.valueOf(startDate));
        return rows.entrySet().stream().map(entry -> new AttendanceAdminOverview.DailyTrend(
                entry.getKey(), entry.getValue()[0], entry.getValue()[1],
                entry.getValue()[2], entry.getValue()[3])).toList();
    }

    private List<AttendanceAdminOverview.RecentRecord> loadRecentRecords() {
        return jdbcTemplate.query(
                "SELECT a.attends_id, a.user_id, u.user_name, u.user_realname, d.dept_name, " +
                        "a.attend_date, a.am_time, a.pm_time, a.am_status_key, a.pm_status_key " +
                        "FROM aoa_attends a JOIN aoa_user u ON u.user_id = a.user_id " +
                        "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
                        "LEFT JOIN aoa_role_ r ON r.role_id = u.role_id " +
                        "WHERE COALESCE(r.role_code, '') <> 'SYS_ADMIN' " +
                        "ORDER BY a.attend_date DESC, GREATEST(COALESCE(a.am_time, '1970-01-01'), " +
                        "COALESCE(a.pm_time, '1970-01-01')) DESC LIMIT 8",
                (rs, rowNum) -> new AttendanceAdminOverview.RecentRecord(
                        rs.getLong("attends_id"), rs.getLong("user_id"), rs.getString("user_name"),
                        rs.getString("user_realname"), rs.getString("dept_name"),
                        rs.getDate("attend_date").toLocalDate(), rs.getString("am_time"), rs.getString("pm_time"),
                        nullableInteger(rs.getObject("am_status_key")), nullableInteger(rs.getObject("pm_status_key"))
                ));
    }

    private void writeSettingAudit(AttendanceSetting previous, AttendanceSetting current, Long requesterId) {
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("before", settingSnapshot(previous));
        extra.put("after", settingSnapshot(current));
        jdbcTemplate.update(
                "INSERT INTO aoa_audit(audit_type,user_id,user_name,title,model,url,status,extra,create_time) " +
                        "SELECT 'OPERATION', user_id, user_name, ?, 'attendance', " +
                        "'/api/attendance/attend/setting', 1, ?, NOW() FROM aoa_user WHERE user_id = ?",
                Objects.equals(current.getEnabled(), 1) ? "更新考勤规则" : "停用考勤规则",
                JSON.toJSONString(extra), requesterId);
    }

    private Map<String, Object> settingSnapshot(AttendanceSetting setting) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ruleName", setting.getRuleName());
        result.put("enabled", setting.getEnabled());
        result.put("workDays", setting.getWorkDays());
        result.put("workStartTime", setting.getWorkStartTime());
        result.put("workEndTime", setting.getWorkEndTime());
        result.put("lateGraceMinutes", setting.getLateGraceMinutes());
        result.put("earlyLeaveGraceMinutes", setting.getEarlyLeaveGraceMinutes());
        result.put("absentThresholdDays", setting.getAbsentThresholdDays());
        result.put("absentNotifyEnabled", setting.getAbsentNotifyEnabled());
        result.put("locationEnabled", setting.getLocationEnabled());
        result.put("locationName", setting.getLocationName());
        result.put("locationLongitude", setting.getLocationLongitude());
        result.put("locationLatitude", setting.getLocationLatitude());
        result.put("locationRadiusMeters", setting.getLocationRadiusMeters());
        result.put("locationBlockWhenUnavailable", setting.getLocationBlockWhenUnavailable());
        result.put("faceEnabled", setting.getFaceEnabled());
        result.put("faceProvider", setting.getFaceProvider());
        result.put("faceThreshold", setting.getFaceThreshold());
        result.put("faceLivenessEnabled", setting.getFaceLivenessEnabled());
        result.put("faceRequireEnroll", setting.getFaceRequireEnroll());
        result.put("faceBlockWhenFailed", setting.getFaceBlockWhenFailed());
        result.put("faceRetentionDays", setting.getFaceRetentionDays());
        return result;
    }

    private long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private Integer nullableInteger(Object value) {
        return value == null ? null : Integer.valueOf(value.toString());
    }

    private int defaultInteger(Integer value, int defaultValue) {
        return value == null ? defaultValue : value;
    }

    private Integer integerValue(Object value, Integer defaultValue) {
        return value == null ? defaultValue : Integer.valueOf(value.toString());
    }

    @Override
    public Attend getAttendById(Long attendsId) {
        return attendMapper.selectById(attendsId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateAttend(Attend attend) {
        return attendMapper.updateById(attend) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteAttend(Long attendsId) {
        return attendMapper.deleteById(attendsId) > 0;
    }

    // ==================== 人事专员考勤管理 ====================

    @Override
    public PageResult<Map<String, Object>> recordPage(long current, long size, Long deptId, Long userId, String userName,
                                                       String startDate, String endDate, String amStatus, Long requesterId) {
        permissionGuard.require(requesterId, "attendance:record:read");
        long page = Math.max(1, current);
        long limit = Math.min(Math.max(1, size), 100);
        RecordQuery q = recordQuery(deptId, userId, userName, startDate, endDate, amStatus);
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) " + q.join() + q.where(),
                Long.class, q.args().toArray());
        List<Object> pageArgs = new ArrayList<>(q.args());
        pageArgs.add((page - 1) * limit);
        pageArgs.add(limit);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(recordSelectSql() + q.join() + q.where() +
                " ORDER BY a.attend_date DESC, a.attends_id DESC LIMIT ?, ?", pageArgs.toArray());
        fillStatusText(rows);
        return PageResult.of(rows, total == null ? 0L : total, page, limit);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> createRecord(Map<String, Object> payload, Long requesterId) {
        permissionGuard.require(requesterId, "attendance:record:create");
        Attend attend = buildAttendFromPayload(null, payload);
        attendMapper.insert(attend);
        return recordDetail(attend.getAttendsId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> updateRecord(Long attendsId, Map<String, Object> payload, Long requesterId) {
        permissionGuard.require(requesterId, "attendance:record:update");
        Attend existing = attendMapper.selectById(attendsId);
        if (existing == null) throw new BusinessException("打卡记录不存在");
        Attend attend = buildAttendFromPayload(existing, payload);
        attend.setAttendsId(attendsId);
        attendMapper.updateById(attend);
        return recordDetail(attendsId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteRecord(Long attendsId, Long requesterId) {
        permissionGuard.require(requesterId, "attendance:record:delete");
        attendMapper.deleteById(attendsId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void batchDeleteRecords(List<Long> ids, Long requesterId) {
        permissionGuard.require(requesterId, "attendance:record:delete");
        if (ids == null || ids.isEmpty()) throw new BusinessException("请选择要删除的记录");
        for (Long id : ids) if (id != null) attendMapper.deleteById(id);
    }

    @Override
    public byte[] exportRecords(Long deptId, Long userId, String userName, String startDate, String endDate,
                                String amStatus, Long requesterId) {
        permissionGuard.require(requesterId, "attendance:record:export");
        RecordQuery q = recordQuery(deptId, userId, userName, startDate, endDate, amStatus);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(recordSelectSql() + q.join() + q.where() +
                " ORDER BY a.attend_date DESC, a.attends_id DESC LIMIT 10000", q.args().toArray());
        fillStatusText(rows);
        StringBuilder csv = new StringBuilder("\uFEFF用户姓名,登录账号,部门,打卡日期,星期,签到时间,签到状态,签退时间,签退状态,备注\r\n");
        for (Map<String, Object> r : rows) {
            csv.append(csv(r.get("userRealname"))).append(',').append(csv(r.get("userName"))).append(',')
               .append(csv(r.get("deptName"))).append(',').append(csv(r.get("attendDate"))).append(',')
               .append(csv(r.get("weekOfday"))).append(',').append(csv(r.get("amTime"))).append(',')
               .append(csv(r.get("amStatusText"))).append(',').append(csv(r.get("pmTime"))).append(',')
               .append(csv(r.get("pmStatusText"))).append(',').append(csv(r.get("remark"))).append("\r\n");
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int importRecords(List<Map<String, Object>> rows, Long requesterId) {
        permissionGuard.require(requesterId, "attendance:record:import");
        if (rows == null || rows.isEmpty()) return 0;
        int count = 0;
        for (Map<String, Object> row : rows) {
            String userName = trimString(row.get("userName"));
            String realName = trimString(row.get("realName"));
            String attendDateStr = trimString(row.get("attendDate"));
            String amTime = trimString(row.get("amTime"));
            String pmTime = trimString(row.get("pmTime"));
            if (userName == null || attendDateStr == null) continue;
            Long userId = jdbcTemplate.queryForObject(
                    "SELECT user_id FROM aoa_user WHERE user_name = ? AND account_status = 'ACTIVE' LIMIT 1",
                    Long.class, userName);
            if (userId == null && realName != null) {
                userId = jdbcTemplate.queryForObject(
                        "SELECT user_id FROM aoa_user WHERE user_realname = ? AND account_status = 'ACTIVE' LIMIT 1",
                        Long.class, realName);
            }
            if (userId == null) continue;
            LocalDate date = parseDate(attendDateStr);
            if (date == null) continue;
            Integer amStatus = parseStatusForImport(amTime, true);
            Integer pmStatus = parseStatusForImport(pmTime, false);
            Attend attend = new Attend();
            attend.setUserId(userId);
            attend.setAttendDate(date);
            attend.setAmTime(amTime);
            attend.setPmTime(pmTime);
            attend.setAmStatusKey(amStatus);
            attend.setPmStatusKey(pmStatus);
            attend.setWeekOfday(weekName(date));
            attend.setMonthOfyear(date.format(DateTimeFormatter.ofPattern("yyyy-MM")));
            attend.setStatusKey(calcStatusKey(amStatus, pmStatus));
            jdbcTemplate.update("DELETE FROM aoa_attends WHERE user_id = ? AND attend_date = ?", userId, Date.valueOf(date));
            attendMapper.insert(attend);
            count++;
        }
        return count;
    }

    @Override
    public Map<String, Object> statisticsOverview(Long deptId, Long userId, String startDate, String endDate, Long requesterId) {
        permissionGuard.require(requesterId, "attendance:statistics:read");
        LocalDate[] range = statsRange(startDate, endDate);
        StatsQuery q = statsQuery(deptId, userId, range[0], range[1]);
        Map<String, Object> overview = jdbcTemplate.queryForMap(
                "SELECT COUNT(DISTINCT a.user_id) statUsers, " +
                "COUNT(*) recordCount, " +
                "COALESCE(SUM(CASE WHEN a.am_status_key = '" + STATUS_LATE + "' THEN 1 ELSE 0 END), 0) lateCount, " +
                "COALESCE(SUM(CASE WHEN a.pm_status_key = '" + STATUS_EARLY_LEAVE + "' THEN 1 ELSE 0 END), 0) earlyLeaveCount, " +
                "COALESCE(SUM(CASE WHEN a.am_time IS NULL OR a.pm_time IS NULL THEN 1 ELSE 0 END), 0) missingCardCount " +
                statsJoin() + q.where(), q.args().toArray());
        long statUsers = number(overview.get("statUsers"));
        long abnormalUsers = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM (" +
                "SELECT a.user_id " + statsJoin() + q.where() +
                " AND (a.am_status_key = '" + STATUS_LATE + "' OR a.pm_status_key = '" + STATUS_EARLY_LEAVE +
                "' OR a.am_time IS NULL OR a.pm_time IS NULL) GROUP BY a.user_id) t", Long.class, q.args().toArray());
        overview.put("abnormalUsers", abnormalUsers);
        overview.put("expectedUsers", countAffectedUsers(deptId, userId));
        return overview;
    }

    @Override
    public PageResult<Map<String, Object>> statisticsPage(long current, long size, Long deptId, Long userId, String userName,
                                                           String startDate, String endDate, Boolean onlyAbnormal,
                                                           Long requesterId) {
        permissionGuard.require(requesterId, "attendance:statistics:read");
        LocalDate[] range = statsRange(startDate, endDate);
        StatsQuery q = statsQuery(deptId, userId, range[0], range[1]);
        long expectedWorkdays = workdaysBetween(range[0], range[1]);

        String filterUser = "";
        List<Object> countArgs = new ArrayList<>(q.args());
        if (trimString(userName) != null) {
            filterUser = " AND (u.user_name LIKE ? OR u.user_realname LIKE ?)";
            countArgs.add("%" + userName + "%");
            countArgs.add("%" + userName + "%");
        }
        String countHaving = "";
        if (onlyAbnormal != null && onlyAbnormal) {
            countHaving = " HAVING (lateCount > 0 OR earlyLeaveCount > 0 OR missingCardCount > 0)";
        }

        String countCore = "SELECT a.user_id " + statsJoin() + q.where();
        Long total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM (" + countCore + filterUser + " GROUP BY a.user_id" + countHaving + ") t",
                Long.class, countArgs.toArray());

        long page = Math.max(1, current);
        long limit = Math.min(Math.max(1, size), 100);
        List<Object> pageArgs = new ArrayList<>(q.args());
        if (trimString(userName) != null) {
            pageArgs.add("%" + userName + "%");
            pageArgs.add("%" + userName + "%");
        }
        pageArgs.add((page - 1) * limit);
        pageArgs.add(limit);

        String having = "";
        if (onlyAbnormal != null && onlyAbnormal) {
            having = " HAVING (lateCount > 0 OR earlyLeaveCount > 0 OR missingCardCount > 0)";
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT a.user_id, " + statsSelectCore() + statsJoin() + q.where() + filterUser +
                " GROUP BY a.user_id, u.user_realname, u.user_name, d.dept_name" + having +
                " ORDER BY abnormalTotal DESC, a.user_id LIMIT ?, ?", pageArgs.toArray());
        for (Map<String, Object> r : rows) {
            r.put("expectedWorkdays", expectedWorkdays);
            r.put("absentDays", Math.max(0, expectedWorkdays - number(r.get("attendDays"))));
            r.put("abnormalSummary", abnormalSummary(r));
        }
        return PageResult.of(rows, total == null ? 0L : total, page, limit);
    }

    @Override
    public byte[] exportStatistics(Long deptId, Long userId, String userName, String startDate, String endDate,
                                   Boolean onlyAbnormal, Long requesterId) {
        permissionGuard.require(requesterId, "attendance:statistics:export");
        LocalDate[] range = statsRange(startDate, endDate);
        StatsQuery q = statsQuery(deptId, userId, range[0], range[1]);
        long expectedWorkdays = workdaysBetween(range[0], range[1]);
        String filterUser = "";
        List<Object> args = new ArrayList<>(q.args());
        if (trimString(userName) != null) {
            filterUser = " AND (u.user_name LIKE ? OR u.user_realname LIKE ?)";
            args.add("%" + userName + "%");
            args.add("%" + userName + "%");
        }
        String having = "";
        if (onlyAbnormal != null && onlyAbnormal) {
            having = " HAVING (lateCount > 0 OR earlyLeaveCount > 0 OR missingCardCount > 0)";
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT a.user_id, " + statsSelectCore() + statsJoin() + q.where() + filterUser +
                " GROUP BY a.user_id, u.user_realname, u.user_name, d.dept_name" + having +
                " ORDER BY abnormalTotal DESC, a.user_id LIMIT 10000", args.toArray());
        StringBuilder csv = new StringBuilder("\uFEFF员工,部门,应出勤天,出勤天,缺勤天,迟到,早退,缺卡,异常合计,异常摘要\r\n");
        for (Map<String, Object> r : rows) {
            long attendDays = number(r.get("attendDays"));
            long absentDays = Math.max(0, expectedWorkdays - attendDays);
            csv.append(csv(r.get("userRealname"))).append(',').append(csv(r.get("deptName"))).append(',')
               .append(expectedWorkdays).append(',').append(attendDays).append(',')
               .append(absentDays).append(',').append(csv(r.get("lateCount"))).append(',')
               .append(csv(r.get("earlyLeaveCount"))).append(',').append(csv(r.get("missingCardCount"))).append(',')
               .append(csv(r.get("abnormalTotal"))).append(',').append(csv(abnormalSummary(r))).append("\r\n");
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public List<Map<String, Object>> statisticsDetail(Long userId, String startDate, String endDate, Long requesterId) {
        permissionGuard.require(requesterId, "attendance:statistics:detail:read");
        LocalDate[] range = statsRange(startDate, endDate);
        if (userId == null) throw new BusinessException("请选择员工");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                recordSelectSql() + " FROM aoa_attends a JOIN aoa_user u ON u.user_id = a.user_id " +
                "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
                "WHERE a.user_id = ? AND a.attend_date BETWEEN ? AND ? " +
                "ORDER BY a.attend_date DESC", userId, Date.valueOf(range[0]), Date.valueOf(range[1]));
        fillStatusText(rows);
        return rows;
    }

    // -------------------- 管理查询辅助 --------------------

    private String recordSelectSql() {
        return "SELECT a.attends_id attendId, a.user_id userId, u.user_name userName, " +
                "u.user_realname userRealname, d.dept_name deptName, a.attend_date attendDate, " +
                "a.week_ofday weekOfday, a.am_time amTime, a.am_status_key amStatusKey, " +
                "a.pm_time pmTime, a.pm_status_key pmStatusKey, a.remark remark ";
    }

    private RecordQuery recordQuery(Long deptId, Long userId, String userName, String startDate, String endDate, String amStatus) {
        StringBuilder join = new StringBuilder("FROM aoa_attends a JOIN aoa_user u ON u.user_id = a.user_id " +
                "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id ");
        StringBuilder where = new StringBuilder("WHERE u.account_status = 'ACTIVE' ");
        List<Object> args = new ArrayList<>();
        if (userId != null) {
            // 选中具体员工时只看他本人的记录
            where.append("AND a.user_id = ? ");
            args.add(userId);
        } else if (deptId != null) {
            List<Long> deptIds = allChildDeptIds(deptId);
            where.append("AND u.dept_id IN (");
            for (int i = 0; i < deptIds.size(); i++) {
                if (i > 0) where.append(",");
                where.append("?");
                args.add(deptIds.get(i));
            }
            where.append(") ");
        }
        if (trimString(userName) != null) {
            where.append("AND (u.user_name LIKE ? OR u.user_realname LIKE ?) ");
            args.add("%" + userName + "%");
            args.add("%" + userName + "%");
        }
        LocalDate[] range = parseDateRange(startDate, endDate);
        where.append("AND a.attend_date BETWEEN ? AND ? ");
        args.add(Date.valueOf(range[0]));
        args.add(Date.valueOf(range[1]));
        if (trimString(amStatus) != null) {
            where.append("AND a.am_status_key = ? ");
            args.add(amStatus);
        }
        return new RecordQuery(join.toString(), where.toString(), args);
    }

    record RecordQuery(String join, String where, List<Object> args) {}

    private void fillStatusText(List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) {
            r.put("amStatusText", statusText(r.get("amStatusKey")));
            r.put("pmStatusText", statusText(r.get("pmStatusKey")));
        }
    }

    private String statusText(Object status) {
        if (status == null) return "缺卡";
        String s = status.toString();
        return switch (s) {
            case "10" -> "正常";
            case "11" -> "迟到";
            case "12" -> "早退";
            case "13" -> "缺卡";
            case "14" -> "旷工";
            default -> "缺卡";
        };
    }

    private Attend buildAttendFromPayload(Attend existing, Map<String, Object> payload) {
        Long userId = payloadLong(payload, "userId");
        String dateStr = trimString(payload.get("attendDate"));
        if (userId == null) throw new BusinessException("请选择员工");
        if (dateStr == null) throw new BusinessException("请选择打卡日期");
        LocalDate date = parseDate(dateStr);
        if (date == null) throw new BusinessException("打卡日期格式错误");
        String amTime = trimString(payload.get("amTime"));
        String pmTime = trimString(payload.get("pmTime"));
        Integer amStatusKey = parseStatus(payload.get("amStatus"), "签到状态", true);
        Integer pmStatusKey = parseStatus(payload.get("pmStatus"), "签退状态", false);
        if (amTime == null && pmTime == null) throw new BusinessException("签到时间和签退时间至少填写一个");
        Attend attend = existing != null ? existing : new Attend();
        attend.setUserId(userId);
        attend.setAttendDate(date);
        attend.setAmTime(amTime);
        attend.setPmTime(pmTime);
        attend.setAmStatusKey(amStatusKey);
        attend.setPmStatusKey(pmStatusKey);
        attend.setWeekOfday(weekName(date));
        attend.setMonthOfyear(date.format(DateTimeFormatter.ofPattern("yyyy-MM")));
        attend.setStatusKey(calcStatusKey(amStatusKey, pmStatusKey));
        attend.setRemark(trimString(payload.get("remark")));
        return attend;
    }

    private Map<String, Object> recordDetail(Long attendId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                recordSelectSql() + "FROM aoa_attends a JOIN aoa_user u ON u.user_id = a.user_id " +
                "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id WHERE a.attends_id = ?", attendId);
        if (rows.isEmpty()) throw new BusinessException("记录不存在");
        fillStatusText(rows);
        return rows.get(0);
    }

    private Long payloadLong(Map<String, Object> payload, String key) {
        Object v = payload == null ? null : payload.get(key);
        if (v == null) return null;
        try { return Long.valueOf(v.toString()); } catch (Exception e) { return null; }
    }

    private String trimString(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString().trim();
    }

    private LocalDate parseDate(String value) {
        if (value == null) return null;
        try { return LocalDate.parse(value); } catch (Exception e) { return null; }
    }

    private LocalDate[] parseDateRange(String start, String end) {
        LocalDate s = parseDate(start);
        LocalDate e = parseDate(end);
        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        if (s == null) s = today.withDayOfMonth(1);
        if (e == null) e = today;
        return s.isAfter(e) ? new LocalDate[]{e, s} : new LocalDate[]{s, e};
    }

    private LocalDate[] statsRange(String startDate, String endDate) {
        LocalDate s = parseDate(startDate);
        LocalDate e = parseDate(endDate);
        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        if (s == null || e == null) {
            s = today.withDayOfMonth(1);
            e = today;
        }
        return s.isAfter(e) ? new LocalDate[]{e, s} : new LocalDate[]{s, e};
    }

    private Integer parseStatus(Object value, String label, boolean isAm) {
        String v = trimString(value);
        if (v == null) return null;
        return switch (v) {
            case "10", "正常" -> STATUS_NORMAL;
            case "11", "迟到" -> STATUS_LATE;
            case "12", "早退" -> isAm ? null : STATUS_EARLY_LEAVE;
            case "13", "缺卡" -> STATUS_MISSING;
            default -> null;
        };
    }

    private Integer parseStatusForImport(String time, boolean isAm) {
        if (time == null || time.isBlank()) return null;
        return STATUS_NORMAL;
    }

    private Integer calcStatusKey(Integer amStatus, Integer pmStatus) {
        if (amStatus == null || pmStatus == null) return STATUS_MISSING;
        if (amStatus == STATUS_LATE || pmStatus == STATUS_EARLY_LEAVE) {
            return amStatus == STATUS_LATE ? STATUS_LATE : STATUS_EARLY_LEAVE;
        }
        return STATUS_NORMAL;
    }

    private String weekName(LocalDate date) {
        String[] weeks = {"星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六"};
        return weeks[date.getDayOfWeek().getValue() % 7];
    }

    private String statsSelectCore() {
        return "a.user_id userId, COALESCE(u.user_realname, u.user_name) userRealname, u.user_name userName, " +
                "COALESCE(d.dept_name, '-') deptName, " +
                "COUNT(DISTINCT a.attend_date) attendDays, " +
                "COALESCE(SUM(CASE WHEN a.am_status_key = '" + STATUS_LATE + "' THEN 1 ELSE 0 END), 0) lateCount, " +
                "COALESCE(SUM(CASE WHEN a.pm_status_key = '" + STATUS_EARLY_LEAVE + "' THEN 1 ELSE 0 END), 0) earlyLeaveCount, " +
                "COALESCE(SUM(CASE WHEN a.am_time IS NULL OR a.pm_time IS NULL THEN 1 ELSE 0 END), 0) missingCardCount, " +
                "COALESCE(SUM(CASE WHEN a.am_status_key = '" + STATUS_LATE + "' OR a.pm_status_key = '" + STATUS_EARLY_LEAVE + "' OR a.am_time IS NULL OR a.pm_time IS NULL THEN 1 ELSE 0 END), 0) abnormalTotal ";
    }

    private String statsJoin() {
        return "FROM aoa_attends a JOIN aoa_user u ON u.user_id = a.user_id " +
                "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id ";
    }

    private List<Long> allChildDeptIds(Long deptId) {
        List<Long> result = new ArrayList<>();
        if (deptId == null) return result;
        result.add(deptId);
        for (int i = 0; i < result.size(); i++) {
            Long current = result.get(i);
            List<Long> children = jdbcTemplate.queryForList(
                    "SELECT dept_id FROM aoa_dept WHERE parent_id = ? AND dept_id IS NOT NULL",
                    Long.class, current);
            for (Long child : children) {
                if (child != null && !result.contains(child)) result.add(child);
            }
        }
        return result;
    }

    private StatsQuery statsQuery(Long deptId, Long userId, LocalDate startDate, LocalDate endDate) {
        StringBuilder where = new StringBuilder("WHERE u.account_status = 'ACTIVE' AND a.attend_date BETWEEN ? AND ? ");
        List<Object> args = new ArrayList<>();
        args.add(Date.valueOf(startDate));
        args.add(Date.valueOf(endDate));
        if (userId != null) {
            // 选中具体员工时只统计他本人
            where.append("AND a.user_id = ? ");
            args.add(userId);
        } else if (deptId != null) {
            List<Long> deptIds = allChildDeptIds(deptId);
            where.append("AND u.dept_id IN (");
            for (int i = 0; i < deptIds.size(); i++) {
                if (i > 0) where.append(",");
                where.append("?");
                args.add(deptIds.get(i));
            }
            where.append(") ");
        }
        return new StatsQuery(where.toString(), args);
    }

    record StatsQuery(String where, List<Object> args) {}

    private long workdaysBetween(LocalDate start, LocalDate end) {
        AttendanceSetting setting = getAttendanceSetting();
        Set<Integer> workDays = parseWorkDays(setting.getWorkDays());
        long count = 0;
        LocalDate d = start;
        while (!d.isAfter(end)) {
            if (workDays.contains(d.getDayOfWeek().getValue())) count++;
            d = d.plusDays(1);
        }
        return count;
    }

    private long countAffectedUsers(Long deptId, Long userId) {
        StringBuilder sql = new StringBuilder(
                "SELECT COUNT(*) FROM aoa_user u LEFT JOIN aoa_role_ r ON r.role_id = u.role_id " +
                "WHERE u.user_isoffice = 1 AND u.account_status = 'ACTIVE' " +
                "AND COALESCE(r.role_code, '') <> 'SYS_ADMIN'");
        List<Object> args = new ArrayList<>();
        if (userId != null) {
            sql.append(" AND u.user_id = ?");
            args.add(userId);
        } else if (deptId != null) {
            List<Long> deptIds = allChildDeptIds(deptId);
            sql.append(" AND u.dept_id IN (");
            for (int i = 0; i < deptIds.size(); i++) {
                if (i > 0) sql.append(",");
                sql.append("?");
                args.add(deptIds.get(i));
            }
            sql.append(")");
        }
        Long count = jdbcTemplate.queryForObject(sql.toString(), Long.class, args.toArray());
        return count == null ? 0L : count;
    }

    private String abnormalSummary(Map<String, Object> row) {
        List<String> parts = new ArrayList<>();
        long late = number(row.get("lateCount"));
        long early = number(row.get("earlyLeaveCount"));
        long missing = number(row.get("missingCardCount"));
        if (late > 0) parts.add("迟到" + late + "次");
        if (early > 0) parts.add("早退" + early + "次");
        if (missing > 0) parts.add("缺卡" + missing + "次");
        return parts.isEmpty() ? "正常" : String.join("；", parts);
    }

    private String csv(Object value) {
        String s = value == null ? "" : value.toString();
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    // ==================== 旷工判定与人事预警 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int scanAbsent(LocalDate date) {
        LocalDate target = date != null ? date : LocalDate.now(BUSINESS_ZONE);
        AttendanceSetting setting = getAttendanceSetting();
        if (!Objects.equals(setting.getEnabled(), 1)) return 0;
        if (!parseWorkDays(setting.getWorkDays()).contains(target.getDayOfWeek().getValue())) return 0;

        // 当天必须在下班打卡窗口结束后才判定旷工，避免提前扫描误伤正在打卡的员工
        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        if (!target.isBefore(today)) {
            LocalTime nowTime = LocalTime.now(BUSINESS_ZONE);
            LocalTime checkOutEnd = LocalTime.parse(setting.getCheckOutEndTime(), TIME_FORMATTER);
            if (nowTime.isBefore(checkOutEnd)) {
                return 0;
            }
        }

        List<Long> userIds = attendableUserIds();
        if (userIds.isEmpty()) return 0;

        Map<Long, Attend> existing = new HashMap<>();
        LambdaQueryWrapper<Attend> qw = new LambdaQueryWrapper<>();
        qw.eq(Attend::getAttendDate, target).in(Attend::getUserId, userIds);
        for (Attend record : attendMapper.selectList(qw)) {
            existing.put(record.getUserId(), record);
        }

        int marked = 0;
        for (Long userId : userIds) {
            Attend record = existing.get(userId);
            if (record == null) {
                attendMapper.insert(buildAbsentRecord(userId, target));
                marked++;
            } else if (isAbsentRecord(record) && !Objects.equals(record.getStatusKey(), STATUS_ABSENT)) {
                Attend update = new Attend();
                update.setAttendsId(record.getAttendsId());
                update.setStatusKey(STATUS_ABSENT);
                update.setAmStatusKey(STATUS_ABSENT);
                update.setPmStatusKey(STATUS_ABSENT);
                attendMapper.updateById(update);
                marked++;
            }
        }
        return marked;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<Map<String, Object>> checkAbsentWarnings() {
        AttendanceSetting setting = getAttendanceSetting();
        if (!Objects.equals(setting.getAbsentNotifyEnabled(), 1)) return new ArrayList<>();
        int threshold = defaultInteger(setting.getAbsentThresholdDays(), DEFAULT_ABSENT_THRESHOLD_DAYS);
        // 定时任务在当日下班后执行，统计窗口截止到当天
        LocalDate endDate = LocalDate.now(BUSINESS_ZONE);
        LocalDate startDate = endDate.minusDays(ABSENT_WINDOW_DAYS - 1L);

        List<Long> hrUserIds = hrUserIds();
        if (hrUserIds.isEmpty()) {
            log.warn("未找到人事专员账号（角色 {}），跳过旷工预警下发", HR_SPECIALIST_ROLE);
            return new ArrayList<>();
        }
        Long publisherId = systemAdminId();
        if (publisherId == null) publisherId = hrUserIds.get(0);

        List<Map<String, Object>> warnings = new ArrayList<>();
        for (Map<String, Object> stat : absentStats(startDate, endDate)) {
            long userId = number(stat.get("userId"));
            int absentDays = (int) number(stat.get("absentDays"));
            if (absentDays < threshold) continue;
            if (alreadyWarned(userId, endDate)) continue;
            String title = "【考勤预警】" + stat.get("realName") + " 累计旷工 " + absentDays + " 天";
            boolean sent = publishWarningNotice(publisherId, hrUserIds, title,
                    buildWarningContent(stat, startDate, endDate, threshold));
            saveWarning(userId, absentDays, threshold, startDate, endDate, sent);
            Map<String, Object> warning = new LinkedHashMap<>(stat);
            warning.put("thresholdDays", threshold);
            warning.put("startDate", startDate);
            warning.put("endDate", endDate);
            warning.put("noticeSent", sent);
            warnings.add(warning);
        }
        return warnings;
    }

    @Override
    public List<Map<String, Object>> listAbsentWarnings(int days) {
        int window = days <= 0 ? ABSENT_WINDOW_DAYS : Math.min(days, 90);
        LocalDate endDate = LocalDate.now(BUSINESS_ZONE);
        return jdbcTemplate.queryForList(
                "SELECT w.warning_id warningId, w.user_id userId, w.absent_days absentDays, " +
                        "w.threshold_days thresholdDays, w.stat_start_date startDate, w.stat_end_date endDate, " +
                        "w.notice_id noticeId, w.notice_sent noticeSent, w.create_time createTime, " +
                        "COALESCE(u.user_realname, u.user_name) realName, u.user_name userName, " +
                        "COALESCE(d.dept_name, '-') deptName " +
                        "FROM aoa_attendance_warning w JOIN aoa_user u ON u.user_id = w.user_id " +
                        "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
                        "WHERE w.stat_end_date >= ? ORDER BY w.stat_end_date DESC, w.absent_days DESC LIMIT 50",
                Date.valueOf(endDate.minusDays(window)));
    }

    /** 工作日上下班均未打卡，且当天未登记请假 → 记为旷工 */
    private boolean isAbsentRecord(Attend record) {
        if (record == null) return true;
        if (record.getHolidayDays() != null && record.getHolidayDays() > 0) return false;
        return isBlank(record.getAmTime()) && isBlank(record.getPmTime());
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private Attend buildAbsentRecord(Long userId, LocalDate date) {
        Attend attend = new Attend();
        attend.setUserId(userId);
        attend.setAttendDate(date);
        attend.setMonthOfyear(date.format(DateTimeFormatter.ofPattern("yyyy-MM")));
        attend.setWeekOfday(weekName(date));
        attend.setIp("127.0.0.1");
        attend.setStatusKey(STATUS_ABSENT);
        attend.setAmStatusKey(STATUS_ABSENT);
        attend.setPmStatusKey(STATUS_ABSENT);
        attend.setRemark("工作日上下班均未打卡，系统判定为旷工");
        return attend;
    }

    /** 统计窗口内每位员工的旷工天数（无记录的工作日同样计入旷工） */
    private List<Map<String, Object>> absentStats(LocalDate startDate, LocalDate endDate) {
        Set<Integer> workDays = parseWorkDays(getAttendanceSetting().getWorkDays());
        List<Long> userIds = attendableUserIds();
        Map<Long, Map<LocalDate, Attend>> records = new HashMap<>();
        if (!userIds.isEmpty()) {
            LambdaQueryWrapper<Attend> qw = new LambdaQueryWrapper<>();
            qw.in(Attend::getUserId, userIds)
              .ge(Attend::getAttendDate, startDate)
              .le(Attend::getAttendDate, endDate);
            for (Attend record : attendMapper.selectList(qw)) {
                records.computeIfAbsent(record.getUserId(), key -> new HashMap<>())
                        .put(record.getAttendDate(), record);
            }
        }
        Map<Long, String[]> userMeta = userMeta(userIds);
        List<Map<String, Object>> stats = new ArrayList<>();
        for (Long userId : userIds) {
            int absentDays = 0;
            LocalDate cursor = startDate;
            while (!cursor.isAfter(endDate)) {
                if (workDays.contains(cursor.getDayOfWeek().getValue())) {
                    Attend record = records.getOrDefault(userId, Collections.emptyMap()).get(cursor);
                    if (isAbsentRecord(record)) absentDays++;
                }
                cursor = cursor.plusDays(1);
            }
            if (absentDays == 0) continue;
            String[] meta = userMeta.getOrDefault(userId, new String[]{"未知用户", "-"});
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", userId);
            row.put("realName", meta[0]);
            row.put("userName", meta[1]);
            row.put("deptName", meta[2]);
            row.put("absentDays", absentDays);
            stats.add(row);
        }
        stats.sort((left, right) -> Integer.compare((int) right.get("absentDays"), (int) left.get("absentDays")));
        return stats;
    }

    /** 参与考勤的员工（在职、非系统管理员） */
    private List<Long> attendableUserIds() {
        return jdbcTemplate.queryForList(
                "SELECT u.user_id FROM aoa_user u LEFT JOIN aoa_role_ r ON r.role_id = u.role_id " +
                        "WHERE u.user_isoffice = 1 AND u.account_status = 'ACTIVE' " +
                        "AND COALESCE(r.role_code, '') <> 'SYS_ADMIN' ORDER BY u.user_id", Long.class);
    }

    /** 人事专员账号（主角色或附加角色为 HR_SPECIALIST） */
    private List<Long> hrUserIds() {
        return jdbcTemplate.queryForList(
                "SELECT DISTINCT u.user_id FROM aoa_user u " +
                        "LEFT JOIN aoa_role_ r ON r.role_id = u.role_id " +
                        "LEFT JOIN aoa_user_role ur ON ur.user_id = u.user_id AND ur.is_active = 1 " +
                        "LEFT JOIN aoa_role_ r2 ON r2.role_id = ur.role_id " +
                        "WHERE u.account_status = 'ACTIVE' " +
                        "AND (r.role_code = ? OR r2.role_code = ?) ORDER BY u.user_id",
                Long.class, HR_SPECIALIST_ROLE, HR_SPECIALIST_ROLE);
    }

    private Long systemAdminId() {
        List<Long> ids = jdbcTemplate.queryForList(
                "SELECT u.user_id FROM aoa_user u LEFT JOIN aoa_role_ r ON r.role_id = u.role_id " +
                        "WHERE u.account_status = 'ACTIVE' AND r.role_code = 'SYS_ADMIN' " +
                        "ORDER BY u.user_id LIMIT 1", Long.class);
        return ids.isEmpty() ? null : ids.get(0);
    }

    /** userId -> {姓名, 登录名, 部门} */
    private Map<Long, String[]> userMeta(List<Long> userIds) {
        Map<Long, String[]> meta = new HashMap<>();
        if (userIds == null || userIds.isEmpty()) return meta;
        String placeholders = String.join(",", Collections.nCopies(userIds.size(), "?"));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT u.user_id userId, COALESCE(u.user_realname, u.user_name) realName, " +
                        "u.user_name userName, COALESCE(d.dept_name, '-') deptName " +
                        "FROM aoa_user u LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
                        "WHERE u.user_id IN (" + placeholders + ")", userIds.toArray());
        for (Map<String, Object> row : rows) {
            meta.put(number(row.get("userId")), new String[]{
                    String.valueOf(row.get("realName")),
                    String.valueOf(row.get("userName")),
                    String.valueOf(row.get("deptName"))});
        }
        return meta;
    }

    private boolean alreadyWarned(long userId, LocalDate endDate) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_attendance_warning WHERE user_id = ? AND stat_end_date = ?",
                Long.class, userId, Date.valueOf(endDate));
        return count != null && count > 0;
    }

    private void saveWarning(long userId, int absentDays, int threshold, LocalDate startDate,
                             LocalDate endDate, boolean sent) {
        jdbcTemplate.update(
                "INSERT INTO aoa_attendance_warning(user_id, absent_days, threshold_days, stat_start_date, " +
                        "stat_end_date, notice_sent, create_time) VALUES (?, ?, ?, ?, ?, ?, NOW()) " +
                        "ON DUPLICATE KEY UPDATE absent_days = VALUES(absent_days), " +
                        "threshold_days = VALUES(threshold_days), notice_sent = VALUES(notice_sent)",
                userId, absentDays, threshold, Date.valueOf(startDate), Date.valueOf(endDate), sent ? 1 : 0);
        if (!sent) {
            log.warn("员工 {} 旷工 {} 天已记录，但预警通知下发失败", userId, absentDays);
        }
    }

    private boolean publishWarningNotice(Long publisherId, List<Long> hrUserIds, String title, String content) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("noticeTitle", title);
        params.put("noticeContent", content);
        params.put("typeId", WARNING_NOTICE_TYPE);
        params.put("statusId", NOTICE_STATUS_PUBLISHED);
        params.put("noticeUrgent", true);
        params.put("targetUserIds", hrUserIds);
        try {
            R<Void> result = noticeClient.publishNotice(publisherId, params);
            return result != null && result.isSuccess();
        } catch (Exception exception) {
            log.error("旷工预警通知下发失败: {}", title, exception);
            return false;
        }
    }

    private String buildWarningContent(Map<String, Object> stat, LocalDate startDate, LocalDate endDate,
                                       int threshold) {
        return "<p>员工 <b>" + stat.get("realName") + "</b>（" + stat.get("deptName") + "）在 "
                + startDate + " 至 " + endDate + " 期间累计旷工 <b>" + stat.get("absentDays")
                + "</b> 天，已达到预警阈值 " + threshold + " 天。</p>"
                + "<p>请及时核实该员工出勤情况并按考勤制度处理。</p>";
    }

    // ==================== 定位未校验核验（人事专员核验，系统管理员只读） ====================

    /** 核验单列表字段 */
    private static final String VERIFY_SELECT_SQL =
            "SELECT v.verify_id verifyId, v.attends_id attendsId, v.user_id userId, u.user_name userName, " +
                    "u.user_realname userRealname, d.dept_name deptName, v.attend_date attendDate, " +
                    "v.punch_type punchType, v.punch_time punchTime, v.reason reason, " +
                    "v.distance_meters distanceMeters, v.accuracy accuracy, v.status status, " +
                    "v.hr_user_id hrUserId, v.hr_user_name hrUserName, v.hr_time hrTime, " +
                    "v.hr_opinion hrOpinion, v.create_time createTime ";

    @Override
    public PageResult<Map<String, Object>> verifyPage(long current, long size, Long userId, String userName,
                                                      String startDate, String endDate, String status, Long requesterId) {
        // 人事专员与系统管理员都有 read 权限，两边都能看到未校验明细
        permissionGuard.require(requesterId, "attendance:verify:read");
        long page = Math.max(1, current);
        long limit = Math.min(Math.max(1, size), 100);
        StringBuilder join = new StringBuilder(
                "FROM aoa_attendance_verify v JOIN aoa_user u ON u.user_id = v.user_id " +
                        "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id ");
        StringBuilder where = new StringBuilder("WHERE 1=1 ");
        List<Object> args = new ArrayList<>();
        if (userId != null) {
            where.append("AND v.user_id = ? ");
            args.add(userId);
        }
        if (trimString(userName) != null) {
            where.append("AND (u.user_name LIKE ? OR u.user_realname LIKE ?) ");
            args.add("%" + userName.trim() + "%");
            args.add("%" + userName.trim() + "%");
        }
        LocalDate from = parseDate(startDate);
        if (from != null) {
            where.append("AND v.attend_date >= ? ");
            args.add(Date.valueOf(from));
        }
        LocalDate to = parseDate(endDate);
        if (to != null) {
            where.append("AND v.attend_date <= ? ");
            args.add(Date.valueOf(to));
        }
        if (trimString(status) != null) {
            where.append("AND v.status = ? ");
            args.add(status.trim());
        }
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) " + join + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add((page - 1) * limit);
        pageArgs.add(limit);
        // 待核验优先，挂得越久越靠前
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(VERIFY_SELECT_SQL + join + where +
                " ORDER BY (v.status = 'PENDING') DESC, v.create_time ASC LIMIT ?, ?", pageArgs.toArray());
        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        for (Map<String, Object> row : rows) {
            row.put("punchTypeName", AttendanceVerify.PUNCH_PM.equals(row.get("punchType")) ? "下班" : "上班");
            row.put("statusName", verifyStatusName(row.get("status")));
            long pending = pendingDays(row.get("createTime"), today);
            row.put("pendingDays", pending);
            row.put("overdueDays", Math.max(0, pending - verifyOverdueDays));
        }
        return PageResult.of(rows, total == null ? 0L : total, page, limit);
    }

    @Override
    public Map<String, Object> verifyStats(Long requesterId) {
        permissionGuard.require(requesterId, "attendance:verify:read");
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("pendingCount", countVerify(AttendanceVerify.STATUS_PENDING));
        stats.put("passedCount", countVerify(AttendanceVerify.STATUS_PASSED));
        stats.put("rejectedCount", countVerify(AttendanceVerify.STATUS_REJECTED));
        Long overdue = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM aoa_attendance_verify " +
                        "WHERE status = ? AND create_time < DATE_SUB(NOW(), INTERVAL ? DAY)",
                Long.class, AttendanceVerify.STATUS_PENDING, verifyOverdueDays);
        stats.put("overdueCount", overdue == null ? 0L : overdue);
        stats.put("overdueDays", verifyOverdueDays);
        return stats;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> verifyHandle(Map<String, Object> payload, Long requesterId) {
        // 系统管理员没有 handle 权限，走到这里会被权限守卫挡下：只看不办
        permissionGuard.require(requesterId, "attendance:verify:handle");
        Long verifyId = payloadLong(payload, "verifyId");
        if (verifyId == null) throw new BusinessException("请选择要核验的记录");
        String result = trimString(payload.get("result"));
        if (!"PASS".equals(result) && !"REJECT".equals(result)) {
            throw new BusinessException("核验结果只能是通过或不通过");
        }
        String opinion = trimString(payload.get("opinion"));
        boolean pass = "PASS".equals(result);
        if (!pass && opinion == null) {
            throw new BusinessException("核验不通过时必须填写意见，便于追溯与员工申诉");
        }
        AttendanceVerify verify = verifyMapper.selectById(verifyId);
        if (verify == null) throw new BusinessException("核验单不存在或已被删除");
        if (!AttendanceVerify.STATUS_PENDING.equals(verify.getStatus())) {
            throw new BusinessException("该核验单已处理，不能重复操作");
        }

        // 这里必须写全限定名：文件里 import 的是 java.sql.Date，简写会撞上
        java.util.Date now = new java.util.Date();
        String operatorName = findUpdaterName(requesterId);
        verify.setStatus(pass ? AttendanceVerify.STATUS_PASSED : AttendanceVerify.STATUS_REJECTED);
        verify.setHrUserId(requesterId);
        verify.setHrUserName(operatorName);
        verify.setHrTime(now);
        verify.setHrOpinion(opinion);
        verify.setHandledAt(now);
        verifyMapper.updateById(verify);

        boolean noticeSent = true;
        Attend attend = attendMapper.selectById(verify.getAttendsId());
        if (attend != null) {
            if (pass) {
                appendRemark(attend, "人事核验通过（" + operatorName + "）");
                attendMapper.updateById(attend);
            } else {
                // 这次打卡作废并计缺卡，原始打卡时间留在核验单里备查
                String punchTime = AttendanceVerify.PUNCH_PM.equals(verify.getPunchType())
                        ? attend.getPmTime() : attend.getAmTime();
                if (AttendanceVerify.PUNCH_PM.equals(verify.getPunchType())) {
                    attend.setPmTime(null);
                    attend.setPmStatusKey(STATUS_MISSING);
                } else {
                    attend.setAmTime(null);
                    attend.setAmStatusKey(STATUS_MISSING);
                }
                recomputeStatusAfterReject(attend);
                appendRemark(attend, "人事核验未通过，原打卡 " + (punchTime == null ? "无" : punchTime)
                        + " 已计缺卡（" + operatorName + "）");
                // updateById 会跳过 null 字段，清掉打卡时间必须显式 set，否则统计里的缺卡数不会增加
                LambdaUpdateWrapper<Attend> uw = new LambdaUpdateWrapper<>();
                uw.eq(Attend::getAttendsId, attend.getAttendsId());
                uw.set(Attend::getAmTime, attend.getAmTime());
                uw.set(Attend::getAmStatusKey, attend.getAmStatusKey());
                uw.set(Attend::getPmTime, attend.getPmTime());
                uw.set(Attend::getPmStatusKey, attend.getPmStatusKey());
                uw.set(Attend::getStatusKey, attend.getStatusKey());
                uw.set(Attend::getRemark, attend.getRemark());
                attendMapper.update(null, uw);
            }
        }
        if (!pass) {
            noticeSent = notifyVerifyRejected(verify, operatorName, opinion);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("verifyId", verifyId);
        res.put("status", verify.getStatus());
        res.put("statusName", verifyStatusName(verify.getStatus()));
        res.put("noticeSent", noticeSent);
        return res;
    }

    /**
     * 打卡定位未校验时建单，交给人事专员核验。同一条打卡只建一次（唯一键兜底）。
     * 建单失败只记日志不影响打卡结果——核验流程不能反过来卡住正常打卡。
     */
    private void createVerifyTaskIfNeeded(Attend attend, LocationCheck check, LocationConfig config, String punchType) {
        if (attend == null || attend.getAttendsId() == null || check == null || config == null) return;
        if (!config.enabled() || check.verified()) return;
        try {
            jdbcTemplate.update(
                    "INSERT INTO aoa_attendance_verify(attends_id, user_id, attend_date, punch_type, punch_time, " +
                            "reason, distance_meters, accuracy, status) VALUES (?,?,?,?,?,?,?,?,?)",
                    attend.getAttendsId(), attend.getUserId(), Date.valueOf(attend.getAttendDate()), punchType,
                    AttendanceVerify.PUNCH_PM.equals(punchType) ? attend.getPmTime() : attend.getAmTime(),
                    check.note(),
                    check.distanceMeters() == null ? null : (int) Math.round(check.distanceMeters()),
                    check.accuracy() == null ? null : (int) Math.round(check.accuracy()),
                    AttendanceVerify.STATUS_PENDING);
        } catch (DuplicateKeyException ignored) {
            // 这条打卡已经建过单了，保持原样
        } catch (Exception exception) {
            log.error("创建定位核验单失败 attendsId={}", attend.getAttendsId(), exception);
        }
    }

    /**
     * 核验未通过后重算当日汇总状态。
     * 计缺卡的那一侧等价于"没有这次打卡"，直接复用 calcStatusKey（与导入、手动新增同一口径）：
     * 任一侧缺卡 → 13 缺卡；否则迟到优先于早退；都正常才是正常。
     */
    private void recomputeStatusAfterReject(Attend attend) {
        Integer amStatus = Objects.equals(attend.getAmStatusKey(), STATUS_MISSING) ? null : attend.getAmStatusKey();
        Integer pmStatus = Objects.equals(attend.getPmStatusKey(), STATUS_MISSING) ? null : attend.getPmStatusKey();
        attend.setStatusKey(calcStatusKey(amStatus, pmStatus));
    }

    /** 核验未通过：通知员工本人该次打卡已计缺卡，引导走补卡 */
    private boolean notifyVerifyRejected(AttendanceVerify verify, String operatorName, String opinion) {
        Long publisherId = systemAdminId();
        if (publisherId == null) publisherId = verify.getHrUserId();
        if (publisherId == null) return false;
        String punchName = AttendanceVerify.PUNCH_PM.equals(verify.getPunchType()) ? "下班" : "上班";
        StringBuilder content = new StringBuilder();
        // 打卡时间形如 yyyy-MM-dd HH:mm:ss，正文已经有日期了，这里只留时分秒
        content.append("您 ").append(verify.getAttendDate()).append(" 的").append(punchName).append("打卡（")
                .append(timeOnly(verify.getPunchTime())).append("）未通过人事核验，")
                .append("该次打卡已计为缺卡。");
        if (verify.getReason() != null) content.append("未校验原因：").append(verify.getReason()).append("。");
        content.append("核验人：").append(operatorName == null ? "人事专员" : operatorName).append("。");
        if (opinion != null) content.append("核验意见：").append(opinion).append("。");
        content.append("如需更正，请在 30 天内提交补卡申请。");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("noticeTitle", "打卡核验未通过：" + verify.getAttendDate() + " " + punchName + "打卡");
        params.put("noticeContent", content.toString());
        params.put("typeId", WARNING_NOTICE_TYPE);
        params.put("statusId", NOTICE_STATUS_PUBLISHED);
        params.put("noticeUrgent", true);
        params.put("targetUserIds", Collections.singletonList(verify.getUserId()));
        try {
            R<Void> result = noticeClient.publishNotice(publisherId, params);
            return result != null && result.isSuccess();
        } catch (Exception exception) {
            log.error("打卡核验未通过通知下发失败: verifyId={}", verify.getVerifyId(), exception);
            return false;
        }
    }

    /** 打卡时间存的是 yyyy-MM-dd HH:mm:ss，取时间部分；取不到就原样返回 */
    private String timeOnly(String punchTime) {
        if (punchTime == null) return "无";
        int sep = punchTime.indexOf(' ');
        return sep > 0 ? punchTime.substring(sep + 1) : punchTime;
    }

    /** 把 yyyy-MM-dd HH:mm:ss 形式的打卡时间转成当天时刻，取不到返回 null */
    private LocalTime parseTimestampTime(String timestamp) {
        if (!StringUtils.hasText(timestamp)) return null;
        try {
            return LocalTime.parse(timeOnly(timestamp));
        } catch (DateTimeParseException exception) {
            return null;
        }
    }

    private long countVerify(String status) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_attendance_verify WHERE status = ?", Long.class, status);
        return count == null ? 0L : count;
    }

    /** 核验单从创建到今天的挂起天数 */
    private long pendingDays(Object createTime, LocalDate today) {
        if (createTime == null) return 0;
        LocalDate created;
        if (createTime instanceof Timestamp timestamp) {
            created = timestamp.toLocalDateTime().toLocalDate();
        } else if (createTime instanceof java.util.Date date) {
            created = new Timestamp(date.getTime()).toLocalDateTime().toLocalDate();
        } else {
            return 0;
        }
        return Math.max(0, ChronoUnit.DAYS.between(created, today));
    }

    private String verifyStatusName(Object status) {
        if (status == null) return "未知";
        return switch (status.toString()) {
            case AttendanceVerify.STATUS_PENDING -> "待核验";
            case AttendanceVerify.STATUS_PASSED -> "核验通过";
            case AttendanceVerify.STATUS_REJECTED -> "核验未通过";
            default -> "未知";
        };
    }
}
