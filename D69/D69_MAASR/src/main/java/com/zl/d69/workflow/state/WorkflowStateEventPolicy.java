package com.zl.d69.workflow.state;

import com.zl.d69.tool.audit.ToolCallLedger;
import com.zl.d69.workflow.state.WorkflowRunState;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 状态事件幂等键族与摘要净化件（任务书 §2.4；形制照 {@code TicketApprovalIdempotencyPolicy}，
 * 键族形制差异登记于 §16）。
 *
 * <p><b>为什么自建事件键而不是借 {@code idempotency_record} 表</b>（DEC-06 甲）：扫描件 §7 实测
 * 本代代码对该表<b>零引用</b>，借它会把状态机的重复事件语义外推到一张无人维护的表上，
 * 且需要第二套写面；而只靠 {@code version} 冲突（DEC-06 乙）会把「同一事件重放」与
 * 「并发写冲突」压成同一个信号——前者应当返回 {@code reused}（无副作用），
 * 后者应当失败。两者混同即失去 R8 的可判性。</p>
 *
 * <p><b>键构成</b>：{@code WS- + SHA-256(tenantId|runId|from|to|node|stepSeq)} 的 hex 前 32。
 * 三条在册纪律：</p>
 * <ol>
 *   <li>{@code traceId}/{@code requestId} <b>不入键</b>（§13 死路 15：每调用新 UUID，
 *       进键即幂等永不命中）；</li>
 *   <li>身份轴必须来自服务端 {@code AuthContext}，缺失即拒建键；</li>
 *   <li>轴值禁含分隔符 {@code |}（否则不同元组可拼出同一串）。</li>
 * </ol>
 *
 * <p><b>摘要净化（R6／DEC-08 实质读法）</b>：判据是「零凭据明文／零凭据摘要」，
 * 不是「零哈希」。故 {@link #requireNoSensitive} 拒收三类输入：凭据字面量、
 * 裸 hex 摘要（32／64 位，可能被用于回显口令摘要）、Prompt 片段标记；
 * 而证据件里的<b>文件完整性哈希</b>（{@code freeze-manifest.json} 的 sha256）
 * 不在本判据射程内——它不进 {@code error_summary} 列。该读法与 D60 已确认口径同源。</p>
 *
 * @author  项目迭代（工作流状态机与合法转换）
 */
public final class WorkflowStateEventPolicy {

    /** 事件键前缀（与 {@code AP-}/{@code DR-} 同形不同域）。 */
    public static final String EVENT_PREFIX = "WS-";

    /** 键列宽上限（对齐 {@code last_event_key VARCHAR(64)}，越界显式抛，禁静默截断）。 */
    public static final int KEY_MAX_LENGTH = 64;

    /** 轴分隔符（单字符，且不可能出现在本代轴值字符集内）。 */
    public static final String AXIS_SEPARATOR = "|";

    /** 键主体 hex 长度（SHA-256 前 32，与审批键同值）。 */
    public static final int KEY_BODY_LENGTH = 32;

    /** 事件键整体形态。 */
    public static final Pattern EVENT_KEY_PATTERN =
            Pattern.compile("^WS-[0-9a-f]{32}$");

    /** runId 形态：本代状态行标识（与台账 {@code WFR-} 同轴不同表）。 */
    public static final Pattern RUN_ID_PATTERN =
            Pattern.compile("^WFS-[0-9a-f]{32}$");

    /** draftId 形态（复用 D64/F19 口径：{@code DR-} + 32 hex；无草稿写空串）。 */
    public static final Pattern DRAFT_ID_PATTERN =
            Pattern.compile("^DR-[0-9a-f]{32}$");

    /** sessionId 长度上限（对齐 {@code session_id VARCHAR(64)}；空串合法）。 */
    public static final int SESSION_MAX_LENGTH = 64;

    /** 身份／标识列统一上限（对齐 DDL 的 VARCHAR(64)）。 */
    public static final int ID_MAX_LENGTH = 64;

    /** 摘要列上限（DEC-07；对齐同仓 {@code COMMENT_MAX_LENGTH=512} 先例）。 */
    public static final int SUMMARY_MAX_LENGTH = 512;

    /** 摘要列宽（DDL 口径，供 SM-6/SM-7 与 PO 对账）。 */
    public static final int ERROR_CODE_MAX_LENGTH = 48;

    /** 凭据字面标记（大小写不敏感）：命中即拒收，禁回显原文。 */
    static final List<String> CREDENTIAL_MARKERS = List.of(
            "authorization", "bearer ", "password", "passwd", "secret",
            "api-key", "api_key", "apikey", "accesskey", "private_key", "-----begin");

    /**
     * 裸凭据摘要形态：整段恰为 32 或 64 位 hex 的<b>独立词</b>（前后不得再粘 hex 或 {@code -}，
     * 故 {@code WS-}/{@code DR-} 类带前缀的本仓标识不会被误伤）。
     *
     * <p>两个分支必须按 64 在前排列与否皆可，但 {@code {32}} 分支需靠右向日期断挡住
     * 64 位串的前 32 位——这里用整体词边界一次到位，避免回溯导致漏判。</p>
     */
    static final Pattern BARE_DIGEST_PATTERN =
            Pattern.compile("(?<![0-9a-zA-Z_-])(?:[0-9a-f]{64}|[0-9a-f]{32})(?![0-9a-zA-Z_-])");

    /** Prompt 片段标记（R6：状态表禁存敏感 Prompt 原文）。 */
    static final List<String> PROMPT_MARKERS = List.of(
            "system prompt", "sys_prompt", "<|", "|system", "ignore previous instruction");

    private WorkflowStateEventPolicy() {
        throw new AssertionError("静态键件禁实例化");
    }

    /**
     * 服务端构造事件键（唯一入口；请求体没有任何通路注入本值）。
     *
     * @param tenantId AuthContext 租户（可信轴，空即拒）
     * @param runId    状态行标识（形态校验后入键）
     * @param from     迁移前状态
     * @param to       迁移后状态
     * @param node     迁移后 {@code current_node} 的枚举名
     * @param stepSeq  迁移后步序号（入键使「同边不同步」可分辨）
     */
    public static String keyOf(String tenantId, String runId, WorkflowRunState from,
                               WorkflowRunState to, String node, int stepSeq) {
        requireAxis(tenantId, "tenantId");
        requireAxis(runId, "runId");
        if (from == null || to == null) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NULL: 键轴状态不可为 null");
        }
        requireAxis(node, "node");
        String joined = String.join(AXIS_SEPARATOR, tenantId, runId, from.name(), to.name(),
                node, Integer.toString(stepSeq));
        String key = EVENT_PREFIX + ToolCallLedger.sha256Hex(joined).substring(0, KEY_BODY_LENGTH);
        if (key.length() > KEY_MAX_LENGTH) {
            throw new IllegalStateException("WF_STATE_REJECT_EVENT_OVERFLOW: 事件键列宽越界（"
                    + key.length() + " > " + KEY_MAX_LENGTH + "）：键构造规则与 DDL 脱节，禁静默截断");
        }
        return key;
    }

    /** 键形态校验（非空 + 前缀 + 长度）。 */
    public static boolean isValidKey(String key) {
        return key != null && EVENT_KEY_PATTERN.matcher(key).matches();
    }

    /** 入参键校验：缺失／越界分别给机读码。 */
    public static void requireValidKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("WF_STATE_REJECT_EVENT_BLANK: 事件键缺失"
                    + "（幂等判定唯一入口，禁匿名推进）");
        }
        if (key.length() > KEY_MAX_LENGTH) {
            throw new IllegalArgumentException("WF_STATE_REJECT_EVENT_OVERFLOW: 事件键超列宽 "
                    + KEY_MAX_LENGTH + "（实测=" + key.length() + "）");
        }
        if (!isValidKey(key)) {
            throw new IllegalArgumentException("WF_STATE_REJECT_EVENT_BLANK: 事件键形态非法"
                    + "（应为 " + EVENT_KEY_PATTERN + "，实测前缀长度=" + key.length() + "）");
        }
    }

    /** runId 形态校验（建行走此闸；空／越界／非本代前缀即拒）。 */
    public static void requireValidRunId(String runId) {
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NULL: runId 不可为空");
        }
        if (runId.length() > ID_MAX_LENGTH) {
            throw new IllegalArgumentException("WF_STATE_REJECT_EVENT_OVERFLOW: runId 超列宽 "
                    + ID_MAX_LENGTH + "（实测=" + runId.length() + "）");
        }
        if (!RUN_ID_PATTERN.matcher(runId).matches()) {
            throw new IllegalArgumentException("WF_STATE_REJECT_ILLEGAL_TRANSITION: runId 形态非法，"
                    + "应为 " + RUN_ID_PATTERN);
        }
    }

    /** draftId 校验：空串合法（无草稿），非空必须 {@code ^DR-[0-9a-f]{32}$}。 */
    public static void requireValidDraftId(String draftId) {
        if (draftId == null || draftId.isEmpty()) {
            return;
        }
        if (!DRAFT_ID_PATTERN.matcher(draftId).matches()) {
            throw new IllegalArgumentException("WF_STATE_REJECT_DRAFT_FORM: draftId 形态非法（实测="
                    + redact(draftId) + "）");
        }
    }

    /** sessionId 校验：空串合法（无会话），禁「无」／NA，禁超列宽。 */
    public static void requireValidSessionId(String sessionId) {
        if (sessionId == null || sessionId.isEmpty()) {
            return;
        }
        if (sessionId.length() > SESSION_MAX_LENGTH) {
            throw new IllegalArgumentException("WF_STATE_REJECT_SESSION_FORM: sessionId 超列宽 "
                    + SESSION_MAX_LENGTH + "（实测=" + sessionId.length() + "）");
        }
        if ("NA".equals(sessionId) || "无".equals(sessionId) || "null".equals(sessionId)) {
            throw new IllegalArgumentException("WF_STATE_REJECT_SESSION_FORM: 无会话必须写空串，"
                    + "禁占位字面量（对齐 two_workflow_run.failure_code 空串纪律）");
        }
    }

    /**
     * 敏感面闸（R6／DEC-08）：命中凭据字面、裸摘要或 Prompt 标记即拒。
     *
     * <p>抛出的文案只给类别与长度，<b>绝不回显原文</b>——本列本身就是给日志和工单看的，
     * 若异常串把原文带上，等于绕过了列级净化。</p>
     */
    public static void requireNoSensitive(String summary) {
        if (summary == null || summary.isEmpty()) {
            return;
        }
        String lower = summary.toLowerCase(Locale.ROOT);
        for (String marker : CREDENTIAL_MARKERS) {
            if (lower.contains(marker)) {
                throw new IllegalArgumentException("WF_STATE_REJECT_SUMMARY_SENSITIVE: 摘要含凭据标记"
                        + "（类别=credential，命中位置长度=" + summary.length() + "）");
            }
        }
        for (String marker : PROMPT_MARKERS) {
            if (lower.contains(marker)) {
                throw new IllegalArgumentException("WF_STATE_REJECT_SUMMARY_SENSITIVE: 摘要含 Prompt 标记"
                        + "（类别=prompt，命中位置长度=" + summary.length() + "）");
            }
        }
        if (BARE_DIGEST_PATTERN.matcher(summary).find()) {
            throw new IllegalArgumentException("WF_STATE_REJECT_SUMMARY_SENSITIVE: 摘要含裸 hex 摘要"
                    + "（类别=digest，长度=" + summary.length() + "）");
        }
    }

    /**
     * 摘要净化：先过敏感闸，再 strip＋截断到 {@link #SUMMARY_MAX_LENGTH}。
     *
     * @return 长度恒 ≤ 512；入参为 null 时返回<b>空串</b>（禁写「无」／NA）
     */
    public static String sanitizeSummary(String raw) {
        requireNoSensitive(raw);
        if (raw == null) {
            return "";
        }
        String trimmed = raw.strip();
        return trimmed.length() <= SUMMARY_MAX_LENGTH ? trimmed
                : trimmed.substring(0, SUMMARY_MAX_LENGTH);
    }

    /** 是否发生截断（供 SM-6 断言「截断留痕」而非静默）。 */
    public static boolean truncated(String raw) {
        return raw != null && raw.strip().length() > SUMMARY_MAX_LENGTH;
    }

    /** 轴值非空 + 禁分隔符。 */
    private static void requireAxis(String value, String axisName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("WF_STATE_REJECT_IDENTITY_BLANK: 键轴缺失 " + axisName
                    + "（身份轴必须来自服务端 AuthContext，缺失即拒建键）");
        }
        if (value.contains(AXIS_SEPARATOR)) {
            throw new IllegalArgumentException("WF_STATE_REJECT_IDENTITY_BLANK: 轴值禁含分隔符 '|' : "
                    + axisName);
        }
    }

    /** 越界/非法值入异常文案前脱敏（与审批件同口径：≤12 原样，否则前缀＋长度）。 */
    static String redact(String raw) {
        if (raw == null) {
            return "null";
        }
        return raw.length() <= 12 ? raw : raw.substring(0, 12) + "…(len=" + raw.length() + ")";
    }
}
