package com.zl.d74.workflow.observ;

import com.zl.d74.workflow.observ.ObservSource;
import com.zl.d74.workflow.observ.ObservTraceAxis;
import com.zl.d74.workflow.observ.ObservTrack;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 单轨可观测记录（D74 核心契约，封闭 record，禁以无约束 {@code Map} 代替）。
 *
 * <p><b>承载主题四项字段</b>：TraceId（{@link #traceId()}）／步骤名称（{@link #stepName()}）／
 * 耗时（{@link #elapsedMillis()}）／状态（{@link #statusCode()} ＋ {@link #failureCode()}）／
 * 安全审计字段（{@link #tenantId()}／{@link #userId()}／{@link #identityFromServer()}／
 * {@link #summaryMasked()}）。取值口径逐轴由 {@link ObservTrack} 声明，本类只做形态守卫。</p>
 *
 * <p><b>守卫为什么在本代自建而不复用 {@code LogMaskingUtils}</b>：本类守卫的是
 * 「关联键的形态」与「占位口径」，不是脱敏规则；脱敏行为面唯一权威仍是
 * {@code com.zl.d74.logging.LogMaskingUtils}（DEC-08），本代只调用、不复刻。</p>
 *
 * @param track             轨名（封闭集）
 * @param traceId           关联 TraceId；直轴必须非空，二跳轴允许空串（表示须经桥接键反查）
 * @param axis              关联轴形态，必须与 {@code track.traceAxis()} 同值
 * @param runId             运行 ID；无则空串（{@link #NO_ID}）
 * @param tenantId          租户（硬边界，禁空）
 * @param userId            用户；该轨库面无 {@code user_id} 列时为空串
 * @param stepName          步骤名称，取值口径见 {@link ObservTrack#stepNameSource()}
 * @param elapsedMillis     耗时（毫秒）；该轨无耗时轴时为 {@link #NO_DURATION}
 * @param sequence          序号（{@code step_seq}／{@code attempt_no}）；无序号轴时为 {@link #NO_SEQUENCE}
 * @param statusCode        状态码，权威封闭枚举见 {@link ObservTrack#statusAxis()}
 * @param failureCode       失败机读码；无失败为空串（对齐在册 {@code NO_FAILURE} 口径）
 * @param identityFromServer 身份是否来自服务端可信凭据（{@code AuthContext} 侧），false 即判红
 * @param summaryMasked     该轨摘要是否已经过脱敏口；有失败码却未脱敏即判红
 * @param source            数据来源（R1 新增，任务书 P1-2）；真实与夹具禁同轨混桶
 */
public record ObservRecord(ObservTrack track,
                           String traceId,
                           ObservTraceAxis axis,
                           String runId,
                           String tenantId,
                           String userId,
                           String stepName,
                           long elapsedMillis,
                           int sequence,
                           String statusCode,
                           String failureCode,
                           boolean identityFromServer,
                           boolean summaryMasked,
                           ObservSource source) {

    /** 无耗时轴占位（与「耗时为 0」严格区分，禁以 0 冒充缺失）。 */
    public static final long NO_DURATION = -1L;

    /** 无序号轴占位（与「序号 1」严格区分）。 */
    public static final int NO_SEQUENCE = -1;

    /** 无失败占位，对齐 {@code WorkflowRunRecorder.NO_FAILURE}／{@code MybatisMainlineStepRepository.NO_FAILURE}。 */
    public static final String NO_FAILURE = "";

    /** 无标识占位（库面 {@code failure_code} 空串口径的镜像）。 */
    public static final String NO_ID = "";

    /** 本代生成 TraceId 的形态：32 位小写十六进制（{@code TraceIdFilter} 去横线 UUID）。 */
    public static final Pattern TRACE_HEX32 = Pattern.compile("^[0-9a-f]{32}$");

    /** 上游可透传的带前缀形态（如 {@code WFR-}／{@code WFS-}／业务侧 {@code REQ-} 前缀）。 */
    public static final Pattern TRACE_PREFIXED = Pattern.compile("^[A-Z][A-Z0-9_]{1,10}-[0-9a-fA-Z]{8,64}$");

    /** 与在册 {@code LogMaskingUtils.SAFE_REQUEST_ID} 同向的宽松安全形态，长度上界取 {@code requestIdMaxLength=64}。 */
    public static final Pattern TRACE_SAFE_LOOSE = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$");

    /**
     * 紧凑构造器：逐轴守卫。任何违约一律抛带 {@code WF_OBS_REJECT_} 前缀的机读码，
     * 使台账与测试能按前缀断言（与在册 {@code WF_RUN_REJECT_IDENTITY_BLANK} 同一命名法）。
     */
    public ObservRecord {
        Objects.requireNonNull(track, "WF_OBS_REJECT_TRACK: track 不可为 null");
        Objects.requireNonNull(axis, "WF_OBS_REJECT_AXIS: axis 不可为 null");
        Objects.requireNonNull(source, "WF_OBS_REJECT_SOURCE: source 不可为 null");
        if (axis != track.traceAxis()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_AXIS: 轨 " + track.name()
                    + " 的在册关联轴为 " + track.traceAxis().name() + "，实=" + axis.name());
        }
        traceId = traceId == null ? NO_ID : traceId;
        if (axis.requiresTraceId() && traceId.isBlank()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_TRACE_BLANK: 直轴轨 " + track.name()
                    + " 不得落空 TraceId（禁匿名轨迹，同 WorkflowRunRecorder 口径）");
        }
        if (!traceId.isEmpty() && shapeOf(traceId) == TraceShape.FOREIGN) {
            throw new IllegalArgumentException("WF_OBS_REJECT_TRACE_FORM: TraceId 形态非法（含空白/控制符/非安全字符），实长度="
                    + traceId.length());
        }
        runId = runId == null ? NO_ID : runId;
        userId = userId == null ? NO_ID : userId;
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_IDENTITY_BLANK: tenantId 不可为空，轨=" + track.name());
        }
        if (stepName == null || stepName.isBlank()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_STEP_NAME: 步骤名不可为空，轨=" + track.name());
        }
        if (elapsedMillis != NO_DURATION && elapsedMillis < 0) {
            throw new IllegalArgumentException("WF_OBS_REJECT_DURATION: 耗时必须 >= 0 或用 NO_DURATION，实="
                    + elapsedMillis + "，轨=" + track.name());
        }
        if (elapsedMillis == NO_DURATION && track.durationBearing()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_DURATION_MISSING: 轨 " + track.name()
                    + " 在册带耗时轴，禁以缺省占位绕过耗时记录");
        }
        if (elapsedMillis != NO_DURATION && !track.durationBearing()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_DURATION_FOREIGN: 轨 " + track.name()
                    + " 在册无耗时轴，禁伪造耗时");
        }
        if (sequence != NO_SEQUENCE && sequence < 1) {
            throw new IllegalArgumentException("WF_OBS_REJECT_SEQUENCE: 序号必须 >= 1 或用 NO_SEQUENCE，实=" + sequence);
        }
        if (sequence == NO_SEQUENCE && track.sequenceBearing()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_SEQUENCE_MISSING: 轨 " + track.name()
                    + " 在册带序号轴，禁以缺省占位绕过轮数记录");
        }
        if (sequence != NO_SEQUENCE && !track.sequenceBearing()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_SEQUENCE_FOREIGN: 轨 " + track.name()
                    + " 在册无序号轴，禁伪造轮数");
        }
        if (statusCode == null || statusCode.isBlank()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_STATUS_BLANK: 状态码不可为空，轨=" + track.name());
        }
        failureCode = failureCode == null ? NO_FAILURE : failureCode;
    }

    /**
     * 十三参便利构造器（R1 保留）。现存调用点全部位于测试夹具与内存链，
     * 故缺省来源为 {@link ObservSource#FIXTURE}；真实臂一律走 {@link #runtime} 工厂，
     * 禁经本口把夹具数据标成真实数据（OS 结构闸族逐枚断言）。
     */
    public ObservRecord(ObservTrack track, String traceId, ObservTraceAxis axis, String runId,
                        String tenantId, String userId, String stepName, long elapsedMillis,
                        int sequence, String statusCode, String failureCode,
                        boolean identityFromServer, boolean summaryMasked) {
        this(track, traceId, axis, runId, tenantId, userId, stepName, elapsedMillis, sequence,
                statusCode, failureCode, identityFromServer, summaryMasked, ObservSource.FIXTURE);
    }

    /**
     * 真实来源工厂（{@code RuntimeObservationAdapter} 的唯一出数口）。
     *
     * <p>与规范构造器的差异只有两处：关联轴由轨册单点决定（调用方无从填错形态），
     * 以及来源必须是 {@link ObservSource#RUNTIME}／{@link ObservSource#MOCK}。
     * 填 {@link ObservSource#FIXTURE} 直接拒——"夹具冒充真实"在本代是构造期不可达状态，
     * 而不是靠测试事后追认。</p>
     */
    public static ObservRecord runtime(ObservTrack track, String traceId, String runId, String tenantId,
                                       String userId, String stepName, long elapsedMillis, int sequence,
                                       String statusCode, String failureCode, boolean identityFromServer,
                                       boolean summaryMasked, ObservSource source) {
        if (source == null || !source.fromRealPipeline()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_SOURCE_RUNTIME: 真实臂工厂禁填夹具来源，实="
                    + (source == null ? "null" : source.name()));
        }
        return new ObservRecord(track, traceId, track.traceAxis(), runId, tenantId, userId, stepName,
                elapsedMillis, sequence, statusCode, failureCode, identityFromServer, summaryMasked, source);
    }

    /** TraceId 形态四态（封闭集，供跨轨关联判定与交付物分栏）。 */
    public enum TraceShape {
        /** 本代 {@code TraceIdFilter} 自生的 32 位小写十六进制。 */
        HEX32,
        /** 上游透传的带前缀安全形态。 */
        PREFIXED,
        /** 安全但非上述两形的宽松形态（外部系统短关联号）。 */
        LOOSE,
        /** 含空白／控制符／非安全字符——本代构造期即拒收。 */
        FOREIGN
    }

    /**
     * 现算指定 TraceId 的形态（静态口：紧凑构造器体内字段尚未赋值，必须走本口，
     * 否则触发 {@code this.traceId} 为 null 的 NPE——本轮实测踩过一次，登记为死路）。
     */
    public static TraceShape shapeOf(String value) {
        if (value == null || value.isEmpty()) {
            return TraceShape.FOREIGN;
        }
        if (TRACE_HEX32.matcher(value).matches()) {
            return TraceShape.HEX32;
        }
        if (TRACE_PREFIXED.matcher(value).matches()) {
            return TraceShape.PREFIXED;
        }
        return TRACE_SAFE_LOOSE.matcher(value).matches() ? TraceShape.LOOSE : TraceShape.FOREIGN;
    }

    /** 本记录 TraceId 的形态（空串返回 {@link TraceShape#FOREIGN}，由账本按缺轴处理）。 */
    public TraceShape traceShape() {
        return shapeOf(traceId);
    }

    /** 是否携带失败（空串口径＝无失败，对齐库面）。 */
    public boolean failed() {
        return !NO_FAILURE.equals(failureCode);
    }

    /** 该记录是否带真实耗时观测。 */
    public boolean hasDuration() {
        return elapsedMillis != NO_DURATION;
    }

    /** 该记录是否带序号观测。 */
    public boolean hasSequence() {
        return sequence != NO_SEQUENCE;
    }

    /** 该轨是否已按在册口径落 {@code user_id}（库面无该列的轨返回 false，属事实非缺陷）。 */
    public boolean carriesUserAxis() {
        return !NO_ID.equals(userId);
    }

    /** 来源是否出自真实链路（真库／真实台账／容器桩落库），夹具返回 false。 */
    public boolean fromRealPipeline() {
        return source.fromRealPipeline();
    }

    /**
     * 单行渲染（交付物用）。顺序＝轨｜TraceId｜run｜步骤名｜耗时｜序号｜状态｜失败码｜身份｜脱敏｜租户｜用户｜来源，
     * 与 {@code observability-sample.md} 表头逐字同序（R1 末列增"来源"）。
     */
    public String toRow() {
        return "| " + track.cnLabel()
                + " | `" + (traceId.isEmpty() ? "（经 " + track.bridgeKey() + " 二跳）" : traceId) + "`"
                + " | " + (runId.isEmpty() ? "—" : "`" + runId + "`")
                + " | " + stepName
                + " | " + (hasDuration() ? elapsedMillis + " ms" : "无耗时轴")
                + " | " + (hasSequence() ? String.valueOf(sequence) : "无序数轴")
                + " | " + statusCode
                + " | " + (failed() ? "`" + failureCode + "`" : "—")
                + " | " + (identityFromServer ? "服务端可信" : "客户端自报")
                + " | " + (summaryMasked ? "已脱敏" : "未脱敏")
                + " | " + tenantId + " | " + (userId.isEmpty() ? "—" : userId)
                + " | " + source.cnLabel() + " |";
    }
}
