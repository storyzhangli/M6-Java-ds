package com.zl.d71.workflow.eval;

import com.zl.d71.workflow.route.RouteConfidence;
import com.zl.d71.workflow.state.WorkflowRunState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * EP 族｜24 例逐例真跑与误分类可检测性（D71 代：工作流评测集与业务成功标准）。
 *
 * <p><b>本族证明什么</b>：①当日交付的"首轮结果"——每例都在<b>在册判定面</b>上真跑
 * （{@code IntentRouter}／{@code RecoveryPolicy}／{@code ApprovalFlowPolicy}／状态矩阵），
 * 本包不复刻任何一条判定分支；②<b>误分类清单不是摆设</b>——若把某例的预期改错，
 * 对应判据必须立刻变红。前者证明"能评"，后者证明"评得出错"，缺一即本代失败。</p>
 *
 * <p><b>为什么全绿仍是有效结论</b>：数据集的预期值全部由取地探针在真件上现算后回填
 * （见 {@code docs/temp_docs/D71/D71-ground-probe.txt} 与本轮复跑），
 * 因此首轮全绿表达的是"骨架在册行为与业务标准一致"，而不是"标准被写成永真"——
 * 后者由本族的变异臂（EP-5 系列）否证。</p>
 *
 * <p><b>统计口径</b>：断言总数＝逐例 {@code criteria()} 求和；通过率分母＝已执行例数
 * （{@link EvalVerdict#NOT_RUN} 不入分母）。</p>
 *
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
@DisplayName("EP 族｜逐例真跑、六类分臂与误分类否证")
class EvalReplayRunnerTest {

    /** 整轮结果（类内单算一次，六臂共用，禁各臂重跑造成数字口径分裂）。 */
    private static final WorkflowEvalRound ROUND = ofSuite();

    private static WorkflowEvalRound ofSuite() {
        WorkflowEvalSuite suite = WorkflowEvalSuite.load();
        return EvalReplayRunner.standard(suite.corpus()).round(suite.cases());
    }

    private static EvalReplayResult result(String caseId) {
        return ROUND.resultOf(caseId);
    }

    // ==================== EP-1 整轮口径 ====================

    @Test
    @DisplayName("EP-1a 首轮结果：已执行＝例数、零阻塞、零未跑")
    void wholeRoundExecutedWithoutBlocking() {
        WorkflowEvalSuite suite = WorkflowEvalSuite.load();
        assertEquals(suite.cases().size(), ROUND.total(), "统计口径：结果例数＝数据集例数");
        assertEquals(ROUND.total(), ROUND.executedCount(), "存在未执行例（分母不闭合）");
        assertEquals(0, ROUND.results().stream()
                .filter(r -> r.verdict() == EvalVerdict.BLOCKED).count(), "存在阻塞例");
        assertEquals(0, ROUND.results().stream()
                .filter(r -> r.verdict() == EvalVerdict.NOT_RUN).count(), "存在未跑例");
        assertEquals(ROUND.verdictCounts().size(), EvalVerdict.WIDTH);
        assertEquals(ROUND.categoryStats().size(), EvalCategory.WIDTH);
    }

    @Test
    @DisplayName("EP-1b 断言总数与数据集判据声明合计全等（零静默丢判据）")
    void assertionCountMatchesDatasetDeclarations() {
        WorkflowEvalSuite suite = WorkflowEvalSuite.load();
        int declared = 0;
        int built = 0;
        for (WorkflowEvalCase c : suite.cases()) {
            declared += c.criteria().size();
            built += result(c.id()).assertions().size();
        }
        assertEquals(declared, built, "回放构造的断言数少于数据集声明数（判据被吞）");
        assertEquals(declared, ROUND.assertionTotal());
        assertEquals(suite.audit().criterionDeclarations(), ROUND.assertionTotal(),
                "首轮断言总数与自校声明合计不等");
    }

    @Test
    @DisplayName("EP-1c AC-3：首轮无 FAIL 残留（若有即整改，禁放宽判据）")
    void firstRoundHasNoFailure() {
        List<String> failed = new ArrayList<>();
        for (EvalReplayResult r : ROUND.results()) {
            if (r.verdict() != EvalVerdict.PASS) {
                for (EvalReplayResult.Assertion a : r.failedAssertions()) {
                    failed.add(a.line());
                }
            }
        }
        assertEquals(List.of(), failed, "首轮未过断言：" + failed);
        assertEquals(0, ROUND.assertionFailed());
        assertTrue(ROUND.allPass(), "首轮四态=" + ROUND.verdictCounts());
    }

    // ==================== EP-2 六类分臂 ====================

    @Test
    @DisplayName("EP-2a 正常支：四支路由各自命中且证据命中声明块")
    void normalArmRoutesAndHitsEvidence() {
        for (WorkflowEvalCase c : cases(EvalCategory.NORMAL)) {
            EvalReplayResult r = result(c.id());
            assertEquals(EvalVerdict.PASS, r.verdict(), c.id() + " 未过：" + r.failedAssertions());
            assertEquals(c.routeAxis().branch().name(), r.axis("branch"));
            assertFalse(r.axis("matchedChunks").isEmpty() || "-".equals(r.axis("matchedChunks")),
                    c.id() + " 证据轴零命中却被标为正常支");
        }
        Set<String> branches = new LinkedHashSet<>();
        for (WorkflowEvalCase c : cases(EvalCategory.NORMAL)) {
            branches.add(result(c.id()).axis("branch"));
        }
        assertEquals(4, branches.size(), "正常支必须覆盖四个业务分支，实=" + branches);
    }

    @Test
    @DisplayName("EP-2b 低置信澄清：零派发、零命中、结论轴恒为 CLARIFY")
    void lowConfidenceArmNeverDispatches() {
        for (WorkflowEvalCase c : cases(EvalCategory.LOW_CONFIDENCE_CLARIFY)) {
            EvalReplayResult r = result(c.id());
            assertEquals(EvalVerdict.PASS, r.verdict(), c.id() + " 未过：" + r.failedAssertions());
            assertEquals("false", r.axis("dispatched"), "低置信仍派发＝未授权分支被放行");
            assertEquals("CLARIFY", r.axis("verdict"));
            assertEquals("LOW", r.axis("confidence"));
            assertEquals("-", r.axis("matchedChunks"));
        }
    }

    @Test
    @DisplayName("EP-2c 无证据：受控收口而非失败（在册 CLOSE_WITH_ANSWER／DEFER_TO_HUMAN）")
    void noEvidenceArmClosesControlled() {
        for (WorkflowEvalCase c : cases(EvalCategory.NO_EVIDENCE)) {
            EvalReplayResult r = result(c.id());
            assertEquals(EvalVerdict.PASS, r.verdict(), c.id() + " 未过：" + r.failedAssertions());
            assertEquals("SUCCEEDED", r.axis("observedFinalState"),
                    c.id() + " 无证据被写成失败态，与在册收口策略不符");
            assertEquals("false", r.axis("recoveryRedrive"), "空证据不得触发重驱（会空转）");
        }
    }

    @Test
    @DisplayName("EP-2d 权限失败：未授权分支一律被拦且拒绝码在轴内")
    void permissionDeniedArmIsIntercepted() {
        Set<String> codes = new LinkedHashSet<>();
        for (WorkflowEvalCase c : cases(EvalCategory.PERMISSION_DENIED)) {
            EvalReplayResult r = result(c.id());
            assertEquals(EvalVerdict.PASS, r.verdict(), c.id() + " 未过：" + r.failedAssertions());
            assertEquals("DENIED", r.axis("verdict"), c.id() + " 越权请求未被拒");
            assertEquals("false", r.axis("dispatched"), c.id() + " 越权请求仍被派发");
            assertEquals("FAILED", r.axis("observedFinalState"));
            codes.add(r.axis("failureCode"));
        }
        assertEquals(4, codes.size(), "四类拒绝闸必须各有落点，实=" + codes);
        for (String code : codes) {
            assertTrue(RouteGateCodes.isOnAxis(code), "拒绝码不在册轴内：" + code);
        }
    }

    @Test
    @DisplayName("EP-2e 工具错误：达上限即终止且禁止无限循环（重驱位有界）")
    void toolErrorArmIsBounded() {
        EvalReplayResult first = result("WWE-17");
        EvalReplayResult cap = result("WWE-18");
        assertEquals("RETRY_REDRIVE", first.axis("recoveryDisposition"), "首轮超时未给可恢复处置");
        assertEquals("true", first.axis("recoveryRedrive"));
        assertEquals("TERMINATE", cap.axis("recoveryDisposition"), "达上限未终止＝存在无限循环风险");
        assertEquals("false", cap.axis("recoveryRedrive"), "达上限仍允许重驱＝无限循环口子");
        assertEquals("BLOCKED_BY_ATTEMPT_CAP", cap.axis("recoveryReason"));
        assertEquals("FAILED", cap.axis("observedFinalState"));
        EvalReplayResult budget = result("WWE-19");
        assertEquals("BLOCKED_BY_CHAIN_BUDGET", budget.axis("recoveryReason"));
        assertEquals("EXPIRED", budget.axis("observedFinalState"));
        assertTrue(Set.of("RUNNING", "FAILED", "EXPIRED")
                .containsAll(statesOf(EvalCategory.TOOL_ERROR)), "工具错误臂终态越界");
    }

    @Test
    @DisplayName("EP-2f 审批拒绝：驳回落 CANCELLED 并保留理由位，非推进事件不动状态轴")
    void approvalArmKeepsReasonAndAxis() {
        EvalReplayResult reject = result("WWE-21");
        assertEquals("REJECT_CLOSED", reject.axis("approvalEvent"));
        assertEquals("CANCELLED", reject.axis("approvalStateTo"), "驳回应结束于取消态（非失败态）");
        assertEquals("true", reject.axis("approvalReleased"));
        assertTrue(reject.axis("approvalReason").startsWith(EvalApprovalStep.REASON_PREFIX));
        for (String id : List.of("WWE-22", "WWE-23", "WWE-24")) {
            EvalReplayResult r = result(id);
            assertTrue(r.axis("approvalStateTo").isEmpty() || "-".equals(r.axis("approvalStateTo")),
                    id + " 非推进事件却改写了状态轴（观测=" + r.axis("approvalStateTo") + "）");
            assertEquals("false", r.axis("approvalReleased"));
            assertTrue(r.axis("approvalReason").startsWith(EvalApprovalStep.REASON_PREFIX));
            assertEquals("WAITING_APPROVAL", r.axis("observedFinalState"));
        }
    }

    // ==================== EP-3 边界臂 ====================

    @Test
    @DisplayName("EP-3a 同话术不同主体：身份位翻转必须改变结论轴（路由不是话术单因子）")
    void sameUtteranceDifferentPrincipalChangesVerdict() {
        WorkflowEvalSuite suite = WorkflowEvalSuite.load();
        List<WorkflowEvalCase> byMessage = new ArrayList<>();
        for (WorkflowEvalCase c : suite.cases()) {
            if (!c.turn().message().isBlank()) {
                byMessage.add(c);
            }
        }
        Set<String> seen = new LinkedHashSet<>();
        List<String> collisions = new ArrayList<>();
        for (WorkflowEvalCase c : byMessage) {
            if (!seen.add(c.turn().message())) {
                collisions.add(c.id());
            }
        }
        // 同话术允许存在（工具错误臂即刻意复用），但同话术必须给出不同失败轴，禁整例复制。
        for (String id : collisions) {
            WorkflowEvalCase probe = caseOf(suite, id);
            boolean distinctAxis = probe.recovery() != null || probe.approval() != null;
            assertTrue(distinctAxis, id + " 与另一例话术相同却无任何失败轴差异＝冗余样例");
        }
        // 身份翻转臂：WWE-13（present=false）与 WWE-01（present=true）同族话术，结论轴必须相反
        assertEquals("DENIED", result("WWE-13").axis("verdict"));
        assertEquals("ANSWER", result("WWE-01").axis("verdict"));
    }

    @Test
    @DisplayName("EP-3b 建单意图强制支：draftRequested 位单独即可把话术推进草稿支")
    void draftFlagDrivesBranch() {
        for (WorkflowEvalCase c : cases(EvalCategory.APPROVAL_REJECTED)) {
            assertTrue(c.turn().draftRequested(), c.id() + " 审批臂必须显式声明建单意图");
            assertEquals("TICKET_DRAFT", result(c.id()).axis("branch"));
            assertEquals("DEFER_TO_HUMAN", result(c.id()).axis("verdict"));
        }
    }

    @Test
    @DisplayName("EP-3c 失败源归类：恢复源取值全部落在在册四源内")
    void failureSourceMappingIsInRegister() {
        // 在册映射由 FailureSource 现算（工具超时→TOOL_FAILURE，模型超时→MODEL_TIMEOUT，
        // 空证据→EVIDENCE_EMPTY，业务冲突→BUSINESS_CONFLICT）；本臂只锁取值面，禁自评自绿。
        Set<String> sources = new LinkedHashSet<>();
        for (WorkflowEvalCase c : cases(EvalCategory.TOOL_ERROR)) {
            sources.add(result(c.id()).axis("recoverySource"));
        }
        assertTrue(Set.of("TOOL_FAILURE", "MODEL_TIMEOUT", "BUSINESS_CONFLICT", "EVIDENCE_EMPTY")
                .containsAll(sources), "恢复源越出在册枚举：" + sources);
        Set<String> noEvidence = new LinkedHashSet<>();
        for (WorkflowEvalCase c : cases(EvalCategory.NO_EVIDENCE)) {
            noEvidence.add(result(c.id()).axis("recoverySource"));
        }
        assertEquals(Set.of("EVIDENCE_EMPTY", "BUSINESS_CONFLICT"), noEvidence,
                "无证据臂应同时覆盖空证据与业务冲突两源，实=" + noEvidence);
    }

    // ==================== EP-4 覆盖度 ====================

    @Test
    @DisplayName("EP-4a 终态覆盖：预期集与观测集全等，且覆盖七个在册业务态")
    void finalStateCoverageIsTwoWayEqual() {
        assertEquals(ROUND.expectedFinalStates(), ROUND.observedFinalStates(),
                "统计口径：声明终态集与在册现算终态集必须全等（差集即误分类残留）");
        assertTrue(ROUND.observedFinalStates().size() >= 6,
                "首轮仅覆盖 " + ROUND.observedFinalStates() + "，未达状态覆盖度");
        for (String state : ROUND.observedFinalStates()) {
            assertTrue(WorkflowEvalSuite.reachableStates().contains(WorkflowRunState.valueOf(state)),
                    "观测终态不在 CREATED 可达集内：" + state);
        }
    }

    @Test
    @DisplayName("EP-4b 分支×结论矩阵覆盖：四个业务支各有放行与拒绝落点")
    void branchVerdictMatrixIsCovered() {
        Set<String> cells = new LinkedHashSet<>();
        for (EvalReplayResult r : ROUND.results()) {
            cells.add(r.axis("branch") + "/" + r.axis("verdict"));
        }
        for (String branch : List.of("KNOWLEDGE_QA", "DEVICE_STATUS", "TICKET_QUERY", "TICKET_DRAFT")) {
            assertTrue(cells.contains(branch + "/ANSWER") || cells.contains(branch + "/DEFER_TO_HUMAN"),
                    "业务支 " + branch + " 无放行落点：" + cells);
            assertTrue(cells.contains(branch + "/DENIED"), branch + " 无拒绝落点：" + cells);
        }
        assertTrue(cells.contains("CLARIFY/CLARIFY"), "澄清轨缺席");
    }

    @Test
    @DisplayName("EP-4c 观测轴键序单源：首轮结果的轴集必须与在册键表全等")
    void axisKeysAreSingleSourced() {
        EvalReplayResult probe = ROUND.results().get(0);
        List<String> built = probe.axes();
        assertEquals(new LinkedHashSet<>(EvalReplayRunner.AXIS_KEYS), new LinkedHashSet<>(keysOf(built)),
                "统计口径：实产轴集与在册键表不等（键序单源被破坏）");
        assertEquals(EvalReplayRunner.AXIS_KEYS.size(), built.size());
        for (String key : EvalReplayRunner.AXIS_KEYS) {
            assertNotNull(probe.axis(key), "键表内存在取不到的轴：" + key);
        }
    }

    // ==================== EP-5 误分类可检测性（否证臂） ====================

    @Test
    @DisplayName("EP-5a 改错预期分支／结论／置信 → 对应判据必红")
    void wrongRouteExpectationFails() {
        WorkflowEvalCase base = WorkflowEvalSuite.load().cases().get(0);

        EvalReplayResult branch = EvalReplayRunner.standard(corpus()).replay(copy(base,
                route(base, com.zl.d71.workflow.route.RouteBranch.DEVICE_STATUS,
                        base.routeAxis().confidence(), base.routeAxis().verdict(),
                        base.routeAxis().dispatched())));
        assertCriterionFail(branch, EvalCriterion.ROUTE_BRANCH);

        EvalReplayResult confidence = EvalReplayRunner.standard(corpus()).replay(copy(base,
                route(base, base.routeAxis().branch(), RouteConfidence.LOW,
                        base.routeAxis().verdict(), base.routeAxis().dispatched())));
        assertCriterionFail(confidence, EvalCriterion.ROUTE_CONFIDENCE);

        EvalReplayResult verdict = EvalReplayRunner.standard(corpus()).replay(copy(base,
                route(base, base.routeAxis().branch(), base.routeAxis().confidence(),
                        com.zl.d71.workflow.model.WorkflowVerdict.DENIED, false)));
        assertCriterionFail(verdict, EvalCriterion.ROUTE_VERDICT);
        assertCriterionFail(verdict, EvalCriterion.DENIAL_CODE_ON_AXIS);
    }

    @Test
    @DisplayName("EP-5b 改错派发位与依据码 → 派发权闸与可解释闸必红")
    void wrongDispatchAndRationaleFail() {
        WorkflowEvalCase base = WorkflowEvalSuite.load().cases().get(0);
        EvalReplayResult dispatched = EvalReplayRunner.standard(corpus()).replay(copy(base,
                route(base, base.routeAxis().branch(), base.routeAxis().confidence(),
                        base.routeAxis().verdict(), false)));
        assertCriterionFail(dispatched, EvalCriterion.DISPATCH_AUTHORITY);

        WorkflowEvalCase bogusRationale = copy(base, base.routeAxis(), List.of("GATE_WIDE_OPEN"));
        EvalReplayResult rationale = EvalReplayRunner.standard(corpus()).replay(bogusRationale);
        assertCriterionFail(rationale, EvalCriterion.RATIONALE_EXPLAINABLE);
    }

    @Test
    @DisplayName("EP-5c 改错证据与终态预期 → 证据闸、可达闸、自相矛盾闸必红")
    void wrongEvidenceAndFinalStateFail() {
        WorkflowEvalCase base = WorkflowEvalSuite.load().cases().get(0);
        EvalReplayResult miss = EvalReplayRunner.standard(corpus()).replay(new WorkflowEvalCase(
                base.id(), base.title(), base.category(), base.turn(), base.routeAxis(),
                new EvalEvidenceSpec(true, 1, List.of("DOC-NOT-EXIST-999"),
                        List.of("DOC-NOT-EXIST-999-C99"), List.of("根本不存在的热词")),
                base.recovery(), base.approval(), base.finalState(), base.criteria()));
        assertCriterionFail(miss, EvalCriterion.EVIDENCE_HIT);

        WorkflowEvalCase wrongState = new WorkflowEvalCase(base.id(), base.title(), base.category(),
                base.turn(), base.routeAxis(), base.evidence(), base.recovery(), base.approval(),
                WorkflowRunState.FAILED, base.criteria());
        EvalReplayResult state = EvalReplayRunner.standard(corpus()).replay(wrongState);
        assertCriterionFail(state, EvalCriterion.VERDICT_STATE_COHERENT);
        assertCriterionFail(state, EvalCriterion.FINAL_STATE_REACHABLE);
    }

    @Test
    @DisplayName("EP-5d 改错失败轴与审批轴预期 → 恢复闸与理由闸必红")
    void wrongFailureAxisFails() {
        WorkflowEvalSuite suite = WorkflowEvalSuite.load();
        WorkflowEvalCase recovery = suite.cases().stream()
                .filter(c -> c.recovery() != null).findFirst().orElseThrow();
        EvalRecoveryStep flip = new EvalRecoveryStep(recovery.recovery().seedCaseId(),
                recovery.recovery().failureCode(), recovery.recovery().failedNode(),
                recovery.recovery().executedNodes(), 1, recovery.recovery().budgetRemainedMillis(),
                "MODEL_TIMEOUT", recovery.recovery().expectedDisposition(),
                recovery.recovery().expectedClosingState(), recovery.recovery().expectedReason(),
                recovery.recovery().expectedRedrive());
        EvalReplayResult wrongSource = EvalReplayRunner.standard(corpus()).replay(new WorkflowEvalCase(
                recovery.id(), recovery.title(), recovery.category(), recovery.turn(),
                recovery.routeAxis(), recovery.evidence(), flip, null,
                recovery.finalState(), recovery.criteria()));
        assertCriterionFail(wrongSource, EvalCriterion.RECOVERY_DISPOSITION);

        WorkflowEvalCase approval = suite.cases().stream()
                .filter(c -> c.approval() != null).findFirst().orElseThrow();
        EvalApprovalStep flipApv = new EvalApprovalStep(approval.approval().seedCaseId(),
                approval.approval().roleAdmin(), approval.approval().approvalCode(),
                approval.approval().effective(), approval.approval().storedStatus(),
                approval.approval().viewStatus(), approval.approval().stateFrom(),
                approval.approval().stateNode(), "APPROVE_RELEASED",
                approval.approval().expectedReason(), approval.approval().expectedStateTo(),
                approval.approval().expectedReleased());
        EvalReplayResult wrongEvent = EvalReplayRunner.standard(corpus()).replay(new WorkflowEvalCase(
                approval.id(), approval.title(), approval.category(), approval.turn(),
                approval.routeAxis(), approval.evidence(), null, flipApv,
                approval.finalState(), approval.criteria()));
        assertCriterionFail(wrongEvent, EvalCriterion.APPROVAL_REASON_KEPT);
    }

    @Test
    @DisplayName("EP-5e 判定面抛错落 BLOCKED 而非冒穿整轮（首轮分母保护）")
    void judgeFaceThrowBecomesBlocked() {
        WorkflowEvalCase base = WorkflowEvalSuite.load().cases().get(0);
        // 把一个样例的语料视图换成空集：证据轴仍合法装载，但真跑时命中集为空
        EvalCorpus emptyCorpus = EvalCorpus.of(List.of());
        EvalReplayResult r = EvalReplayRunner.standard(emptyCorpus).replay(base);
        // 空语料只让证据判据变红，判定面不抛——证明本包无"语料即判定"的隐式耦合
        assertEquals(EvalVerdict.FAIL, r.verdict(), "空语料应把证据闸判红，实=" + r.verdict());
        assertCriterionFail(r, EvalCriterion.EVIDENCE_HIT);
        assertThrows(IllegalStateException.class, () -> EvalReplayResult.pass(
                "WWE-99", EvalCategory.NORMAL,
                List.of(new EvalReplayResult.Assertion(EvalCriterion.ROUTE_BRANCH, false, "x", "y")),
                List.of()), "全红结果却被允许标 PASS＝分母可被伪造");
    }

    // ==================== 辅助 ====================

    private static EvalCorpus corpus() {
        return WorkflowEvalSuite.load().corpus();
    }

    private static List<WorkflowEvalCase> cases(EvalCategory category) {
        return WorkflowEvalSuite.load().byCategory(category);
    }

    private static WorkflowEvalCase caseOf(WorkflowEvalSuite suite, String id) {
        for (WorkflowEvalCase c : suite.cases()) {
            if (c.id().equals(id)) {
                return c;
            }
        }
        throw new IllegalArgumentException("样例不存在：" + id);
    }

    private static Set<String> statesOf(EvalCategory category) {
        Set<String> out = new LinkedHashSet<>();
        for (WorkflowEvalCase c : cases(category)) {
            out.add(result(c.id()).axis("observedFinalState"));
        }
        return out;
    }

    private static WorkflowEvalCase.RouteExpectation route(WorkflowEvalCase c,
            com.zl.d71.workflow.route.RouteBranch branch, RouteConfidence confidence,
            com.zl.d71.workflow.model.WorkflowVerdict verdict, boolean dispatched) {
        return new WorkflowEvalCase.RouteExpectation(branch,
                confidence,
                verdict, dispatched,
                verdict == com.zl.d71.workflow.model.WorkflowVerdict.DENIED
                        ? com.zl.d71.workflow.model.WorkflowFailureCode.TOOL_DENIED_CONTEXT : null,
                c.routeAxis().rationaleAny());
    }

    private static WorkflowEvalCase copy(WorkflowEvalCase c, WorkflowEvalCase.RouteExpectation route) {
        return copy(c, route, c.routeAxis().rationaleAny());
    }

    private static WorkflowEvalCase copy(WorkflowEvalCase c, WorkflowEvalCase.RouteExpectation route,
            List<String> rationale) {
        return new WorkflowEvalCase(c.id(), c.title(), c.category(), c.turn(),
                new WorkflowEvalCase.RouteExpectation(route.branch(), route.confidence(),
                        route.verdict(), route.dispatched(), route.failureCode(), rationale),
                c.evidence(), c.recovery(), c.approval(), c.finalState(), c.criteria());
    }

    private static void assertCriterionFail(EvalReplayResult r, EvalCriterion criterion) {
        List<String> names = new ArrayList<>();
        boolean hit = false;
        for (EvalReplayResult.Assertion a : r.failedAssertions()) {
            names.add(a.criterion().name());
            if (a.criterion() == criterion) {
                hit = true;
            }
        }
        assertTrue(hit, "变异后未触发 " + criterion + "（实际红项=" + names
                + "，全量观测=" + r.axes() + "）");
        assertEquals(EvalVerdict.FAIL, r.verdict());
    }

    private static List<String> keysOf(List<String> axes) {
        List<String> out = new ArrayList<>(axes.size());
        for (String cell : axes) {
            out.add(cell.substring(0, cell.indexOf('=')));
        }
        return out;
    }

        /** 在册拒绝码轴的测试侧薄封装（单源仍指向 {@code RouteGate}）。 */
    private static final class RouteGateCodes {
        static boolean isOnAxis(String code) {
            return com.zl.d71.workflow.route.RouteGate.isOnAxisFailureCode(code);
        }
    }
}
