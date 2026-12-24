package com.zl.d71.workflow.eval;

import com.zl.d71.workflow.state.WorkflowRunState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * EV 族｜评测集装载契约与负向闸（D71 代：工作流评测集与业务成功标准）。
 *
 * <p><b>本族证明什么</b>：数据集是<b>受约束的资产</b>而不是随手写的清单——
 * ①单源装载（唯一的 {@code workflow-eval.jsonl} 路径，禁第二份副本）；
 * ②strict 解析对<b>未知字段／缺失字段／未知枚举／越界数值</b>一律拒绝，
 * 且拒绝必须由与生产完全相同的解析器给出（故本族只走
 * {@link WorkflowEvalSuite#parseLines(String)}，不在测试里重写一份校验）；
 * ③自校数字是现算而非硬编码；④样例对象不可变（回放不得改写数据集）。</p>
 *
 * <p><b>为什么负向比正向重要</b>：一条被误标的样例如果永远进得来，评测集就会随迭代腐化；
 * 拒绝能力只能用真坏的输入证明。</p>
 *
 * <p><b>统计口径</b>：例数＝装载后 {@code cases().size()} 现算；判据声明合计＝逐例
 * {@code criteria().size()} 求和现算，与 {@code Audit.criterionDeclarations()} 对账。</p>
 *
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
@DisplayName("EV 族｜装载单源、strict 负向与自校数字现算")
class EvalCaseContractTest {

    /** 数据集原文（现读，禁在测试内复制一份样例文本）。 */
    private static String datasetText() throws IOException {
        try (InputStream in = new ClassPathResource(WorkflowEvalSuite.RESOURCE).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** 取数据集首行作为变异基（只动一个字段，其余保持在册合法形态）。 */
    private static String firstLine() throws IOException {
        return datasetText().split("\r?\n")[0];
    }

    /** 单行变异 → 交给生产解析器，期望拒绝并返回异常消息。 */
    private static String rejectLine(String line) {
        RuntimeException caught = assertThrows(RuntimeException.class,
                () -> WorkflowEvalSuite.parseLines(line), "变异行未被拒绝：" + line);
        return String.valueOf(caught.getMessage());
    }

    // ==================== EV-1 单源与正向契约 ====================

    @Test
    @DisplayName("EV-1a 数据集资源存在且逐行可装载（行数＝例数，零空行）")
    void datasetIsSingleSourceAndFullyLoadable() throws IOException {
        String text = datasetText();
        List<String> lines = List.of(text.split("\r?\n"));
        assertFalse(lines.isEmpty(), "数据集为空文件");
        for (String line : lines) {
            assertFalse(line.isBlank(), "数据集存在空行（会让行数与例数不等）");
            assertTrue(line.startsWith("{") && line.endsWith("}"), "非 JSON 对象行：" + line);
        }
        WorkflowEvalSuite suite = WorkflowEvalSuite.load();
        assertEquals(lines.size(), suite.cases().size(),
                "统计口径：JSONL 行数必须与装载例数全等（实=" + suite.cases().size()
                        + "，行=" + lines.size() + "）");
        assertEquals(lines.size(), suite.audit().caseCount(),
                "统计口径：自校例数与文件行数同源");
    }

    @Test
    @DisplayName("EV-1b 装载幂等：两次 load 的标识序与分桶全等")
    void loadingIsIdempotent() {
        WorkflowEvalSuite a = WorkflowEvalSuite.load();
        WorkflowEvalSuite b = WorkflowEvalSuite.load();
        assertEquals(idsOf(a.cases()), idsOf(b.cases()), "两次装载的标识序不一致");
        assertEquals(a.audit().bucketView(), b.audit().bucketView(), "两次装载的分桶口径不一致");
        assertEquals(a.audit().defects(), b.audit().defects());
    }

    @Test
    @DisplayName("EV-1c 标识集封闭：全部形如 WWE-\\d\\d 且零重复、零跨类复用")
    void idsAreClosedAndUnique() {
        WorkflowEvalSuite suite = WorkflowEvalSuite.load();
        Set<String> seen = new LinkedHashSet<>();
        List<String> dup = new ArrayList<>();
        for (WorkflowEvalCase c : suite.cases()) {
            assertTrue(c.id().matches(WorkflowEvalCase.ID_PATTERN),
                    "标识形态越界：" + c.id());
            if (!seen.add(c.id())) {
                dup.add(c.id());
            }
        }
        assertEquals(0, dup.size(), "标识重复集：" + dup);
        assertEquals(suite.cases().size(), seen.size(), "统计口径：唯一标识数＝例数");
    }

    // ==================== EV-2 strict 负向 ====================

    @Test
    @DisplayName("EV-2a 未知顶层字段被拒（白名单全等，禁悄悄扩列）")
    void unknownTopFieldRejected() throws IOException {
        String line = firstLine().replace("\"criteria\":[", "\"bogusField\":[],\"criteria\":[");
        assertNotEquals(firstLine(), line, "变异未生效，断言会假绿");
        assertTrue(rejectLine(line).contains("WF_EVAL_DATASET_REJECTED"), "拒绝码缺失");
    }

    @Test
    @DisplayName("EV-2b 缺失必填顶层字段被拒")
    void missingRequiredFieldRejected() throws IOException {
        String line = firstLine().replace("\"finalState\":\"SUCCEEDED\",", "");
        assertNotEquals(firstLine(), line, "变异未生效，断言会假绿");
        assertTrue(rejectLine(line).contains("白名单不等"));
    }

    @Test
    @DisplayName("EV-2c 未知枚值（类别／判据／终态）逐面被拒")
    void unknownEnumValuesRejected() throws IOException {
        String base = firstLine();
        assertTrue(rejectLine(base.replace("\"category\":\"NORMAL\"", "\"category\":\"NO_SUCH_CATEGORY\""))
                .contains("WF_EVAL_CATEGORY_UNKNOWN"));
        assertTrue(rejectLine(base.replace("\"ROUTE_BRANCH\"", "\"ROUTE_BRANCH_UNKNOWN\""))
                .contains("WF_EVAL_CRITERION_UNKNOWN"));
        assertTrue(rejectLine(base.replace("\"finalState\":\"SUCCEEDED\"", "\"finalState\":\"NOT_A_STATE\""))
                .contains("NOT_A_STATE"));
    }

    @Test
    @DisplayName("EV-2d 数值越界与自相矛盾的证据轴被拒")
    void evidenceAxisBoundsRejected() throws IOException {
        String base = firstLine();
        assertTrue(rejectLine(base.replace("\"minChunks\":1", "\"minChunks\":-1"))
                .contains("WF_EVAL_EVIDENCE_MIN_NEGATIVE"));
        // requireHit=false 却声明命中目标 ⇒ 该负向声明本身不可信
        String flipped = base.replace("\"requireHit\":true", "\"requireHit\":false");
        assertTrue(rejectLine(flipped).contains("WF_EVAL_EVIDENCE_NEGATIVE_WITH_TARGETS"));
        // 匹配词清空：证据判据失去可复算性
        assertTrue(rejectLine(base.replaceAll("\"queryTerms\":\\[[^]]*]", "\"queryTerms\":[]"))
                .contains("WF_EVAL_EVIDENCE_TERMS_ABSENT"));
    }

    @Test
    @DisplayName("EV-2e 标识形态、空白题面与非法 JSON 一律拒绝")
    void identityAndSyntaxGuardsFire() throws IOException {
        String base = firstLine();
        assertTrue(rejectLine(base.replace("\"id\":\"WWE-01\"", "\"id\":\"CASE-1\""))
                .contains("WF_EVAL_ID_FORM"));
        assertTrue(rejectLine(base.replaceAll("\"title\":\"[^\"]*\"", "\"title\":\"  \""))
                .contains("title"));
        assertTrue(rejectLine("{\"id\":").contains("WF_EVAL_DATASET_REJECTED"));
    }

    @Test
    @DisplayName("EV-2f 路由轴内在矛盾在装载期即拒（拒绝却派发／非拒绝带码／不可派发支）")
    void routeAxisInternalContradictionRejected() throws IOException {
        String base = firstLine();
        String deniedDispatched = base.replace(
                "\"verdict\":\"ANSWER\",\"dispatched\":true,\"failureCode\":null",
                "\"verdict\":\"DENIED\",\"dispatched\":true,\"failureCode\":\"TOOL_DENIED_CONTEXT\"");
        assertNotEquals(base, deniedDispatched, "变异未生效，断言会假绿");
        assertTrue(rejectLine(deniedDispatched).contains("WF_EVAL_EXPECT_DENIED_DISPATCHED"));

        String codeWithoutDenial = base.replace(
                "\"verdict\":\"ANSWER\",\"dispatched\":true,\"failureCode\":null",
                "\"verdict\":\"ANSWER\",\"dispatched\":true,\"failureCode\":\"TOOL_TIMEOUT\"");
        assertNotEquals(base, codeWithoutDenial, "变异未生效，断言会假绿");
        assertTrue(rejectLine(codeWithoutDenial).contains("WF_EVAL_EXPECT_CODE_WITHOUT_DENIAL"));

        String clarifyDispatched = base.replace(
                "\"branch\":\"KNOWLEDGE_QA\",\"confidence\":\"HIGH\",\"verdict\":\"ANSWER\","
                        + "\"dispatched\":true",
                "\"branch\":\"CLARIFY\",\"confidence\":\"HIGH\",\"verdict\":\"ANSWER\",\"dispatched\":true");
        assertNotEquals(base, clarifyDispatched, "变异未生效，断言会假绿");
        assertTrue(rejectLine(clarifyDispatched).contains("WF_EVAL_EXPECT_NON_EXECUTABLE_DISPATCH"));
    }

    @Test
    @DisplayName("EV-2g 类别与轴的必需／多余约束（缺恢复轴、多审批轴均拒）")
    void categoryAxisConstraintsFire() throws IOException {
        WorkflowEvalSuite suite = WorkflowEvalSuite.load();
        WorkflowEvalCase withRecovery = suite.cases().stream()
                .filter(c -> c.recovery() != null).findFirst().orElseThrow();
        WorkflowEvalCase withApproval = suite.cases().stream()
                .filter(c -> c.approval() != null).findFirst().orElseThrow();

        IllegalArgumentException absent = assertThrows(IllegalArgumentException.class,
                () -> new WorkflowEvalCase(withRecovery.id(), withRecovery.title(),
                        EvalCategory.TOOL_ERROR, withRecovery.turn(), withRecovery.routeAxis(),
                        withRecovery.evidence(), null, withRecovery.approval(),
                        withRecovery.finalState(), withRecovery.criteria()));
        assertTrue(absent.getMessage().contains("WF_EVAL_AXIS_MISSING"), absent.getMessage());

        IllegalArgumentException surplus = assertThrows(IllegalArgumentException.class,
                () -> new WorkflowEvalCase(withApproval.id(), withApproval.title(),
                        EvalCategory.NORMAL, withApproval.turn(), withApproval.routeAxis(),
                        withApproval.evidence(), withApproval.recovery(), withApproval.approval(),
                        withApproval.finalState(), withApproval.criteria()));
        assertTrue(surplus.getMessage().contains("WF_EVAL_AXIS_SURPLUS"), surplus.getMessage());
    }

    @Test
    @DisplayName("EV-2h 判据轴：缺核心判据／判据重复／与轴不匹配一律拒绝")
    void criteriaAxisGuardsFire() {
        WorkflowEvalCase probe = WorkflowEvalSuite.load().cases().get(0);
        List<EvalCriterion> noCore = new ArrayList<>(probe.criteria());
        noCore.remove(EvalCriterion.ROUTE_BRANCH);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> new WorkflowEvalCase(
                probe.id(), probe.title(), probe.category(), probe.turn(), probe.routeAxis(),
                probe.evidence(), probe.recovery(), probe.approval(), probe.finalState(), noCore))
                .getMessage().contains("WF_EVAL_CRITERION_CORE_MISSING"));

        List<EvalCriterion> duplicated = new ArrayList<>(probe.criteria());
        duplicated.add(EvalCriterion.ROUTE_BRANCH);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> new WorkflowEvalCase(
                probe.id(), probe.title(), probe.category(), probe.turn(), probe.routeAxis(),
                probe.evidence(), probe.recovery(), probe.approval(), probe.finalState(), duplicated))
                .getMessage().contains("WF_EVAL_CRITERION_DUP"));

        List<EvalCriterion> evidenceHitOnAbsent = new ArrayList<>(probe.criteria());
        evidenceHitOnAbsent.remove(EvalCriterion.EVIDENCE_HIT);
        evidenceHitOnAbsent.add(EvalCriterion.EVIDENCE_ABSENT);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> new WorkflowEvalCase(
                probe.id(), probe.title(), probe.category(), probe.turn(), probe.routeAxis(),
                probe.evidence(), probe.recovery(), probe.approval(), probe.finalState(),
                evidenceHitOnAbsent))
                .getMessage().contains("WF_EVAL_CRITERION_AXIS_MISMATCH"));
    }

    // ==================== EV-3 自校数字现算 ====================

    @Test
    @DisplayName("EV-3a 自校口径：例数、分桶、判据声明合计全部与逐例求和对账")
    void auditNumbersAreComputedNotDeclared() {
        WorkflowEvalSuite suite = WorkflowEvalSuite.load();
        WorkflowEvalSuite.Audit audit = suite.audit();
        int sumOfBuckets = 0;
        for (EvalCategory category : EvalCategory.ordered()) {
            sumOfBuckets += audit.bucketOf(category);
        }
        assertEquals(audit.caseCount(), sumOfBuckets, "分桶合计必须等于例数");
        assertEquals(EvalCategory.WIDTH, audit.bucketView().size(), "分桶行数≠类别枚数");
        assertTrue(audit.caseCount() >= WorkflowEvalSuite.MIN_CASES,
                "AC-1：数据集规模 " + audit.caseCount() + " < " + WorkflowEvalSuite.MIN_CASES);
        for (EvalCategory c : EvalCategory.ordered()) {
            assertTrue(audit.bucketOf(c) >= WorkflowEvalSuite.MIN_PER_CATEGORY,
                    "AC-1：类别 " + c + " 仅 " + audit.bucketOf(c) + " 例 < "
                            + WorkflowEvalSuite.MIN_PER_CATEGORY);
        }
        int manual = 0;
        for (WorkflowEvalCase c : suite.cases()) {
            manual += c.criteria().size();
        }
        assertEquals(manual, audit.criterionDeclarations(), "判据声明合计与逐例求和不等");
        assertTrue(audit.defects().isEmpty(), "在册自校报缺陷：" + audit.defects());
    }

    @Test
    @DisplayName("EV-3b 判据覆盖面：核心判据全例必含，扩展判据各至少一例真跑")
    void criterionCoverageIsReal() {
        WorkflowEvalSuite suite = WorkflowEvalSuite.load();
        WorkflowEvalSuite.Audit audit = suite.audit();
        for (EvalCriterion core : EvalCriterion.coreCriteria()) {
            assertEquals(suite.cases().size(), audit.coverageOf(core),
                    "核心判据 " + core + " 未覆盖全例");
        }
        for (EvalCriterion extension : EvalCriterion.ordered()) {
            if (extension.core()) {
                continue;
            }
            assertTrue(audit.coverageOf(extension) >= 1,
                    "扩展判据 " + extension + " 零覆盖（AC-4：存在只描述不可执行的判据）");
        }
        assertEquals(EvalCriterion.WIDTH, audit.criteriaView().size(), "判据覆盖行数≠判据枚数");
    }

    @Test
    @DisplayName("EV-3c 五类回放场景全覆盖（正常／无证据／权限失败／工具错误／审批拒绝）")
    void fiveReplayScenariosAreCovered() {
        Set<EvalCategory> present = new LinkedHashSet<>();
        for (WorkflowEvalCase c : WorkflowEvalSuite.load().cases()) {
            present.add(c.category());
        }
        assertEquals(new LinkedHashSet<>(EvalCategory.ordered()), present,
                "统计口径：数据集覆盖类别集必须等于在册全集（实=" + present + "）");
    }

    @Test
    @DisplayName("EV-3d 终态声明全部落在在册枚举内且为矩阵可达态")
    void finalStatesAreRegisteredAndReachable() {
        Set<WorkflowRunState> reachable = WorkflowEvalSuite.reachableStates();
        List<String> offenders = new ArrayList<>();
        for (WorkflowEvalCase c : WorkflowEvalSuite.load().cases()) {
            if (!reachable.contains(c.finalState())) {
                offenders.add(c.id() + "=" + c.finalState());
            }
        }
        assertEquals(0, offenders.size(), "终态不在 CREATED 可达集内：" + offenders);
    }

    // ==================== EV-4 不可变性 ====================

    @Test
    @DisplayName("EV-4a 样例与集合不可变：回放侧任何改写意图都必须失败")
    void loadedObjectsAreImmutable() {
        WorkflowEvalSuite suite = WorkflowEvalSuite.load();
        List<WorkflowEvalCase> cases = suite.cases();
        assertThrows(UnsupportedOperationException.class, () -> cases.add(cases.get(0)));
        assertThrows(UnsupportedOperationException.class, () -> cases.remove(0));
        WorkflowEvalCase probe = cases.get(0);
        assertThrows(UnsupportedOperationException.class, () -> probe.criteria().add(EvalCriterion.EVIDENCE_HIT));
        assertThrows(UnsupportedOperationException.class, () -> probe.evidence().queryTerms().clear());
        assertThrows(UnsupportedOperationException.class,
                () -> probe.routeAxis().rationaleAny().add("FREE_TEXT"));
        assertThrows(UnsupportedOperationException.class, () -> suite.byCategory(probe.category()).clear());
    }

    @Test
    @DisplayName("EV-4b 空串话术与缺省轴在册合法（在册语义，禁被装载闸误杀）")
    void blankMessageAndNullAxesAreLegal() throws IOException {
        List<WorkflowEvalCase> all = WorkflowEvalSuite.load().cases();
        boolean blankMessage = all.stream().anyMatch(c -> c.turn().message().isEmpty());
        assertTrue(blankMessage, "数据集缺少空串话术臂（在册路由语义：空串恒落澄清轨）");
        assertTrue(all.stream().anyMatch(c -> c.recovery() == null && c.approval() == null));
        assertFalse(WorkflowEvalSuite.parseLines(firstLine()).isEmpty(),
                "单行文本必须可独立装载（负向测试的基线能力）");
    }

    private static List<String> idsOf(List<WorkflowEvalCase> cases) {
        List<String> out = new ArrayList<>(cases.size());
        for (WorkflowEvalCase c : cases) {
            out.add(c.id());
        }
        return out;
    }
}
