package com.zl.d72.tool.draft;

import com.zl.d72.tool.ToolCatalogLoader;
import com.zl.d72.tool.draft.TicketDraftDecision;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.regex.Pattern;

/**
 * 工单草稿幂等键工厂（任务书 §7.1 N1、§6.2 键构成、§6.4 边界）。
 *
 * <p><b>为什么单独成件</b>：幂等键是「同一业务事实只允许存在一份」这件事的<b>唯一判据源</b>。
 * 一旦键公式散落在适配器/仓储/测试三处各写一遍，就会出现「测试绿但线上不同键」的经典漂移
 * （D50 已在本仓抓到同类形态：{@code chainBudgetMillis} 声明与生效面脱节）。故本类是
 * 键的<b>单一权威</b>，适配器只许调用本类，测试只许用本类复算。</p>
 *
 * <p><b>键公式（任务书 §6.2 原文口径）</b></p>
 * <pre>
 * idempotencyKey = "DR-" + SHA-256(
 *       tenantId + "|" + actorUserId + "|"          // 服务端可信身份轴
 *     + deviceIdentifier + "|" + faultCode + "|"    // 业务键轴
 *     + faultWindowBucket                           // 故障窗口轴
 *   ).hex.substring(0, 32)
 * </pre>
 *
 * <p><b>三不掺</b>（任务书 §6.2 约束 1/2 与 §13-6）：
 * 不掺 {@code traceId}/{@code requestId}（每调用新 UUID，掺入即永不复发，D50 已证「三上限
 * 形同虚设」的同构教训）；不掺请求体自报身份（{@code AuthContext} 只由服务端过滤器构建，
 * 请求体内 {@code userId/tenantId} 一律不参与）；不掺 {@code now()}（缺 {@code faultOccurredAt}
 * 即判参数非法，禁悄悄造一个时间——本仓 {@code UnitTyping} 已有「禁 now()」先例）。</p>
 *
 * <p><b>哈希前校验</b>（任务书 §6.4-6）：参与哈希的 {@code deviceIdentifier}/{@code faultCode}
 * 必须先过与 schema 同形的 {@code pattern}/{@code maxLength}。不做这层，键的字符集就等于
 * 调用方可控字符串，{@code |} 分隔符可被注入从而构造碰撞（"A|B" 与 "A"+"|B" 同串）。</p>
 *
 * <p>本类无状态、纯函数、线程安全（并发族的正确性不依赖本类任何缓存——任务书 §10.4
 * 冲突一条款 (a)：内存 map 只可为快速路径，正确性必须只依赖库层唯一键）。</p>
 */
public final class TicketDraftIdempotencyPolicy {

    /** 键前缀（任务书 §6.2-3）：与 D48/D49 的会话候选前缀 {@code CAND-} 显式区分，禁同形。 */
    public static final String KEY_PREFIX = "DR-";

    /** 哈希体长度（取 SHA-256 hex 前 32 位）。 */
    public static final int KEY_BODY_LENGTH = 32;

    /** 键全长上限＝列宽 {@code VARCHAR(64)}（3 + 32 = 35，留库层余量）。 */
    public static final int KEY_MAX_LENGTH = 64;

    /** 轴分隔符（禁出现在业务字段字符集内，见 {@link #DEVICE_PATTERN}／{@link #FAULT_CODE_PATTERN}）。 */
    public static final char AXIS_SEPARATOR = '|';

    // ==== 窗口轴取值（任务书 §14 D-04 已批：默认 1 小时，越界即启动失败） ====

    /** 故障窗口毫秒默认值＝3600000（1 h）。 */
    public static final long WINDOW_MILLIS_DEFAULT = 3_600_000L;
    /** 窗口下界＝60000（1 min）；小于它即「按分钟去重」，同一故障在人工填报间隔内会被拆成多行。 */
    public static final long WINDOW_MILLIS_MIN = 60_000L;
    /** 窗口上界＝86400000（24 h）；大于它即跨日合并，故障窗口语义失真。 */
    public static final long WINDOW_MILLIS_MAX = 86_400_000L;

    // ==== 字段边界（与 create_ticket_draft.schema.json 逐字同形，测试 T6 断言等值） ====

    /** 设备标识字符集：禁 {@code |}，禁控制字符，最长 128（＝列宽）。 */
    public static final Pattern DEVICE_PATTERN = Pattern.compile("^[A-Za-z0-9_.:-]{1,128}$");
    /** 故障码字符集：大写字母数字与 {@code . _ -}，最长 64（＝列宽）。 */
    public static final Pattern FAULT_CODE_PATTERN = Pattern.compile("^[A-Z0-9_.-]{1,64}$");
    /** 服务端身份轴字符集（{@code AuthContext} 字段实测为 ASCII 短串；禁 {@code |}）。 */
    public static final Pattern IDENTITY_PATTERN = Pattern.compile("^[A-Za-z0-9_.:-]{1,64}$");
    /** 草稿正文长度上界（＝列宽，与 schema {@code maxLength} 同值）。 */
    public static final int SYMPTOM_MAX_LENGTH = 512;

