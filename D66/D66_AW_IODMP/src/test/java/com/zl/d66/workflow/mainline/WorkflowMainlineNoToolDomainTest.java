package com.zl.d66.workflow.mainline;

import com.zl.d66.access.AuthContextHolder;
import com.zl.d66.tool.ToolSurfaceFixture;
import com.zl.d66.workflow.model.WorkflowNode;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ML-12 族｜工具域缺席（{@code app.tool.enabled=false}）时主链仍可装配与执行（非 boot）。
 *
 * <p><b>本族为什么必须存在</b>：本代把设备对话入口改接到主链（DEC-10 乙），
 * 而主链原把 {@code ToolCatalog}／{@code WorkflowRiskAdvisory}／{@code ToolCallLedger}
 * 作为装配期硬依赖。{@code app.tool.enabled} 在 {@code application.yml} L465 的实测默认值是
 * {@code false}，于是<b>默认配置的整台服务启动失败</b>——这条事实不是推演出来的，
 * 是终轮 boot 臂（{@code logs/D66/mvn-48-terminal-full-boot.txt}）以
 * {@code NoSuchBeanDefinitionException: com.zl.d66.tool.ToolCatalog} 报出来的，
 * 依赖链为 {@code equipmentChatController → equipmentChatService → workflowMainline →
 * mainlineDependencies}。D65 入口对工具域零依赖（实测其构造器 7 位全在非工具包），
 * 所以这是本代引入的回归，必须在本代修掉而不是改测试形状绕开。</p>
 *
 * <p><b>修法的边界（本族钉的就是这条边界）</b>：缺席 ≠ 通过。N5 在无契约可投影时判
 * 「核验不适用」并<b>不记</b> {@code catalogLookup}；N8 的文件台账位缺席时行侧账
 * （{@code two_mainline_step}）与执行状态轴照写、照计数。若把两者写成"跳过即绿"，
 * 本族会在有人把 N5 改成 fail-open 时失去分辨力。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
@DisplayName("ML-12 族｜工具域缺席时的降级形制：可装配、不谎记、账不丢")
class WorkflowMainlineNoToolDomainTest {

    private static final List<WorkflowNode> HAPPY = List.of(
            WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, WorkflowNode.CONTEXT_LOAD,
            WorkflowNode.RETRIEVE, WorkflowNode.RISK_GATE, WorkflowNode.EMIT, WorkflowNode.AUDIT);

    @AfterEach
    void signOut() {
        AuthContextHolder.clear();
    }

    private static MainlineFixture ready() {
        return new MainlineFixture().withDefaultHits().withChatAnswer(
                "E-412 表示主轴过热，建议停机后检查冷却系统。[S1]");
    }

    /** 把工具域三位（catalog／riskAdvisory／ledger）置缺，其余 17 位原样保留。 */
    private static MainlineDependencies withoutToolDomain(MainlineDependencies d) {
        return new MainlineDependencies(d.accessGuard(), d.informationExtractor(),
                d.clarificationPolicy(), d.candidateExtractor(), d.promptTemplateService(),
                d.roleConversationService(), d.historyService(), d.retrievalService(),
                d.evidenceAssessmentService(), d.assemblyService(),
                null, null,
                d.generationService(), d.orchestrator(), null,
                d.stateRepository(), d.stepRepository(), d.failureClassifier(), d.config(), d.clock());
    }

    @Test
    @DisplayName("ML-12-1 工具域三位缺席不摧毁装配：主链仍可 new 且跑满 7 步")
    void mainlineAssemblesWithoutToolDomain() {
        MainlineFixture fixture = ready();
        MainlineDependencies absent = withoutToolDomain(fixture.dependencies());
        assertNotNull(absent);
        assertOptionalSlots(absent);

        WorkflowMainline mainline = new WorkflowMainline(absent);
        AuthContextHolder.restore(fixture.authContext);
        MainlineResult result = mainline.run(fixture.happy("WFS-" + "a1".repeat(16)));

        assertEquals(WorkflowMainline.CHAIN_HAPPY, result.chainLength(),
                "工具域缺席不得改变主链步数（拓扑与本代结论无关）");
        assertEquals(HAPPY, result.nodeSequence(), "节点序必须与在册臂完全同序");
        assertEquals(MainlineOutcome.ANSWERED, result.outcome());
        assertNotNull(result.answer(), "答案来自知识轨，不经工具域，缺席即无影响");
        assertTrue(result.audited(), "AUDIT 节点必须到达（到达性不等于文件台账落成功）");
    }

