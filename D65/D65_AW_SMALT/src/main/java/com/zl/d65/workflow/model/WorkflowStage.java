package com.zl.d65.workflow.model;

import com.zl.d65.workflow.model.WorkflowVerdict;

/**
 * 工作流阶段态（链路可观测态轴，封闭枚举 18 值＝三件权威枚举的 7＋7＋4 全射）。
 *
 * <p><b>设计纪律</b>：本枚举<b>不新建任何语义</b>。
 * 每一枚都是既有权威态的<b>受控别名</b>，通过 {@link #authorityType()} ＋
 * {@link #authorityConstant()} 指回唯一真实来源；由
 * {@code WorkflowStateEnumTest} 用反射逐值证明"被指向的枚举常量确实存在"，
 * 出现孤立态（无对应常量）即红。这样做的理由：工作流一旦自造状态词，
 * 台账、响应与审计就会同时存在两套可互相洗白的口径（§13 死路 12）。</p>
 *
 * <p><b>双轴分离</b>：阶段态（本件，"链路走到哪、现在可观测成什么"）与业务结论
 * （{@link WorkflowVerdict}，"该不该答／答还是转人工"）刻意分成两轴，
 * 与既有 {@code RagResponse.status()}／{@code decision()} 的同族纪律一致
 * （见 {@code RagStatus} 类注释 L19-20"双轴分离"）。</p>
 *
 * <p><b>权威集闭合</b>：{@link #AUTHORITY_TYPES} 声明本枚举允许指向的三件既有枚举。
 * 第四种权威（例如新造一张状态表当权威）必须先改本常量并由守卫测试放行，
 * 禁在别名表里悄悄夹带私货。</p>
 */
public enum WorkflowStage {

    // ==== 证据检索轴（权威＝{@code com.zl.d65.rag.model.RagStatus}，七态全射） ====

    /** N4 之后：回答已生成且来源可回溯。 */
    ANSWERED("com.zl.d65.rag.model.RagStatus", "SUCCESS", false),

    /** N4 内：检索成功但零命中（空检索，≠失败、≠无权限）。 */
    NO_HIT("com.zl.d65.rag.model.RagStatus", "NO_HIT", true),

    /** N4 内：检索有结果但全部被过滤或预算装不下。 */
    NO_USABLE_CONTEXT("com.zl.d65.rag.model.RagStatus", "NO_USABLE_CONTEXT", true),

    /** N2／N3 交界：缺必要条件，需先澄清。 */
    CLARIFY_REQUIRED("com.zl.d65.rag.model.RagStatus", "CLARIFY_REQUIRED", false),

    /** N4 内：有效证据互相矛盾，受控返回。 */
    EVIDENCE_CONFLICT("com.zl.d65.rag.model.RagStatus", "EVIDENCE_CONFLICT", true),

    /** N4 内：检索执行异常（基础设施故障，非业务拒绝）。 */
    RETRIEVAL_FAILED("com.zl.d65.rag.model.RagStatus", "RETRIEVAL_FAILED", true),

    /** N6 内：生成执行失败（含生成后校验与引用存在性不通过）。 */
    GENERATION_FAILED("com.zl.d65.rag.model.RagStatus", "GENERATION_FAILED", true),

    // ==== 工具面轴（权威＝{@code com.zl.d65.tool.ToolStatus}，七态全射） ====

    /** 工具面成功且有命中（只读节点的常态）。 */
    TOOL_OK("com.zl.d65.tool.ToolStatus", "OK", false),

    /** 数据源可达但零命中（与失败、与无权限三者互斥）。 */
    TOOL_EMPTY("com.zl.d65.tool.ToolStatus", "EMPTY", true),

    /** 参数门拒绝（N1／N5 入参非法）。 */
    ARGS_INVALID("com.zl.d65.tool.ToolStatus", "ARGS_INVALID", true),

    /** 身份／范围／角色任一权限门拒绝（N1、N5）。 */
    DENIED("com.zl.d65.tool.ToolStatus", "DENIED", true),

    /** 数据面在本仓不存在（禁返推测值，N4／N6）。 */
    UNSUPPORTED("com.zl.d65.tool.ToolStatus", "UNSUPPORTED", true),

    /** 超预算，不重试（N4／N6 的链预算闸）。 */
    TIMEOUT("com.zl.d65.tool.ToolStatus", "TIMEOUT", true),

    /** 适配器异常（禁降级为 OK／EMPTY，H8／T-P10 同纪律）。 */
    TOOL_ERROR("com.zl.d65.tool.ToolStatus", "ERROR", true),

    // ==== 人工流转轴（权威＝{@code com.zl.d65.tool.draft.TicketDraftStatus}，四态全射） ====

    /** N6 已落草稿、待 N7 人工裁决（工具面唯一可产出态）。 */
    PENDING_APPROVAL("com.zl.d65.tool.draft.TicketDraftStatus", "PENDING_APPROVAL", false),

    /** N7 人工批准，终态，只能由审核 API 写入。 */
    APPROVED("com.zl.d65.tool.draft.TicketDraftStatus", "APPROVED", true),

    /** N7 人工驳回，终态，必带 comment。 */
    REJECTED("com.zl.d65.tool.draft.TicketDraftStatus", "REJECTED", true),

    /** 仅视图态（TTL 派生）；任何写路径落本态都是缺陷。 */
    EXPIRED("com.zl.d65.tool.draft.TicketDraftStatus", "EXPIRED", true);

    /** 允许被指向的既有权威枚举类名集合（闭合三源，禁第四权威）。 */
    public static final java.util.Set<String> AUTHORITY_TYPES = java.util.Set.of(
            "com.zl.d65.rag.model.RagStatus",
            "com.zl.d65.tool.ToolStatus",
            "com.zl.d65.tool.draft.TicketDraftStatus");

    private final String authorityType;
    private final String authorityConstant;
    private final boolean terminal;

    WorkflowStage(String authorityType, String authorityConstant, boolean terminal) {
        this.authorityType = authorityType;
        this.authorityConstant = authorityConstant;
        this.terminal = terminal;
    }

    /** 机器码即枚举名（全仓同形）。 */
    public String code() {
        return name();
    }

    /** 唯一权威来源的枚举类名（FQN，供反射核验）。 */
    public String authorityType() {
        return authorityType;
    }

    /** 唯一权威来源的常量名。 */
    public String authorityConstant() {
        return authorityConstant;
    }

    /**
     * 是否终态。
     *
     * <p>口径（与既有纪律一致，禁自造）：终态＝该态之后<b>业务结果不再变</b>。
     * {@link #ANSWERED}／{@link #PENDING_APPROVAL}／{@link #CLARIFY_REQUIRED}
     * 非终态——前两者还能被后续节点推进，澄清态还能被用户补参后重入；
     * {@link #EXPIRED} 是视图态终值（库内仍可能是 PENDING，必须与
     * {@code TicketApprovalResult.storedStatus} 同时外显）。</p>
     */
    public boolean terminal() {
        return terminal;
    }
}
