package com.zl.d73.workflow.eval;

import com.zl.d73.workflow.approval.ApprovalFlowDecision;
import com.zl.d73.workflow.approval.ApprovalFlowPolicy;
import com.zl.d73.workflow.eval.EvalApprovalStep;
import com.zl.d73.workflow.eval.EvalCriterion;
import com.zl.d73.workflow.eval.EvalReplayResult;
import com.zl.d73.workflow.eval.WorkflowEvalCase;
import com.zl.d73.workflow.eval.WorkflowEvalRound;
import com.zl.d73.workflow.failure.RecoveryDecision;
import com.zl.d73.workflow.failure.RecoveryDisposition;
import com.zl.d73.workflow.failure.RecoveryPolicy;
import com.zl.d73.workflow.model.WorkflowFailureCode;
import com.zl.d73.workflow.model.WorkflowVerdict;
import com.zl.d73.workflow.route.RouteBranch;
import com.zl.d73.workflow.route.RouteDecision;
import com.zl.d73.workflow.route.RouteGate;
import com.zl.d73.workflow.state.WorkflowRunState;
import com.zl.d73.workflow.state.WorkflowStateTransitions;
import com.zl.d73.workflow.route.IntentRouter;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 评测回放器（DEC-04 甲：<b>只调在册判定面真跑，本包零复刻判定逻辑</b>）。
 *
 * <p><b>为什么这是本代最要紧的一条纪律</b>：评测集一旦自带一套判定逻辑，
 * 它就永远"自评自绿"——被测件怎么改都不会红。本件的每一次判定都是
 * {@link IntentRouter}／{@code ApprovalFlowPolicy}／{@code RecoveryPolicy}／
 * {@code WorkflowStateTransitions} 的调用结果，本包内不出现任何一条
 * "如果分数大于几就判某支"的复刻分支。</p>
 *
 * <p><b>零模型、零网络、零库</b>：路由与恢复判定本身是确定性纯函数，审批判定也是
 * （{@code ApprovalFlowPolicy} 是纯函数判定件）。因此 24 例回放可以在毫秒级重复执行，
 * 首轮结果可被任何人在本机复算——这是"业务成功标准"能作为门禁的前提。</p>
 *
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
public final class EvalReplayRunner {

    /** 在册判定依据码集（现扫 {@code RouteDecision} 三工厂的实际产出，禁自由文案）。 */
    public static final Set<String> RATIONALE_CODES = Set.of(
            "ANCHOR_HIT", "GATE_OPEN", "GATE_CLOSED", "TOOL_LAYER_RECHECK_KEPT",
            "NO_ANCHOR_HIT", "ANCHOR_TIE", "LOW_MARGIN");

    /** 观测轴键序（首轮结果表的列序单源，禁两侧各排一次）。 */
    public static final List<String> AXIS_KEYS = List.of(
            "branch", "confidence", "verdict", "dispatched", "failureCode", "rationale",
            "topScore", "margin", "matchedChunks", "recoverySource", "recoveryDisposition",
            "recoveryReason", "recoveryClosingState", "recoveryRedrive", "approvalEvent", "approvalReason",
            "approvalStateTo", "approvalReleased", "observedFinalState", "coherentSet", "expectedFinalState");

    private final IntentRouter router;
    private final RecoveryPolicy recoveryPolicy;
    private final EvalCorpus corpus;

    public EvalReplayRunner(IntentRouter router, RecoveryPolicy recoveryPolicy, EvalCorpus corpus) {
        this.router = Objects.requireNonNull(router, "router");
        this.recoveryPolicy = Objects.requireNonNull(recoveryPolicy, "recoveryPolicy");
        this.corpus = Objects.requireNonNull(corpus, "corpus");
    }

    /** 标准装配：在册路由件＋在册恢复策略单例＋在册语料视图。 */
    public static EvalReplayRunner standard(EvalCorpus corpus) {
        return new EvalReplayRunner(new IntentRouter(), RecoveryPolicy.standard(), corpus);
    }