    @Test
    @DisplayName("ML-12-2 N5 判「不适用」而非「通过」：零 catalogLookup，在册臂为 1")
    void riskGateDoesNotPretendToHaveLookedUpContract() {
        MainlineFixture fixture = ready();
        AuthContextHolder.restore(fixture.authContext);

        MainlineResult withTools = fixture.mainline().run(fixture.happy("WFS-" + "b2".repeat(16)));
        MainlineResult withoutTools = new WorkflowMainline(withoutToolDomain(fixture.dependencies()))
                .run(fixture.happy("WFS-" + "c3".repeat(16)));

        assertEquals(1, withTools.state().catalogLookups(), "在册臂必须查一次契约（对照值）");
        assertEquals(0, withoutTools.state().catalogLookups(),
                "缺席臂没查就不能记——该计数是「核验发生过」的唯一凭据");
        // 节点仍被执行（不是跳过节点）：nodeCalls 轴必须同为 8
        assertEquals(withTools.state().nodeCalls(), withoutTools.state().nodeCalls(),
                "缺席只影响是否查目录，不影响节点被执行");
        assertEquals(withTools.chainLength(), withoutTools.chainLength());
    }

    @Test
    @DisplayName("ML-12-3 N8 文件台账缺席不丢账：行侧账 7 笔与状态轴 8 笔照写")
    void auditStillWritesRowLedgerAndStateAxis() {
        MainlineFixture fixture = ready();
        String runId = "WFS-" + "d4".repeat(16);
        MainlineDependencies absent = withoutToolDomain(fixture.dependencies());
        AuthContextHolder.restore(fixture.authContext);
        MainlineResult result = new WorkflowMainline(absent).run(fixture.happy(runId));
        // runId 形态闸（实测教训）：WorkflowStateEventPolicy.RUN_ID_PATTERN 只认 WFS-＋32 位十六进制，
        // 非该形态会整链 stateAxisSkip（台账轴不受影响），故本族的 runId 必须用 hex 字母。
        assertEquals(0, result.state().stateAxisSkips(), "runId 形态必须在册，否则状态轴笔数失真");

        // 步骤台账 7 笔仍在册；审计台账（文件侧）那一笔因缺席不产生，故 ledgerWrites 少 1。
        assertEquals(7, fixture.stepRepository.appends, "行侧账必须逐部落库面（不受工具域开关影响）");
        assertEquals(7, result.ledgerWrites(),
                "口径：ledgerWrites＝行侧 7 笔（文件台账位缺席，不产生第 8 笔）");
        assertEquals(8, result.stateAxisWrites(), "状态轴笔数＝链长＋1，与在册臂同值");
        assertEquals(0, result.state().ledgerFailures(), "缺席不是失败，禁计入失败轴");
        assertEquals("SUCCEEDED", fixture.finalState(runId), "状态轴必须正常收口");
        assertEquals(HAPPY.size(), fixture.stepRepository.rows.size());
        for (MainlineStepPO row : fixture.stepRepository.rows) {
            assertEquals("", row.getFailureCode(), "缺席臂不得给任何步伪造失败码");
        }
    }

    @Test
    @DisplayName("ML-12-4 装配面自证：可空位经 ObjectProvider 单点解析，且无第二份投影 bean")
    void assemblyKeepsSingleSource() {
        String cfg = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d66/workflow/mainline/MainlineConfiguration.java");
        assertEquals(1, ToolSurfaceFixture.count(cfg, "ObjectProvider<ToolCatalog>"),
                "catalog 必须经 provider 单点解析");
        assertEquals(1, ToolSurfaceFixture.count(cfg, "ObjectProvider<ToolCallLedger>"),
                "ledger 必须经 provider 单点解析");
        assertEquals(0, ToolSurfaceFixture.count(cfg, "public WorkflowRiskAdvisory workflowRiskAdvisory\\("),
                "不得再注册 workflowRiskAdvisory bean（工具域缺席时它会成为启动阻塞点，"
                        + "且该类型本就非在册 bean——唯一实例化点原在 ToolAssemblyConfiguration）");
        assertEquals(1, ToolSurfaceFixture.count(cfg, "new WorkflowRiskAdvisory\\("),
                "投影实例必须一处构造");
        assertEquals(0, ToolSurfaceFixture.count(cfg, "@ConditionalOnProperty"),
                "装配不得按开关切两套主链实现（否则出现第二条执行路径）");
        // 本族刻意不再引用 ToolCatalog 实例：唯一在册装载点是 MainlineFixture.realCatalog()，
        // 缺席臂连它都不需要，这正是「工具域可选」的正证。
    }

    private static void assertOptionalSlots(MainlineDependencies absent) {
        assertEquals(14, MainlineDependencies.mandatorySize(),
                "统计口径：20 位 − 6 枚可空位（身份闸、工具域三位、两面账端口）＝14");
        assertEquals(20, MainlineDependencies.size(), "依赖位数不得因本次改动漂移");
        org.junit.jupiter.api.Assertions.assertNull(absent.catalog(), "装配位确实为缺");
        org.junit.jupiter.api.Assertions.assertNull(absent.riskAdvisory());
        org.junit.jupiter.api.Assertions.assertNull(absent.ledger());
        assertNotNull(absent.stepRepository(), "行侧账端口独立于工具域开关，缺席臂仍须在位");
    }
}
