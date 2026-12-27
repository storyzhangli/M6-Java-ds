package com.zl.d74.workflow.eval;

import com.zl.d74.workflow.eval.EvalCategory;
import com.zl.d74.workflow.eval.EvalCriterion;
import com.zl.d74.workflow.eval.EvalEvidenceSpec;
import com.zl.d74.workflow.eval.EvalReplayRunner;
import com.zl.d74.workflow.model.WorkflowFailureCode;
import com.zl.d74.workflow.model.WorkflowVerdict;
import com.zl.d74.workflow.route.RouteBranch;
import com.zl.d74.workflow.route.RouteConfidence;
import com.zl.d74.workflow.route.RouteDecision;
import com.zl.d74.workflow.state.WorkflowRunState;

import java.util.List;
import java.util.Objects;

/**
 * 一条工作流评测样例（不可变值件；数据集的一行＝本件的一个实例）。
 *
 * <p><b>设计立场：定义与结果分离</b>。本件只承载"预期"，不含任何判定；
 * 观测值一律由 {@link EvalReplayRunner} 调在册件现算。这一分界与仓内既有评测形制同轴
 * （{@code e2e.ScenarioRecord} 用四个工厂把"定义"与"结果"分成两类件），
 * 好处是首轮结果翻面时能立刻分辨"样例写错了"还是"被评的件变了"。</p>
 *
 * <p><b>装载期就把能炸的先炸掉</b>：构造子里做了五类校验——标识形态、类别与轴的匹配、
 * 枚举在册性、终态合法可达、判据齐备与不重复。之所以不在回放期做，是因为
 * "样例本身不自洽"与"被测行为变了"必须一眼可分：前者是数据缺陷（装载即拒），
 * 后者才是评测结论（进误分类清单）。</p>
 *
 * @param id        样例标识（{@code WWE-} ＋ 两位数字，全集唯一）
 * @param title     中文题面（只用于证据件展示，禁参与判定）
 * @param category  业务类别
 * @param turn      路由输入轴
 * @param route     路由预期轴
 * @param evidence  证据预期轴
 * @param recovery  恢复预期轴（无则 {@code null}）
 * @param approval  审批预期轴（无则 {@code null}）
 * @param finalState 预期业务终态
 * @param criteria  本例声明的成功判据（必含全部核心判据）
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
public record WorkflowEvalCase(String id,
                              String title,
                              EvalCategory category,
                              EvalTurnInput turn,
                              RouteExpectation route,
                              EvalEvidenceSpec evidence,
                              EvalRecoveryStep recovery,
                              EvalApprovalStep approval,
                              WorkflowRunState finalState,
                              List<EvalCriterion> criteria) {

    /** 样例轴位数（结构测试与交付物同源引用）。 */
    public static final int AXIS_WIDTH = 10;

    /** 标识形态（封闭：两代前缀＋两位序，禁自由命名）。 */
    public static final String ID_PATTERN = "^WWE-\\d{2}$";

    public WorkflowEvalCase {
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(turn, "turn");
        Objects.requireNonNull(evidence, "evidence");
        Objects.requireNonNull(criteria, "criteria");
        criteria = List.copyOf(criteria);
        if (id == null || !id.matches(ID_PATTERN)) {
            throw new IllegalArgumentException("WF_EVAL_ID_FORM: 样例标识须为 " + ID_PATTERN
                    + " 形态（实=" + id + "）");
        }
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("WF_EVAL_TITLE_BLANK: " + id + " 缺题面");
        }
        Objects.requireNonNull(finalState, "finalState");
        // ① 类别决定必须出现哪些轴（缺轴即拒，禁"回放时才发现没数据"）。
        if (category.needsApproval() && approval == null) {
            throw new IllegalArgumentException("WF_EVAL_AXIS_MISSING: " + id + " 类别 " + category
                    + " 要求审批轴，实为 null");
        }
        if (category.needsFailure() && recovery == null) {
            throw new IllegalArgumentException("WF_EVAL_AXIS_MISSING: " + id + " 类别 " + category
                    + " 要求恢复轴，实为 null");
        }
        if (!category.needsApproval() && approval != null) {
            throw new IllegalArgumentException("WF_EVAL_AXIS_SURPLUS: " + id + " 类别 " + category
                    + " 不应携带审批轴（会让分桶数与样例数不等）");
        }
        if (!category.needsFailure() && recovery != null) {
            throw new IllegalArgumentException("WF_EVAL_AXIS_SURPLUS: " + id + " 类别 " + category
                    + " 不应携带恢复轴");
        }
        // ② 证据轴的正反两向必须与类别语义一致。
        if (category.evidenceRequired() != evidence.requireHit()) {
            throw new IllegalArgumentException("WF_EVAL_EVIDENCE_AXIS_CONFLICT: " + id + " 类别 "
                    + category + " 要求 requireHit=" + category.evidenceRequired()
                    + "，实=" + evidence.requireHit());
        }
        // ③ 判据齐备与不重复。
        List<String> missing = EvalCriterion.missingCore(criteria);
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("WF_EVAL_CRITERION_CORE_MISSING: " + id
                    + " 缺核心判据 " + missing + "（在册核心 " + EvalCriterion.coreCriteria().size() + " 条）");
        }
        if (criteria.stream().distinct().count() != criteria.size()) {
            throw new IllegalArgumentException("WF_EVAL_CRITERION_DUP: " + id + " 判据重复 " + criteria);
        }
        if (evidence.requireHit() && !criteria.contains(EvalCriterion.EVIDENCE_HIT)) {
            throw new IllegalArgumentException("WF_EVAL_CRITERION_AXIS_MISMATCH: " + id
                    + " 声明了必须命中证据却未声明 EVIDENCE_HIT 判据");
        }
        if (!evidence.requireHit() && !criteria.contains(EvalCriterion.EVIDENCE_ABSENT)) {
            throw new IllegalArgumentException("WF_EVAL_CRITERION_AXIS_MISMATCH: " + id
                    + " 声明了必须无据却未声明 EVIDENCE_ABSENT 判据");
        }
        if (recovery != null && !criteria.contains(EvalCriterion.RECOVERY_DISPOSITION)) {
            throw new IllegalArgumentException("WF_EVAL_CRITERION_AXIS_MISMATCH: " + id
                    + " 携带恢复轴却未声明 RECOVERY_DISPOSITION 判据");
        }
        if (approval != null && !criteria.contains(EvalCriterion.APPROVAL_REASON_KEPT)) {
            throw new IllegalArgumentException("WF_EVAL_CRITERION_AXIS_MISMATCH: " + id
                    + " 携带审批轴却未声明 APPROVAL_REASON_KEPT 判据");
        }
        // ④ 终态两判据（FINAL_STATE_REACHABLE／VERDICT_STATE_COHERENT）已列为核心判据，
        //    由上面的 missingCore 统一把关，此处不再重复一条会漂移的分支判据。
    }

    /** 样例标识（遮蔽 record 访问器以便在异常文案里稳定取值）。 */
    public String caseId() {
        return id;
    }

    /** 路由预期轴（在册类型化视图）。 */
    public RouteExpectation routeAxis() {
        return route;
    }

    /**
     * 路由预期（四轴＋依据码；全部用在册类型，零字符串猜测）。
     *
     * @param branch        预期主名分支
     * @param confidence    预期置信档
     * @param verdict       预对外裁决
     * @param dispatched    预期是否派发执行体
     * @param failureCode   预期失败码；无拒绝时传 {@code null}
     * @param rationaleAny  预期判定依据（至少命中其一即算解释成立；空表＝不约束）
     */
    public record RouteExpectation(RouteBranch branch,
                                   RouteConfidence confidence,
                                   WorkflowVerdict verdict,
                                   boolean dispatched,
                                   WorkflowFailureCode failureCode,
                                   List<String> rationaleAny) {

        /** 本轴字段位数。 */
        public static final int AXIS_WIDTH = 6;

        public RouteExpectation {
            Objects.requireNonNull(branch, "branch");
            Objects.requireNonNull(confidence, "confidence");
            Objects.requireNonNull(verdict, "verdict");
            rationaleAny = rationaleAny == null ? List.of() : List.copyOf(rationaleAny);
            // 结论轴与拒绝码互检：这条闸与 RouteDecision 构造期同口径，
            // 但作用在"预期侧"——写错的预期应在装载期就被拒，而不是让回放去迁就它。
            if (verdict == WorkflowVerdict.DENIED && failureCode == null) {
                throw new IllegalArgumentException("WF_EVAL_EXPECT_DENIED_CODE_ABSENT: 预期 DENIED 必须给失败码");
            }
            if (verdict != WorkflowVerdict.DENIED && failureCode != null) {
                throw new IllegalArgumentException("WF_EVAL_EXPECT_CODE_WITHOUT_DENIAL: 非 DENIED 不得带失败码（实="
                        + failureCode + "）");
            }
            if (!branch.isExecutable() && dispatched) {
                throw new IllegalArgumentException("WF_EVAL_EXPECT_NON_EXECUTABLE_DISPATCH: " + branch
                        + " 不可派发执行体，预期 dispatched 必须为 false");
            }
            if (verdict == WorkflowVerdict.DENIED && dispatched) {
                throw new IllegalArgumentException("WF_EVAL_EXPECT_DENIED_DISPATCHED: 拒绝不得派发");
            }
        }

        /** 从在册判定结果取同一形制的预期视图（供回归对照与证据件导出）。 */
        public static RouteExpectation of(RouteDecision decision) {
            return new RouteExpectation(decision.branch(), decision.confidence(), decision.verdict(),
                    decision.dispatched(), decision.failureCode(), List.of());
        }
    }
}
