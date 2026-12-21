package com.zl.d68.tool.draft;

import com.zl.d68.tool.audit.ToolCallLedger;
import com.zl.d68.tool.draft.TicketDraftStatus;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 审批幂等键族（任务书 §6.2，A4；结构照 F19 {@code TicketDraftIdempotencyPolicy} 范式）。
 *
 * <p>键构成：{@code AP- + SHA-256(tenantId|approverUserId|draftId|decision)} 的 hex 前 32。
 * 三条与 D51 同源、且本轮被测试钉死的纪律：</p>
 * <ol>
 * <li><b>身份轴来自服务端 {@code AuthContext}，禁自报</b>（I2）——本类只接收已解析的
 *     可信值，构造入口没有「从 body 取 approverUserId」的通路；</li>
 * <li><b>{@code comment} 不入键</b>（§6.2：改一个字的重审不应产生第二条审批记录，
 *     对齐 D51「symptomSummary 不入键」）；</li>
 * <li><b>{@code decision} 入键</b>（§6.2：同人先 APPROVE 后 REJECT 属不同键，
 *     靠 CAS 判负落 effective=false 行，链路在 T6 断言）。</li>
 * </ol>
 *
 * <p>{@code traceId}/{@code requestId} 一律不进键（§13 死路 15：每调用新 UUID，
 * 进键即幂等永不命中）。</p>
 */
public final class TicketApprovalIdempotencyPolicy {

    /** 审批键前缀（与草稿键 {@code DR-} 同形不同域）。 */
    public static final String APPROVAL_PREFIX = "AP-";

    /** 键列宽上限（对齐 uk_two_ticket_approval_key 的 VARCHAR(64)，越界显式抛）。 */
    public static final int KEY_MAX_LENGTH = 64;

    /** 轴分隔符（复用草稿轮常量口径；单字符且不可能出现在轴值字符集内）。 */
    public static final String AXIS_SEPARATOR = "|";

    /** draftId 形态（F19：{@code DR-} + 32 hex；§6.2 path 约束，禁大小写宽容）。 */
    public static final Pattern DRAFT_ID_PATTERN = Pattern.compile("^DR-[0-9a-f]{32}$");

    /** comment 长度上限（§6.2）。 */
    public static final int COMMENT_MAX_LENGTH = 512;

    private TicketApprovalIdempotencyPolicy() {
        throw new AssertionError("静态键件禁实例化");
    }

    /** draftId 形态校验：非 {@code ^DR-[0-9a-f]{32}$} 即拒（400，禁模糊匹配）。 */
    public static boolean isValidDraftId(String draftId) {
        return draftId != null && DRAFT_ID_PATTERN.matcher(draftId).matches();
    }

    /**
     * decision 解析：仅 {@code APPROVED}/{@code REJECTED} 两个字面量。
     *
     * <p>传 {@code PENDING_APPROVAL}/{@code EXPIRED} 或任意他值 → 拒（400
     * DECISION_NOT_ALLOWED 语义位；终态不可由请求指定，非终态不可作裁决写入）。</p>
     */
    public static TicketDraftStatus decisionOf(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("decision 必填（APPROVED|REJECTED）");
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT);
        if ("APPROVED".equals(norm) || "REJECTED".equals(norm)) {
            return TicketDraftStatus.valueOf(norm);
        }
        throw new IllegalArgumentException("decision 非法：仅允许 APPROVED/REJECTED（实测=" + raw + "）");
    }

    /** comment 校验：0..512；REJECTED 时必填非空（驳回必须有理由，需求②隐含）。 */
    public static void validateComment(String comment, TicketDraftStatus decision) {
        if (comment == null) {
            if (decision == TicketDraftStatus.REJECTED) {
                throw new IllegalArgumentException("驳回必须填 comment（0..512 非空）");
            }
            return;
        }
        if (comment.length() > COMMENT_MAX_LENGTH) {
            throw new IllegalArgumentException("comment 超上限 " + COMMENT_MAX_LENGTH
                    + "（实测=" + comment.length() + "）");
        }
        if (decision == TicketDraftStatus.REJECTED && comment.isBlank()) {
            throw new IllegalArgumentException("驳回必须填非空 comment");
        }
    }

    /**
     * 服务端构造审批键（唯一入口；请求体没有任何通路注入本值）。
     *
     * @param tenantId       AuthContext.tenantId（可信轴，空即拒）
     * @param approverUserId AuthContext.userId（可信轴，空即拒；禁取自 body.approverUserId）
     * @param draftId        已形态校验的草稿标识
     * @param decision       APPROVED / REJECTED
     */
    public static String keyOf(String tenantId, String approverUserId,
                               String draftId, TicketDraftStatus decision) {
        requireAxis(tenantId, "tenantId");
        requireAxis(approverUserId, "approverUserId");
        if (!isValidDraftId(draftId)) {
            throw new IllegalArgumentException("draftId 形态非法，禁入键: " + redact(draftId));
        }
        if (decision != TicketDraftStatus.APPROVED && decision != TicketDraftStatus.REJECTED) {
            throw new IllegalArgumentException("decision 轴非法（仅 APPROVED/REJECTED 可入键）");
        }
        String joined = String.join(AXIS_SEPARATOR, tenantId, approverUserId, draftId, decision.name());
        String body = ToolCallLedger.sha256Hex(joined).substring(0, 32);
        String key = APPROVAL_PREFIX + body;
        if (key.length() > KEY_MAX_LENGTH) {
            throw new IllegalStateException("审批键列宽越界（" + key.length() + " > "
                    + KEY_MAX_LENGTH + "）：键构造规则与 DDL 脱节，禁静默截断");
        }
        return key;
    }

    /**
     * 审批对外标识：与键同值（草稿轮 draftIdOf 同构口径——独立列是一一映射的可查性，
     * 冗余理由沿 D51 ADR 第 5 节）。形态不符即抛，禁返回外部任意标识。
     */
    public static String approvalIdOf(String idempotencyKey) {
        if (idempotencyKey == null || !idempotencyKey.startsWith(APPROVAL_PREFIX)
                || idempotencyKey.length() != APPROVAL_PREFIX.length() + 32) {
            throw new IllegalArgumentException("审批键形态非法，禁推导 approvalId: "
                    + redact(idempotencyKey));
        }
        String body = idempotencyKey.substring(APPROVAL_PREFIX.length());
        if (!body.chars().allMatch(c -> Character.digit(c, 16) >= 0 && c < 128)) {
            throw new IllegalArgumentException("approvalId 主体必须是 32 位 hex");
        }
        return idempotencyKey;
    }

    /** 轴值非空 + 禁分隔符（分隔符入轴会让不同元组拼出同一串——D51 requireAxis 双保险同型）。 */
    private static void requireAxis(String value, String axisName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("审批键轴缺失: " + axisName
                    + "（身份轴必须来自服务端 AuthContext，缺失即拒建键）");
        }
        if (value.contains(AXIS_SEPARATOR)) {
            throw new IllegalArgumentException("轴值禁含分隔符 '|'（会造成键轴歧义）: " + axisName);
        }
    }

    /** 越界/非法值入异常文案前脱敏（禁把可疑输入原样回显给客户端日志）。 */
    private static String redact(String raw) {
        if (raw == null) {
            return "null";
        }
        return raw.length() <= 12 ? raw : raw.substring(0, 12) + "…(len=" + raw.length() + ")";
    }
}
