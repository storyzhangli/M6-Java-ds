package com.zl.d73.workflow.eval;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * 评测样例的合成标识生成器（唯一派生点，零真值）。
 *
 * <p><b>为什么需要它</b>：{@code ApprovalFlowContext} 与 {@code WorkflowStateEventPolicy}
 * 对标识轴有形态闸（{@code WFS-}／{@code DR-} ＋ 32 位小写 hex）。若在数据集里手抄这类串，
 * 一位错就整例装载失败；若用随机数，同一数据集每轮跑出的标识都不同，证据件无法逐行对账。
 * 本件用 <b>SHA-256(样例标识) 前 32 位 hex</b>：确定性（同输入永远同标识）、
 * 形态恒合法、且明确是合成值（与任何真实单据号无对应关系）。</p>
 *
 * <p><b>零凭据语义</b>：这里的 SHA-256 只做标识派生，不承载任何"摘要即凭据"的含义，
 * 产出也不落盘为字面量（本仓 {@code McpIdentityTableNameAuthorityTest#H5} 明令
 * 源码内不得出现 64 位 hex 字面量，本件运行期现算，天然合规）。</p>
 *
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
public final class EvalIds {

    /** 在册标识主体长度（对齐 {@code WorkflowStateEventPolicy.KEY_BODY_LENGTH}）。 */
    public static final int BODY_LENGTH = 32;

    /** 合成租户前缀（与在册评测夹具同口径，零真值）。 */
    public static final String TENANT_PREFIX = "d73eval-tenant-";

    /** 合成审批人前缀。 */
    public static final String APPROVER_PREFIX = "d73eval-approver-";

    /** 合成会话前缀。 */
    public static final String SESSION_PREFIX = "d73eval-session-";

    private EvalIds() {
        throw new AssertionError("纯派生工具件禁实例化");
    }

    /** 样例标识 → 32 位小写 hex 主体。 */
    public static String body(String seed) {
        if (seed == null || seed.isBlank()) {
            throw new IllegalArgumentException("WF_EVAL_SEED_BLANK: 标识种子不可为空");
        }
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(seed.trim().getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("WF_EVAL_SHA_ABSENT: 运行时缺 SHA-256 实现", e);
        }
        StringBuilder hex = new StringBuilder(BODY_LENGTH);
        for (byte b : digest) {
            if (hex.length() >= BODY_LENGTH) {
                break;
            }
            hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return hex.substring(0, BODY_LENGTH);
    }

    /** 挂起执行标识（{@code WFS-} ＋ 32 hex）。 */
    public static String runId(String seed) {
        return "WFS-" + body(seed + "#run");
    }

    /** 工单草稿标识（{@code DR-} ＋ 32 hex）。 */
    public static String draftId(String seed) {
        return "DR-" + body(seed + "#draft");
    }

    /** 会话标识（长度上限 64，在册列形）。 */
    public static String sessionId(String seed) {
        return SESSION_PREFIX + body(seed + "#session");
    }

    /** 租户标识（长度上限 64）。 */
    public static String tenant(String seed) {
        return TENANT_PREFIX + body(seed + "#tenant");
    }

    /** 审批人标识（长度上限 64）。 */
    public static String approver(String seed) {
        return APPROVER_PREFIX + body(seed + "#approver");
    }

    /** 链标识（对齐 {@code LoopGuard.CHAIN_ID_PATTERN}＝{@code ^WFC-[0-9a-f]{32}$}）。 */
    public static String chainId(String seed) {
        return "WFC-" + body(seed + "#chain");
    }
}
