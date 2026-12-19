package com.zl.d66.workflow.mainline;

import com.zl.d66.workflow.model.WorkflowFailureCode;
import com.zl.d66.workflow.model.WorkflowStage;
import com.zl.d66.workflow.model.WorkflowVerdict;

import java.util.Set;

/**
 * 主链结果轴（第五轴，9 值；任务书 §2.4 原册 7 值，本代按 DEC-05 乙／DEC-04 乙 扩面补至 9 值）。
 *
 * <p><b>本轴是"业务可读结论"，不是第二套裁决轴</b>：{@link WorkflowVerdict}（6 值，裁决轴）
 * 与 {@link WorkflowStage}（18 值，对外结论轴）零改，本轴只是二者的<b>派生视图</b>——
 * 派生关系由 {@link #of(WorkflowStage, WorkflowVerdict, WorkflowFailureCode)} 单源表达，
 * 并由 ML-8 族做穷尽对账（9 枚全部可达＋无孤儿＋与交付物②③现算同值）。
 * 混用禁令：本轴常量不得出现在 {@code WorkflowStage}/{@code WorkflowVerdict} 的权威映射里，
 * 也不得写进 {@code two_workflow_state.stage} 列（该列只收 {@link WorkflowStage} 枚举名）。</p>
 *
 * <p><b>为什么不是 7 值</b>（§16 差异登记）：任务书起草时三类负向（分类失败／空检索／模型超时）
 * 全部走已在册 stage-code 对，7 值够用。DEC-05 乙 扩枚后 {@code INTENT_CLASSIFY_FAILED}／
 * {@code MODEL_TIMEOUT} 直接进结果派生，同时 DEC-04 乙 要求 {@code CONTEXT_LOAD} 的
 * {@code TOOL_ERROR} 与 EMIT 的 {@code GENERATION_FAILED} 有归属——把这两类硬并进
 * {@link #REFUSED_NO_EVIDENCE} 会让"上游不可用"与"证据不足"在结果轴上不可分，
 * 属信息丢失，故补 {@link #UPSTREAM_UNAVAILABLE}；fail-closed 的审计不可用若并进
 * {@link #DENIED_BY_GUARD} 则会把"我方没记成账"洗成"你被拒了"，故补 {@link #AUDIT_UNAVAILABLE}。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
public enum MainlineOutcome {

    /** 回答轨正常收口（{@code EMIT}＝{@code ANSWERED} 且裁决 ANSWER）。 */
    ANSWERED("已给出回答"),

    /** 澄清轨收口（确定性规则产出发问，零模型调用）。 */
    CLARIFICATION_REQUIRED("需要补充信息"),

    /** 入参或意图分类不成立：场景越白名单、事实空到无法分类。 */
    REFUSED_CLASSIFICATION_INVALID("无法建立可用意图"),

    /** 证据轴不可用：零命中、上下文不足、证据互斥、检索失败。 */
    REFUSED_NO_EVIDENCE("证据不足以回答"),

    /** 模型或工具预算超时（{@code MODEL_TIMEOUT}／{@code TOOL_TIMEOUT}）。 */
    REFUSED_GENERATION_TIMEOUT("生成超时，未产出"),

    /** 上游不可用（装载或生成阶段的 {@code TOOL_ERROR}／{@code GENERATION_FAILED}）。 */
    UPSTREAM_UNAVAILABLE("上游不可用"),

    /** 鉴权或风险闸直接拒绝（fail-closed，不进业务读）。 */
    DENIED_BY_GUARD("身份或风险闸拒绝"),

    /** 已产出工单草稿，等待人工裁决（本轴不允许出现"已批准"——见类注释混用禁令）。 */
    APPROVAL_PENDING("已提交待审批"),

    /** 审计落账失败：链路终态无法入账，整链判失败（R5）。 */
    AUDIT_UNAVAILABLE("审计落账不可用");

    /** 超时主体码（阶段轴仍区分 {@code TIMEOUT} 出现在 {@code RETRIEVE} 还是 {@code EMIT}）。 */
    private static final Set<WorkflowFailureCode> TIMEOUT_CODES =
            Set.of(WorkflowFailureCode.TOOL_TIMEOUT, WorkflowFailureCode.MODEL_TIMEOUT);

    /** 证据轴码。 */
    private static final Set<WorkflowFailureCode> EVIDENCE_CODES = Set.of(
            WorkflowFailureCode.NO_EVIDENCE,
            WorkflowFailureCode.INSUFFICIENT_EVIDENCE,
            WorkflowFailureCode.EVIDENCE_CONFLICT);

    /** 入参／分类轴码。 */
    private static final Set<WorkflowFailureCode> CLASSIFY_CODES = Set.of(
            WorkflowFailureCode.TOOL_ARGS_INVALID,
            WorkflowFailureCode.APPROVAL_ARGS_INVALID,
            WorkflowFailureCode.INTENT_CLASSIFY_FAILED);

    /** 上游不可用轴码（与超时码互斥：超时是"等不到"，上游是"明确不可用"）。 */
    private static final Set<WorkflowFailureCode> UPSTREAM_CODES = Set.of(
            WorkflowFailureCode.TOOL_UPSTREAM_ERROR,
            WorkflowFailureCode.TOOL_DATA_UNAVAILABLE,
            WorkflowFailureCode.TOOL_DENIED_CONTEXT,
            WorkflowFailureCode.TOOL_DENIED_SCOPE,
            WorkflowFailureCode.TOOL_DENIED_ROLE,
            WorkflowFailureCode.TOOL_SIDE_EFFECT_FORBIDDEN);

    private final String description;

    MainlineOutcome(String description) {
        this.description = description;
    }

    /** 机器码＝枚举名（与三轴同纪律）。 */
    public String code() {
        return name();
    }

    public String description() {
        return description;
    }

    /** 是否属于"受控拒答"族（拒答不等于链路失败：链路仍须走完 AUDIT）。 */
    public boolean isRefused() {
        return this == REFUSED_CLASSIFICATION_INVALID
                || this == REFUSED_NO_EVIDENCE
                || this == REFUSED_GENERATION_TIMEOUT
                || this == UPSTREAM_UNAVAILABLE
                || this == DENIED_BY_GUARD;
    }

    /**
     * 从三轴派生结果（单源、确定性、无副作用）。
     *
     * @param stage   末步对外结论轴（可空＝链路未产生 stage，视为上游不可用）
     * @param verdict 末步裁决轴，不可为空
     * @param code    末步失败码，空＝无失败（沿用 {@code WorkflowRunRecorder.NO_FAILURE} 口径）
     * @throws IllegalArgumentException 三轴组合落在派生表外——这等于契约外状态，禁默认值兜底
     */
    public static MainlineOutcome of(WorkflowStage stage, WorkflowVerdict verdict,
                                     WorkflowFailureCode code) {
        if (verdict == null) {
            throw new IllegalArgumentException("ML_DEF_OUTCOME_VERDICT_NULL: 结果派生禁空裁决");
        }
        if (code == WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE) {
            return AUDIT_UNAVAILABLE;
        }
        return switch (verdict) {
            case DENIED -> DENIED_BY_GUARD;
            case CLARIFY -> CLARIFICATION_REQUIRED;
            case DEFER_TO_HUMAN -> APPROVAL_PENDING;
            case ANSWER -> ANSWERED;
            case CONFLICT -> deriveFromRefusal(stage, code);
            case REFUSE -> deriveFromRefusal(stage, code);
        };
    }

    /**
     * 拒答族内部再分轴，优先级固定：超时 ＞ 证据 ＞ 入参 ＞ 上游。
     *
     * <p>顺序理由：超时是唯一"重跑可能成立"的形态（{@code WorkflowContracts} 的
     * {@code Repeatability.retryKinds} 在册），必须先于"内容性不足"暴露；
     * 证据轴是主题判据（本代三类负向之一）；入参轴是调用方责任；
     * 上游轴兜底，避免把未知失败洗成证据不足。</p>
     */
    private static MainlineOutcome deriveFromRefusal(WorkflowStage stage, WorkflowFailureCode code) {
        if (code != null && TIMEOUT_CODES.contains(code)) {
            return REFUSED_GENERATION_TIMEOUT;
        }
        if (stage == WorkflowStage.NO_HIT || stage == WorkflowStage.NO_USABLE_CONTEXT
                || stage == WorkflowStage.EVIDENCE_CONFLICT
                || stage == WorkflowStage.RETRIEVAL_FAILED) {
            return REFUSED_NO_EVIDENCE;
        }
        if (code != null && EVIDENCE_CODES.contains(code)) {
            return REFUSED_NO_EVIDENCE;
        }
        if (stage == WorkflowStage.ARGS_INVALID) {
            return REFUSED_CLASSIFICATION_INVALID;
        }
        if (code != null && CLASSIFY_CODES.contains(code)) {
            return REFUSED_CLASSIFICATION_INVALID;
        }
        if (stage == WorkflowStage.GENERATION_FAILED || stage == WorkflowStage.TOOL_ERROR) {
            return UPSTREAM_UNAVAILABLE;
        }
        if (code != null && UPSTREAM_CODES.contains(code)) {
            return UPSTREAM_UNAVAILABLE;
        }
        throw new IllegalArgumentException("ML_DEF_OUTCOME_UNMAPPED: stage=" + stage
                + " code=" + (code == null ? "" : code.code()));
    }
}
