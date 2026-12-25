package com.zl.d72.workflow.route;

import com.zl.d72.workflow.model.WorkflowFailureCode;
import com.zl.d72.workflow.model.WorkflowVerdict;
import com.zl.d72.workflow.route.IntentRouter;
import com.zl.d72.workflow.route.RouteBranch;
import com.zl.d72.workflow.route.RouteConfidence;
import com.zl.d72.workflow.route.RouteSignals;

import java.util.List;

/**
 * 路由决策出口（路由与业务分支的唯一结论件，交付物②③都从它现算）。
 *
 * <p><b>构造期自检是本件的核心，不是装饰</b>：三条不变量在 record 构造器里抛异常——
 * ①{@link RouteConfidence#LOW} 必须落 {@link RouteBranch#CLARIFY} 且不得派发（R3）；
 * ②拒绝必须带在册码（R4，杜绝"拒绝了但说不出为什么"）；
 * ③{@code dispatched} 为真时分支必须可执行（结构性排除"澄清轨被派发"）。
 * 这样任何绕过 {@link IntentRouter} 的手工构造都会当场炸，而不是等到台账对账才发现账实不符。</p>
 *
 * <p><b>结论三轴各取在册枚举</b>：分支（{@link RouteBranch}，本代净增）、
 * 置信档（{@link RouteConfidence}，本代净增）、裁决与失败码
 * （{@link WorkflowVerdict}／{@link WorkflowFailureCode}，<b>D64 在册零扩枚</b>）。
 * 对外只需前两轴即可解释，后两轴保证与主链、状态轴、工具台账同词表。</p>
 *
 * @param branch     决策分支（低置信或无锚时恒 {@link RouteBranch#CLARIFY}）
 * @param confidence 置信档
 * @param verdict    对外裁决（在册 6 值之一）
 * @param failureCode 失败码；无失败为 {@code null}
 * @param signals    打分快照（可解释性载体）
 * @param dispatched 是否派发执行体（澄清与拒绝恒 false）
 * @param rationale  判定依据码（封闭短语集，零原文；供交付物③逐条列机制）
 * @author  项目迭代（路由与业务分支）
 */
public record RouteDecision(RouteBranch branch,
                            RouteConfidence confidence,
                            WorkflowVerdict verdict,
                            WorkflowFailureCode failureCode,
                            RouteSignals signals,
                            boolean dispatched,
                            List<String> rationale) {

    public RouteDecision {
        rationale = List.copyOf(rationale);
        if (branch == null || confidence == null || verdict == null || signals == null) {
            throw new IllegalArgumentException("RT_DECISION_FIELD_MISSING: 决策四轴不可为 null");
        }
        if (confidence.mustClarify() && branch != RouteBranch.CLARIFY) {
            throw new IllegalStateException("RT_DECISION_LOW_NOT_CLARIFY: 低置信必须落澄清轨，实="
                    + branch.name());
        }
        if (confidence.mustClarify() && dispatched) {
            throw new IllegalStateException("RT_DECISION_LOW_DISPATCHED: 低置信不得派发执行体");
        }
        if (verdict == WorkflowVerdict.DENIED && failureCode == null) {
            throw new IllegalStateException("RT_DECISION_DENIED_CODE_ABSENT: 拒绝必须带在册失败码");
        }
        if (verdict != WorkflowVerdict.DENIED && failureCode != null) {
            throw new IllegalStateException("RT_DECISION_CODE_WITHOUT_DENIAL: 非拒绝却带失败码，实="
                    + failureCode.name());
        }
        if (dispatched && !branch.isExecutable()) {
            throw new IllegalStateException("RT_DECISION_NON_EXECUTABLE_DISPATCH: 兜底轨不可派发，实="
                    + branch.name());
        }
    }

    /** 高／中置信且准入通过：派发业务分支。 */
    static RouteDecision dispatched(RouteBranch branch, RouteConfidence confidence, RouteSignals signals) {
        return new RouteDecision(branch, confidence, branch.verdictOnAllow(), null, signals, true,
                List.of("ANCHOR_HIT", "GATE_OPEN"));
    }

    /** 低置信或零锚：落澄清轨，零派发。 */
    static RouteDecision clarify(RouteConfidence confidence, RouteSignals signals, String reason) {
        return new RouteDecision(RouteBranch.CLARIFY, confidence, WorkflowVerdict.CLARIFY, null,
                signals, false, List.of(reason));
    }

    /** 准入未过：保留主名分支事实，但裁决为拒绝、派发为否。 */
    static RouteDecision denied(RouteBranch branch, RouteConfidence confidence, RouteSignals signals,
                                WorkflowFailureCode code) {
        return new RouteDecision(branch, confidence, WorkflowVerdict.DENIED, code, signals, false,
                List.of("GATE_CLOSED", "TOOL_LAYER_RECHECK_KEPT"));
    }

    /** 是否走了兜底轨（含低置信与零锚两种成因）。 */
    public boolean isClarify() {
        return branch == RouteBranch.CLARIFY;
    }

    /** 是否被拒绝（R4 的断言点位）。 */
    public boolean isDenied() {
        return verdict == WorkflowVerdict.DENIED;
    }

    /** 台账侧失败码列写空串的口径（沿用 {@code WorkflowRunRecorder.NO_FAILURE} 纪律）。 */
    public String failureCodeOrBlank() {
        return failureCode == null ? "" : failureCode.name();
    }
}