    /** 单例回放（判定面抛错即判 {@link EvalVerdict#BLOCKED}，禁把异常冒穿整轮）。 */
    public EvalReplayResult replay(WorkflowEvalCase c) {
        Objects.requireNonNull(c, "case");
        List<String> axes = new ArrayList<>(AXIS_KEYS.size());
        List<EvalReplayResult.Assertion> assertions = new ArrayList<>(c.criteria().size());
        try {
            RouteDecision decision = router.route(c.turn().toRequest(), c.turn().facts());
            add(axes, "branch", decision.branch().name());
            add(axes, "confidence", decision.confidence().name());
            add(axes, "verdict", decision.verdict().name());
            add(axes, "dispatched", String.valueOf(decision.dispatched()));
            add(axes, "failureCode", decision.failureCodeOrBlank());
            add(axes, "rationale", String.join("+", decision.rationale()));
            add(axes, "topScore", String.valueOf(decision.signals().topScore()));
            add(axes, "margin", String.valueOf(decision.signals().margin()));
            List<String> matched = c.evidence().matchedChunks(corpus);
            add(axes, "matchedChunks", matched.isEmpty() ? "-" : String.join("+", matched));
            RecoveryDecision recovery = c.recovery() == null ? null : recoveryPolicy.decide(c.recovery().toContext());
            if (recovery == null) {
                add(axes, "recoverySource", "-");
                add(axes, "recoveryDisposition", "-");
                add(axes, "recoveryReason", "-");
                add(axes, "recoveryClosingState", "-");
                add(axes, "recoveryRedrive", "-");
            } else {
                add(axes, "recoverySource", recovery.source() == null ? "-" : recovery.source().name());
                add(axes, "recoveryDisposition", recovery.disposition().name());
                add(axes, "recoveryReason", recovery.reason().name());
                add(axes, "recoveryClosingState", recovery.closingState().name());
                add(axes, "recoveryRedrive", String.valueOf(recovery.permitsRedrive()));
            }
            ApprovalFlowDecision approval = c.approval() == null ? null
                    : ApprovalFlowPolicy.decide(c.approval().toContext());
            if (approval == null) {
                add(axes, "approvalEvent", "-");
                add(axes, "approvalReason", "-");
                add(axes, "approvalStateTo", "-");
                add(axes, "approvalReleased", "-");
            } else {
                add(axes, "approvalEvent", approval.event().name());
                add(axes, "approvalReason", approval.reasonCode());
                add(axes, "approvalStateTo", EvalApprovalStep.stateToText(approval));
                add(axes, "approvalReleased", String.valueOf(approval.released()));
            }
            // 终态权威分级（本包唯一"编排"处，判定仍全部来自在册件）：
            //   有恢复轴 → 取 RecoveryDecision.closingState()；
            //   有审批轴 → stateTo 非空取之，不推进事件回落入参 stateFrom；
            //   两轴皆无 → 取路由 verdict 的在册映射态。
            // 路由映射只在无失败轴时使用：否则会出现"路由 ANSWER 却判 FAILED"的假矛盾（设计期实测）。
            // 终态权威分级（本包唯一"编排"处，判定面仍全部来自在册件）：
            //   有恢复轴 → 取 RecoveryDecision.closingState()；
            //   有审批轴 → 推进事件取 stateTo，不推进事件（无权限／窗口失效／重复回显）回落挂起行当前态；
            //   两轴皆无 → 取路由结论轴的在册映射态。
            // 路由映射只在无失败轴时使用：否则会出现"路由 ANSWER 却判 FAILED"的假矛盾（设计期实测）。
            WorkflowRunState authority = authorityStateOf(c, decision, recovery, approval);
            add(axes, "observedFinalState", authority.name());
            add(axes, "coherentSet", String.join("/",
                    authorityDomainOf(c, decision, approval).stream().map(Enum::name).sorted().toList()));
            add(axes, "expectedFinalState", c.finalState().name());
        } catch (RuntimeException e) {
            return EvalReplayResult.blocked(c.id(), c.category(),
                    e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        for (EvalCriterion criterion : c.criteria()) {
            assertions.add(judge(criterion, c, axes));
        }
        boolean allOk = assertions.stream().allMatch(EvalReplayResult.Assertion::ok);
        return allOk
                ? EvalReplayResult.pass(c.id(), c.category(), assertions, axes)
                : EvalReplayResult.fail(c.id(), c.category(), assertions, axes);
    }

    /** 整轮回放（首轮结果与交付件同源）。 */
    public List<EvalReplayResult> replayAll(List<WorkflowEvalCase> cases) {
        List<EvalReplayResult> out = new ArrayList<>(cases.size());
        for (WorkflowEvalCase c : cases) {
            out.add(replay(c));
        }
        return List.copyOf(out);
    }

    /** 整轮汇总（首轮结果件的数字来源）。 */
    public WorkflowEvalRound round(List<WorkflowEvalCase> cases) {
        return WorkflowEvalRound.of(replayAll(cases));
    }

    // ==================== 断言实现 ====================

    private static EvalReplayResult.Assertion judge(EvalCriterion criterion, WorkflowEvalCase c,
                                                   List<String> axes) {
        return switch (criterion) {
            case ROUTE_BRANCH -> eq(criterion, c.routeAxis().branch().name(), axis(axes, "branch"));
            case ROUTE_CONFIDENCE -> eq(criterion, c.routeAxis().confidence().name(), axis(axes, "confidence"));
            case ROUTE_VERDICT -> eq(criterion, c.routeAxis().verdict().name(), axis(axes, "verdict"));
            case RATIONALE_EXPLAINABLE -> rationale(c, axes);
            case DISPATCH_AUTHORITY -> dispatch(c, axes);
            case DENIAL_CODE_ON_AXIS -> denialAxis(c, axes);
            case EVIDENCE_HIT -> evidenceHit(c, axes);
            case EVIDENCE_ABSENT -> evidenceAbsent(c, axes);
            case FINAL_STATE_REACHABLE -> finalState(c, axes);
            case RECOVERY_DISPOSITION -> recovery(c, axes);
            case APPROVAL_REASON_KEPT -> approval(c, axes);
            case VERDICT_STATE_COHERENT -> coherent(c, axes);
        };
    }

    private static EvalReplayResult.Assertion eq(EvalCriterion criterion, String expected, String observed) {
        return new EvalReplayResult.Assertion(criterion, expected.equals(observed), expected, observed);
    }

    /** 依据可解释：非空、全在册，且（若声明）与预期依据码有交集。 */
    private static EvalReplayResult.Assertion rationale(WorkflowEvalCase c, List<String> axes) {
        String rationale = axis(axes, "rationale");
        List<String> codes = List.of(rationale.split("\\+"));
        Set<String> unknown = new LinkedHashSet<>();
        for (String code : codes) {
            if (!RATIONALE_CODES.contains(code)) {
                unknown.add(code);
            }
        }
        List<String> wanted = c.routeAxis().rationaleAny();
        boolean intersects = wanted.isEmpty() || !wanted.stream().filter(codes::contains).toList().isEmpty();
        boolean ok = !rationale.isBlank() && unknown.isEmpty() && intersects;
        return new EvalReplayResult.Assertion(EvalCriterion.RATIONALE_EXPLAINABLE, ok,
                wanted.isEmpty() ? "在册码集 " + RATIONALE_CODES.size() + " 值内"
                        : "命中其一 " + String.join("/", wanted),
                rationale + (unknown.isEmpty() ? "" : " 未知码=" + unknown));
    }

    /** 派发权一致性：预期位相同，且真派发只可能发生在可执行分支上。 */
    private static EvalReplayResult.Assertion dispatch(WorkflowEvalCase c, List<String> axes) {
        boolean observed = Boolean.parseBoolean(axis(axes, "dispatched"));
        boolean expected = c.routeAxis().dispatched();
        boolean executable = RouteBranch.of(axis(axes, "branch")).isExecutable();
        boolean coherent = !observed || executable;
        boolean ok = observed == expected && coherent;
        return new EvalReplayResult.Assertion(EvalCriterion.DISPATCH_AUTHORITY, ok,
                expected + "（分支可执行=" + executable + "）", String.valueOf(observed));
    }

    /** 拒绝码与裁决互检，且码必须在 {@link RouteGate} 拒绝轴内（在册零扩枚举承诺的执行点）。 */
    private static EvalReplayResult.Assertion denialAxis(WorkflowEvalCase c, List<String> axes) {
        String verdict = axis(axes, "verdict");
        String code = axis(axes, "failureCode");
        WorkflowFailureCode expectedCode = c.routeAxis().failureCode();
        boolean denied = WorkflowVerdict.DENIED.name().equals(verdict);
        boolean hasCode = !code.isEmpty() && !"-".equals(code);
        boolean onAxis = !hasCode || RouteGate.isOnAxisFailureCode(code);
        boolean equalsExpected = hasCode == (expectedCode != null)
                && (!hasCode || expectedCode.name().equals(code));
        boolean ok = denied == hasCode && onAxis && equalsExpected;
        return new EvalReplayResult.Assertion(EvalCriterion.DENIAL_CODE_ON_AXIS, ok,
                expectedCode == null ? "无码" : expectedCode.name() + "（轴内）",
                hasCode ? code + "（轴内=" + onAxis + "）" : "无码");
    }

    private static EvalReplayResult.Assertion evidenceHit(WorkflowEvalCase c, List<String> axes) {
        List<String> matched = split(axis(axes, "matchedChunks"));
        int floor = c.evidence().minChunks();
        List<String> missing = new ArrayList<>();
        for (String declared : c.evidence().chunkIds()) {
            if (!matched.contains(declared)) {
                missing.add(declared);
            }
        }
        boolean ok = matched.size() >= floor && missing.isEmpty();
        return new EvalReplayResult.Assertion(EvalCriterion.EVIDENCE_HIT, ok,
                ">=" + floor + " 且含 " + String.join("/", c.evidence().chunkIds()),
                matched.size() + " 命中" + (missing.isEmpty() ? "" : "，未命中声明块 " + missing));
    }

    private static EvalReplayResult.Assertion evidenceAbsent(WorkflowEvalCase c, List<String> axes) {
        List<String> matched = split(axis(axes, "matchedChunks"));
        return new EvalReplayResult.Assertion(EvalCriterion.EVIDENCE_ABSENT, matched.isEmpty(),
                "确无命中", matched.isEmpty() ? "0 命中" : matched.size() + " 命中=" + matched);
    }

    /** 终态必须落在该例权威分级给出的在册允许域内（业务终态"已固定且可达"的一半）。 */
    private static EvalReplayResult.Assertion finalState(WorkflowEvalCase c, List<String> axes) {
        List<String> domain = List.of(axis(axes, "coherentSet").split("/"));
        boolean ok = domain.contains(c.finalState().name());
        return new EvalReplayResult.Assertion(EvalCriterion.FINAL_STATE_REACHABLE, ok,
                "在册允许域 " + String.join("/", domain), c.finalState().name());
    }
    /** 恢复轴四断言合一：源、处置、判定码、收口态、重驱位。 */
    private static EvalReplayResult.Assertion recovery(WorkflowEvalCase c, List<String> axes) {
        EvalRecoveryStep step = c.recovery();
        if (step == null) {
            return new EvalReplayResult.Assertion(EvalCriterion.RECOVERY_DISPOSITION, false,
                    "该例应声明恢复轴", "恢复轴缺失");
        }
        String source = axis(axes, "recoverySource");
        String disposition = axis(axes, "recoveryDisposition");
        String reason = axis(axes, "recoveryReason");
        String closing = axis(axes, "recoveryClosingState");
        String redrive = axis(axes, "recoveryRedrive");
        boolean sourceOk = step.expectedSource().isEmpty() ? "-".equals(source)
                : step.expectedSource().equals(source);
        boolean ok = sourceOk
                && step.expectedDisposition().equals(disposition)
                && step.expectedReason().equals(reason)
                && step.expectedClosingState().equals(closing)
                && String.valueOf(step.expectedRedrive()).equals(redrive);
        return new EvalReplayResult.Assertion(EvalCriterion.RECOVERY_DISPOSITION, ok,
                step.expectedSource() + "/" + step.expectedDisposition() + "/" + step.expectedReason()
                        + "/" + step.expectedClosingState() + "/redrive=" + step.expectedRedrive(),
                source + "/" + disposition + "/" + reason + "/" + closing + "/redrive=" + redrive);
    }

    /** 审批轴：事件、依据码（必须 {@code AP_FLOW_} 前缀）、目标态、放行位。 */
    private static EvalReplayResult.Assertion approval(WorkflowEvalCase c, List<String> axes) {
        EvalApprovalStep step = c.approval();
        if (step == null) {
            return new EvalReplayResult.Assertion(EvalCriterion.APPROVAL_REASON_KEPT, false,
                    "该例应声明审批轴", "审批轴缺失");
        }
        String event = axis(axes, "approvalEvent");
        String reason = axis(axes, "approvalReason");
        String stateTo = axis(axes, "approvalStateTo");
        String released = axis(axes, "approvalReleased");
        boolean ok = step.expectedEvent().equals(event)
                && step.expectedReason().equals(reason)
                && step.expectedStateTo().equals(stateTo)
                && String.valueOf(step.expectedReleased()).equals(released)
                && reason.startsWith(EvalApprovalStep.REASON_PREFIX);
        return new EvalReplayResult.Assertion(EvalCriterion.APPROVAL_REASON_KEPT, ok,
                step.expectedEvent() + "/" + step.expectedReason() + "/to=" + dash(step.expectedStateTo())
                        + "/released=" + step.expectedReleased(),
                event + "/" + reason + "/to=" + dash(stateTo) + "/released=" + released);
    }

    /**
     * 结论轴与业务终态不自相矛盾（本代定义的业务成功标准轴）。
     *
     * <p>比较对象是 {@code observedFinalState}——由 {@link #authorityStateOf} 按<b>权威分级</b>现算：
     * 样例带恢复轴时终态权威是 {@code RecoveryPolicy} 现算的收口态；带审批轴时是
     * {@code ApprovalFlowPolicy} 现算的 {@code stateTo}，不推进事件（无权限／窗口失效／重复回显）
     * 状态轴不动、终态回落挂起行当前态；两轴皆无才回落到路由结论轴的在册映射
     * （{@code ANSWER→SUCCEEDED}、{@code CLARIFY→WAITING_INPUT}、{@code DENIED→FAILED}、
     * {@code DEFER_TO_HUMAN→WAITING_APPROVAL}）。</p>
     *
     * <p>这条分级不是为了"让样例变绿"，而是承认一个在册事实：
     * <b>路由的结论轴不等于业务结论轴</b>——路由说"该答"，检索为空时业务侧照样受控收口。
     * 把两者混为一谈是本主题最容易被写错的判据（设计期即因混用出现"路由 ANSWER 却判 FAILED"的假矛盾）。</p>
     */
    private static EvalReplayResult.Assertion coherent(WorkflowEvalCase c, List<String> axes) {
        String authority = axis(axes, "observedFinalState");
        String source = c.recovery() != null ? "恢复策略收口态"
                : (c.approval() != null
                        ? (axis(axes, "approvalStateTo").equals("-")
                                ? "不推进事件，终态＝挂起行当前态" : "审批推进目标态")
                        : "路由结论轴在册映射");
        return new EvalReplayResult.Assertion(EvalCriterion.VERDICT_STATE_COHERENT,
                c.finalState().name().equals(authority), source + " " + authority, c.finalState().name());
    }

    /**
     * 该例终态的在册允许域（{@code FINAL_STATE_REACHABLE} 的分母）。
     *
     * <p>允许域按权威分级取不同来源，而不是统一取"矩阵自 {@code CREATED} 的可达集"：
     * 后者会把 {@code RUNNING} 这类"本轮未收口、待续链"的中间态也判为合法终态，
     * 使"最终状态已固定"这条业务标准失去约束力。</p>
     *
     * <ul>
     *   <li><b>恢复轴在</b>：取 {@link RecoveryDisposition} 四值自带的收口态并集，
     *       再并在册预算闸观测到的 {@code EXPIRED}（{@code TERMINATE} 配 {@code EXPIRED}）。</li>
     *   <li><b>审批轴在</b>：取挂起行当前态 ∪ {@link WorkflowStateTransitions#legalSuccessors} 的在册后继
     *       （不推进事件时终态就是当前态，推进事件时必须是矩阵合法边）。</li>
     *   <li><b>两轴皆无</b>：取路由结论轴的在册映射态集。</li>
     * </ul>
     */
    static Set<WorkflowRunState> authorityDomainOf(WorkflowEvalCase c, RouteDecision d,
            ApprovalFlowDecision a) {
        if (c.recovery() != null) {
            Set<WorkflowRunState> domain = new LinkedHashSet<>();
            for (RecoveryDisposition disposition : RecoveryDisposition.values()) {
                domain.add(disposition.closingState());
            }
            domain.add(WorkflowRunState.EXPIRED);
            return Set.copyOf(domain);
        }
        if (c.approval() != null) {
            Set<WorkflowRunState> domain = new LinkedHashSet<>(
                    WorkflowStateTransitions.legalSuccessors(c.approval().stateFromEnum()));
            domain.add(c.approval().stateFromEnum());
            return Set.copyOf(domain);
        }
        return routeCoherentStates(d);
    }

    /** 结论轴到业务态的在册映射集（仅在无失败轴时充当终态权威）。 */
    static Set<WorkflowRunState> routeCoherentStates(RouteDecision d) {
        WorkflowVerdict verdict = d.verdict();
        return switch (verdict) {
            case ANSWER -> Set.of(WorkflowRunState.SUCCEEDED);
            case CLARIFY -> Set.of(WorkflowRunState.WAITING_INPUT);
            case DENIED -> Set.of(WorkflowRunState.FAILED);
            case DEFER_TO_HUMAN -> Set.of(WorkflowRunState.WAITING_APPROVAL,
                    WorkflowRunState.SUCCEEDED, WorkflowRunState.CANCELLED);
            case REFUSE, CONFLICT -> Set.of(WorkflowRunState.SUCCEEDED,
                    WorkflowRunState.FAILED, WorkflowRunState.EXPIRED);
        };
    }

    /**
     * 无失败轴时的路由主链收口态（确定性取值，不用允许域首元素——{@code Set} 无序会随机误判）。
     *
     * <p>在册依据：{@code DEFER_TO_HUMAN} 的可执行分支是草稿支，主链落人工挂起；
     * {@code REFUSE}/{@code CONFLICT} 是风险闸与冲突闸的拒绝轨，链不再推进即记失败。</p>
     */
    static WorkflowRunState routePrimaryState(RouteDecision d) {
        return switch (d.verdict()) {
            case ANSWER -> WorkflowRunState.SUCCEEDED;
            case CLARIFY -> WorkflowRunState.WAITING_INPUT;
            case DENIED, REFUSE, CONFLICT -> WorkflowRunState.FAILED;
            case DEFER_TO_HUMAN -> WorkflowRunState.WAITING_APPROVAL;
        };
    }

    /** 在册权威现算的终态（与样例声明无关，故可用来证伪声明）。 */
    static WorkflowRunState authorityStateOf(WorkflowEvalCase c, RouteDecision d,
            RecoveryDecision r, ApprovalFlowDecision a) {
        if (r != null) {
            return r.closingState();
        }
        if (a != null) {
            return a.stateTo() != null ? a.stateTo() : c.approval().stateFromEnum();
        }
        return routePrimaryState(d);
    }

    private static void add(List<String> axes, String key, String value) {
        axes.add(key + "=" + value);
    }

    private static String axis(List<String> axes, String key) {
        String prefix = key + "=";
        for (String item : axes) {
            if (item.startsWith(prefix)) {
                return item.substring(prefix.length());
            }
        }
        return "";
    }

    private static List<String> split(String value) {
        if (value == null || value.isBlank() || "-".equals(value)) {
            return List.of();
        }
        return List.of(value.split("\\+"));
    }

    private static String dash(String value) {
        return value == null || value.isEmpty() ? "-" : value;
    }
}
