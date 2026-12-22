package com.zl.d69.workflow.model;

import com.zl.d69.workflow.model.WorkflowStage;

/**
 * 工作流业务结论轴（封闭枚举 6 值；与 {@link WorkflowStage} 双轴分离）。
 *
 * <p>与阶段轴的分工：阶段轴回答"链路现在可观测成什么"，结论轴回答"这一轮对外给什么"。
 * 两轴不合并的理由见 {@code RagStatus}／{@code RagDecision} 既有同族纪律——
 * 同一结论可以来自不同阶段（REFUSE 可能出自无命中、也可能出自预算装不下），
 * 合并即丢失可核验性。</p>
 *
 * <p>本枚举同样<b>不新建语义</b>：每枚指回一件既有权威常量，由
 * {@code WorkflowStateEnumTest} 反射证明目标常量在册。允许指向的权威集＝
 * {@link #AUTHORITY_TYPES}（三源：结论／工具状态／草稿态，禁第四源）。</p>
 */
public enum WorkflowVerdict {

    /** 直接回答（权威＝{@code RagDecision.ANSWER}）。 */
    ANSWER("com.zl.d69.rag.model.RagDecision", "ANSWER"),

    /** 先澄清再答，模型零调用即可产出（权威＝{@code RagDecision.CLARIFY}）。 */
    CLARIFY("com.zl.d69.rag.model.RagDecision", "CLARIFY"),

    /** 受控拒答（权威＝{@code RagDecision.REFUSE}）。 */
    REFUSE("com.zl.d69.rag.model.RagDecision", "REFUSE"),

    /** 证据冲突受控返回（权威＝{@code RagDecision.CONFLICT}）。 */
    CONFLICT("com.zl.d69.rag.model.RagDecision", "CONFLICT"),

    /** 权限／风险闸拒绝（权威＝{@code ToolStatus.DENIED}；与"无证据"互斥，禁互洗）。 */
    DENIED("com.zl.d69.tool.ToolStatus", "DENIED"),

    /** 转人工：已落待审草稿（权威＝{@code TicketDraftStatus.PENDING_APPROVAL}）。 */
    DEFER_TO_HUMAN("com.zl.d69.tool.draft.TicketDraftStatus", "PENDING_APPROVAL");

    /** 允许被指向的既有权威枚举类名集合（闭合两源）。 */
    public static final java.util.Set<String> AUTHORITY_TYPES = java.util.Set.of(
            "com.zl.d69.rag.model.RagDecision",
            "com.zl.d69.tool.ToolStatus",
            "com.zl.d69.tool.draft.TicketDraftStatus");

    private final String authorityType;
    private final String authorityConstant;

    WorkflowVerdict(String authorityType, String authorityConstant) {
        this.authorityType = authorityType;
        this.authorityConstant = authorityConstant;
    }

    /** 机器码即枚举名（全仓同形）。 */
    public String code() {
        return name();
    }

    public String authorityType() {
        return authorityType;
    }

    public String authorityConstant() {
        return authorityConstant;
    }

    /**
     * 该结论是否要求"模型零调用"可核验。
     *
     * <p>口径复用既有事实：{@code RagOrchestrator} 的 REFUSE／CLARIFY／CONFLICT 三支
     * 在册可核验为模型零调用（类注释 L34-35），本件只是把那一条纪律搬到工作流轴上；
     * {@link #DENIED} 同样零调用（权限即拒，不进生成）。{@link #ANSWER} 与
     * {@link #DEFER_TO_HUMAN} 允许一次受控模型调用。</p>
     */
    public boolean requiresZeroModelCall() {
        return this == CLARIFY || this == REFUSE || this == CONFLICT || this == DENIED;
    }
}