    // ==== 拒绝闸名（决策件 gate 字段唯一取值源，禁自造第五闸名） ====

    /** 放行态占位（{@code admitted=true} 时唯一合法值）。 */
    public static final String GATE_NONE = "NONE";
    /** 命中「无可信身份」闸（任务书 §6.2-1：写面必须比读面更严，直接拒）。 */
    public static final String GATE_IDENTITY = "IDENTITY";
    /** 命中「业务键字段缺失/字符集越界」闸（§6.2-2、§6.4-6）。 */
    public static final String GATE_ARGS = "ARGS";
    /** 命中「窗口参数越界」闸（§14 D-04）。 */
    public static final String GATE_WINDOW = "WINDOW";

    private TicketDraftIdempotencyPolicy() {
    }

    /**
     * 窗口分桶：{@code floorDiv(epochMillis, windowMillis)}，返回桶序号
     * （任务书 §6.2-2 与 §7.4 列注同口径）。
     *
     * <p>时区无关性来源：入参是 {@link Instant}（绝对时点），{@code toEpochMilli()} 与
     * 服务器 {@code ZoneId} 无任何关系；用 {@link Math#floorDiv} 而非 {@code /}，
     * 使 1970 年以前的负值也向下取整（禁「负数向零取整」造成边界桶抖动）。</p>
     *
     * @param faultOccurredAt 业务时点（禁服务器时钟回填，§6.4-3）
     * @param windowMillis    窗口长度，必须落在 {@value #WINDOW_MILLIS_MIN}..{@value #WINDOW_MILLIS_MAX}
     * @return 桶序号
     * @throws IllegalArgumentException 入参为 null 或窗口越界（调用方必须先经
     *                                  {@link #evaluate} 判定，禁把未校验值直接传入）
     */
    public static long bucketOf(Instant faultOccurredAt, long windowMillis) {
        if (faultOccurredAt == null) {
            throw new IllegalArgumentException("窗口桶禁以服务器时钟补位：faultOccurredAt 不得为 null");
        }
        if (windowMillis < WINDOW_MILLIS_MIN || windowMillis > WINDOW_MILLIS_MAX) {
            throw new IllegalArgumentException("窗口越界（实测=" + windowMillis + "，合法 "
                    + WINDOW_MILLIS_MIN + ".." + WINDOW_MILLIS_MAX + "）");
        }
        return Math.floorDiv(faultOccurredAt.toEpochMilli(), windowMillis);
    }

    /**
     * 键计算（纯函数，同输入必同输出——T1 可复算断言面）。
     *
     * <p>拼接序固定为「租户|用户|设备|故障码|桶序号」。<b>调用前必须已完成 {@link #evaluate}
     * 放行</b>：本方法对越界字符仍会拒（双保险），但不对「缺时间」做兜底。</p>
     *
     * @return 形如 {@code DR-} + 32 位小写 hex 的键串（长度 35 ≤ {@value #KEY_MAX_LENGTH}）
     */
    public static String keyOf(String tenantId, String actorUserId, String deviceIdentifier,
                               String faultCode, long faultWindowBucket) {
        requireAxis("tenantId", tenantId, IDENTITY_PATTERN);
        requireAxis("actorUserId", actorUserId, IDENTITY_PATTERN);
        requireAxis("deviceIdentifier", deviceIdentifier, DEVICE_PATTERN);
        requireAxis("faultCode", faultCode, FAULT_CODE_PATTERN);
        String joined = tenantId + AXIS_SEPARATOR + actorUserId + AXIS_SEPARATOR
                + deviceIdentifier + AXIS_SEPARATOR + faultCode + AXIS_SEPARATOR
                + faultWindowBucket;
        String body = ToolCatalogLoader.sha256Hex(joined).substring(0, KEY_BODY_LENGTH);
        String key = KEY_PREFIX + body;
        if (key.length() > KEY_MAX_LENGTH) {
            // 不可达分支显式留闸：列宽 VARCHAR(64)，越界即库层截断风险，禁静默
            throw new IllegalStateException("幂等键超列宽: " + key.length());
        }
        return key;
    }

    /**
     * 草稿对外标识（§7.4 注 2：{@code draft_id} 由键派生、与 {@code idempotency_key} 一一对应）。
     *
     * <p>本代实现为<b>同值</b>（键本身已含 {@code DR-} 前缀，无需二次编码）。因此
     * {@code uk_two_ticket_draft_id} 逻辑冗余——保留理由与代价见 ADR 第 5 节
     * （任务书 §14 D-08 已批「保留」）。</p>
     */
    public static String draftIdOf(String idempotencyKey) {
        if (idempotencyKey == null || !idempotencyKey.startsWith(KEY_PREFIX)
                || idempotencyKey.length() != KEY_PREFIX.length() + KEY_BODY_LENGTH) {
            throw new IllegalArgumentException("非法幂等键形态（应为 DR- + " + KEY_BODY_LENGTH + " 位 hex）");
        }
        return idempotencyKey;
    }

