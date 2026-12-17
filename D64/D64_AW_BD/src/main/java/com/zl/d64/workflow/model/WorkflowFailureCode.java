package com.zl.d64.workflow.model;

/**
 * 工作流失败码（封闭枚举 16 值；每枚＝既有对外码的受控别名，禁自造码值）。
 *
 * <p><b>为什么不新增失败码</b>：本仓对外失败语义已由三件枚举单点承载——
 * {@code ToolReasonCode}（工具面）、{@code RagReasonCode}（RAG 面）、
 * {@code ResultCode}（审批／工单面）。工作流是这些节点的<b>编排</b>，
 * 它的失败原因必然落在这三套里；若另立一套，同一失败就会有两个可互相洗白的码，
 * 台账与响应的对账判据（V5-G5 三方一致）随即失效（D64 任务书 §3 BR-5、§13 死路 12）。</p>
 *
 * <p><b>可核验性</b>：{@code WorkflowStateEnumTest} 对每枚执行
 * {@code Class.forName(authorityType())} ＋ 常量存在性反射；任一孤立码（指向的常量不存在）
 * 或被指向枚举不在 {@link #AUTHORITY_TYPES} 内，即红。</p>
 *
 * <p><b>与重试的关系</b>：本枚举<b>不携带</b>重试语义——重试判定唯一权威仍是
 * {@code ToolInvokeService#failureKindOf}（L741）派生的 {@code ToolFailureKind}，
 * 节点契约用 {@code Set<ToolFailureKind> retryableOn} 表达"哪些失败可重跑"，
 * 避免"码上写 retry=true"造成第二权威。</p>
 */
public enum WorkflowFailureCode {

    // ==== 工具面（权威＝{@code com.zl.d64.tool.ToolReasonCode}，8 枚） ====

    /** 身份/上下文缺失或非法（N1）。 */
    TOOL_DENIED_CONTEXT("com.zl.d64.tool.ToolReasonCode", "TOOL_DENIED_CONTEXT", 1),

    /** 数据范围越权（N1、N5）。 */
    TOOL_DENIED_SCOPE("com.zl.d64.tool.ToolReasonCode", "TOOL_DENIED_SCOPE", 2),

    /** 角色越权（N1、N7 非 ADMIN）。 */
    TOOL_DENIED_ROLE("com.zl.d64.tool.ToolReasonCode", "TOOL_DENIED_ROLE", 3),

    /** 入参非法（N1、N3、N5、N7 的入参门）。 */
    TOOL_ARGS_INVALID("com.zl.d64.tool.ToolReasonCode", "TOOL_ARGS_INVALID", 4),

    /** 风险档与副作用不成对／写面被闸拒（N5）。 */
    TOOL_SIDE_EFFECT_FORBIDDEN("com.zl.d64.tool.ToolReasonCode", "TOOL_SIDE_EFFECT_FORBIDDEN", 5),

    /** 数据源不可用（N4 的持久化工单表，F09/C7 在册事实）。 */
    TOOL_DATA_UNAVAILABLE("com.zl.d64.tool.ToolReasonCode", "TOOL_DATA_UNAVAILABLE", 6),

    /** 上游超时（N4、N6）。 */
    TOOL_TIMEOUT("com.zl.d64.tool.ToolReasonCode", "TOOL_TIMEOUT", 7),

    /** 上游异常（N4、N6）。 */
    TOOL_UPSTREAM_ERROR("com.zl.d64.tool.ToolReasonCode", "TOOL_UPSTREAM_ERROR", 8),

    // ==== RAG 面（权威＝{@code com.zl.d64.rag.model.RagReasonCode}，4 枚） ====

    /** 零命中（空检索；与 DENIED 互斥）。 */
    NO_EVIDENCE("com.zl.d64.rag.model.RagReasonCode", "NO_EVIDENCE", 9),

    /** 命中但不足以回答（N4 评估门禁）。 */
    INSUFFICIENT_EVIDENCE("com.zl.d64.rag.model.RagReasonCode", "INSUFFICIENT_EVIDENCE", 10),

    /** 证据互斥成组（N4；禁择一洗白）。 */
    EVIDENCE_CONFLICT("com.zl.d64.rag.model.RagReasonCode", "EVIDENCE_CONFLICT", 11),

    /** 生成后校验或引用存在性不通过（N6；引用不存在的真实码是 CITATION_TARGET_DELETED）。 */
    GENERATION_VALIDATION_FAILED("com.zl.d64.rag.model.RagReasonCode", "GENERATION_VALIDATION_FAILED", 12),

    // ==== 审批面（权威＝{@code com.zl.d64.common.ResultCode}，4 枚） ====

    /** 审批入参非法（N7）。 */
    APPROVAL_ARGS_INVALID("com.zl.d64.common.ResultCode", "APPROVAL_ARGS_INVALID", 13),

    /** 同键不同载荷（N7 幂等冲突，409）。 */
    APPROVAL_IDEMPOTENCY_CONFLICT("com.zl.d64.common.ResultCode", "APPROVAL_IDEMPOTENCY_CONFLICT", 14),

    /** 草稿已过期（N7 读态可现、写态必拒）。 */
    APPROVAL_TICKET_EXPIRED("com.zl.d64.common.ResultCode", "APPROVAL_TICKET_EXPIRED", 15),

    /** 审计写失败 → 整次操作失败（N8；fail-closed，非静默）。 */
    APPROVAL_AUDIT_UNAVAILABLE("com.zl.d64.common.ResultCode", "APPROVAL_AUDIT_UNAVAILABLE", 16);

    /** 允许被指向的既有对外码枚举类名集合（闭合三源）。 */
    public static final java.util.Set<String> AUTHORITY_TYPES = java.util.Set.of(
            "com.zl.d64.tool.ToolReasonCode",
            "com.zl.d64.rag.model.RagReasonCode",
            "com.zl.d64.common.ResultCode");

    private final String authorityType;
    private final String authorityConstant;
    private final int seq;

    WorkflowFailureCode(String authorityType, String authorityConstant, int seq) {
        this.authorityType = authorityType;
        this.authorityConstant = authorityConstant;
        this.seq = seq;
    }

    /**
     * 机器码即枚举名；且与所指向的权威码<b>逐字相同</b>（本代 16 枚全部同字，
     * 故不产生第二套码值——该不变量由 {@code WorkflowStateEnumTest} 断言）。
     */
    public String code() {
        return name();
    }

    public String authorityType() {
        return authorityType;
    }

    public String authorityConstant() {
        return authorityConstant;
    }

    /** 台账展示序（16 枚连续无空洞，由测试断言）。 */
    public int seq() {
        return seq;
    }
}