    /**
     * 放行判定（决策件工厂）：身份轴 → 窗口轴 → 业务键轴 依次判定，
     * <b>拒绝态必须指明命中的闸</b>（任务书 §3.4 决策件范式，构造期断言禁「拒绝但 gate=NONE」）。
     *
     * <p>判定序即优先级：无可信身份最先拒（写面比读面更严，§6.2-1），其次窗口越界
     * （配置面错误应先于参数面错误暴露），最后才是业务键缺失/越界。</p>
     *
     * @param windowMillis 生效窗口（来自 {@code ToolProperties}，非请求体）
     */
    public static TicketDraftDecision evaluate(String tenantId, String actorUserId,
                                               String deviceIdentifier, String faultCode,
                                               Instant faultOccurredAt, long windowMillis) {
        if (isBlank(tenantId) || isBlank(actorUserId)) {
            return TicketDraftDecision.rejected(GATE_IDENTITY, null,
                    "缺少服务端可信身份（tenantId/actorUserId），拒绝建键");
        }
        if (!IDENTITY_PATTERN.matcher(tenantId).matches()
                || !IDENTITY_PATTERN.matcher(actorUserId).matches()) {
            return TicketDraftDecision.rejected(GATE_IDENTITY, null,
                    "服务端身份轴字符集越界，拒绝建键");
        }
        if (windowMillis < WINDOW_MILLIS_MIN || windowMillis > WINDOW_MILLIS_MAX) {
            return TicketDraftDecision.rejected(GATE_WINDOW, null,
                    "故障窗口越界（实测=" + windowMillis + "，合法 " + WINDOW_MILLIS_MIN
                            + ".." + WINDOW_MILLIS_MAX + "）");
        }
        if (faultOccurredAt == null) {
            return TicketDraftDecision.rejected(GATE_ARGS, null,
                    "faultOccurredAt 缺失——禁以服务器时钟补位（§6.2-2）");
        }
        if (!validAxis(deviceIdentifier, DEVICE_PATTERN) || !validAxis(faultCode, FAULT_CODE_PATTERN)) {
            return TicketDraftDecision.rejected(GATE_ARGS, null,
                    "deviceIdentifier/faultCode 缺失或字符集/长度越界（哈希前必校验，§6.4-6）");
        }
        long bucket = bucketOf(faultOccurredAt, windowMillis);
        String key = keyOf(tenantId, actorUserId, deviceIdentifier, faultCode, bucket);
        return TicketDraftDecision.keyBuilt(draftIdOf(key), KEY_PREFIX);
    }

    /** 轴值合法性判定（null/空/越字符集/含分隔符 均为非法）。 */
    public static boolean validAxis(String value, Pattern pattern) {
        return value != null && pattern.matcher(value).matches();
    }

    /**
     * 业务时点解析（<b>唯一解析权威</b>：G1 的 {@code format=date-time} 判定与适配器
     * 建键必须走本法，禁两处各写一份——否则会出现「G1 放行但端口解析失败」的
     * 状态码错位（那类缺陷在 D50 已以 {@code chainBudgetMillis} 形式出现过）。
     *
     * <p>口径：接受 ISO-8601 局部时点（无偏移）与带 {@code Z}/{@code ±hh:mm} 偏移两种形态；
     * <b>无偏移字面量按 UTC 解释</b>。理由不是省事，而是可复算性——若按服务器时区解释，
     * 同一份入参在 UTC+8 与 UTC+0 两台机器上会算出不同 {@code faultWindowBucket}，
     * 进而算出不同的幂等键，「同键不产生第二行」这条不变式就与部署环境有关了。</p>
     *
     * <p>日历合法性（2 月 30 日、闰年外的 2 月 29 日）在此判掉，{@code pattern} 判不掉。</p>
     *
     * @return 解析出的时点；{@code null} 表示空串/形态非法/日历非法
     */
    public static Instant parseInstantOrNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        try {
            java.time.temporal.TemporalAccessor parsed = java.time.format.DateTimeFormatter.ISO_DATE_TIME
                    .parseBest(value, java.time.ZonedDateTime::from, LocalDateTime::from);
            if (parsed instanceof java.time.ZonedDateTime zoned) {
                return zoned.toInstant();
            }
            if (parsed instanceof LocalDateTime local) {
                return local.toInstant(ZoneOffset.UTC);
            }
            return null;
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }

    /** 日历合法性判定（供 G1 参数门复用，语义＝{@link #parseInstantOrNull} 非空）。 */
    public static boolean parseableInstant(String raw) {
        return parseInstantOrNull(raw) != null;
    }

    private static void requireAxis(String name, String value, Pattern pattern) {
        if (!validAxis(value, pattern)) {
            throw new IllegalArgumentException("轴字段非法（禁空值/禁 " + AXIS_SEPARATOR
                    + " 注入/禁超列宽）: " + name);
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
