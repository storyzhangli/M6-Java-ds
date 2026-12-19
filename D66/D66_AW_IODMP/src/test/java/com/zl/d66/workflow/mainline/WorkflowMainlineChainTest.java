package com.zl.d66.workflow.mainline;

import com.zl.d66.workflow.model.WorkflowFailureCode;
import com.zl.d66.workflow.model.WorkflowNode;
import com.zl.d66.workflow.model.WorkflowStage;
import com.zl.d66.workflow.model.WorkflowVerdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ML-2／ML-3／ML-4／ML-5 族：固定主链的步序与六臂行为（当日交付物「Workflow 主链」的验收件）。
 *
 * <p><b>本族的判定重点不是"返回值对不对"，而是"链路走没走对"</b>：
 * 每条臂都同时钉三件事——节点序列（顺序确定性）、阶段折叠（四轴对齐）、
 * 调用计数（负向是否真的零外呼）。只断言答案文本是弱断言：
 * 文本对但多调了一次模型，或跳过了 RISK_GATE，本族必须能抓住。</p>
 *
 * <p><b>链长为何可以写死</b>：步序长度不是参数，而是
 * {@code WorkflowDefinition.TRANSITIONS} 的推论（引擎的步上限恒为节点数 8）。
 * 若拓扑被改，本族与 {@code WorkflowDefinitionTest} 会同时变红——
 * 这是有意的双重锚定，而不是巧合。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
@DisplayName("ML-2/3/4/5 主链步序与六臂")
class WorkflowMainlineChainTest {

    private static final List<WorkflowNode> HAPPY = List.of(
            WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, WorkflowNode.CONTEXT_LOAD,
            WorkflowNode.RETRIEVE, WorkflowNode.RISK_GATE, WorkflowNode.EMIT, WorkflowNode.AUDIT);

    private static MainlineFixture ready() {
        return new MainlineFixture().withDefaultHits().withChatAnswer(
                "E-412 表示主轴过热，建议停机后检查冷却系统。[S1]");
    }

    // ==== 正向臂 ====

    @Test
    @DisplayName("ML-2-01 正向臂七步全序，四轴一致，两面账各按位落齐")
    void ml2_01_happy_path_full_sequence() {
        MainlineFixture fixture = ready();
        MainlineResult result = fixture.run(fixture.happy("WFS-" + "a".repeat(32)));

        assertEquals(WorkflowMainline.CHAIN_HAPPY, result.chainLength(),
                "正向主链必须是 7 步（AUTHZ>CLASSIFY>CONTEXT_LOAD>RETRIEVE>RISK_GATE>EMIT>AUDIT）");
        assertEquals(HAPPY, result.nodeSequence(), "节点序列漂移");
        assertEquals(List.of(MainlinePhase.INPUT_VALIDATE, MainlinePhase.INTENT_CLASSIFY,
                        MainlinePhase.EVIDENCE_RETRIEVAL, MainlinePhase.ANSWER_GENERATION,
                        MainlinePhase.GOVERNANCE),
                result.phases(), "阶段折叠必须恰为五段且按序（DEC-02 甲 的 8→5 折叠表）");
        assertEquals(MainlineOutcome.ANSWERED, result.outcome());
        assertEquals(WorkflowVerdict.ANSWER, result.finalVerdict());
        assertEquals(WorkflowStage.ANSWERED, result.finalStage());
        assertNull(result.finalFailureCode(), "正向臂不得携带失败码");
        assertTrue(result.audited(), "AUDIT 步必须完成");
        assertTrue(result.reachedGovernance());

        assertEquals(1, result.modelCalls(), "正向臂必须且只能调一次模型");
        assertEquals(1, result.retrievalCalls(), "正向臂必须且只能召回一次");
        assertEquals(1, result.state().catalogLookups(), "RISK_GATE 必须查一次在册契约");
        assertEquals(8, result.stateAxisWrites(), "状态轴笔数 = 链长＋1（首步 open＋RUNNING，其后每步一笔）");
        assertEquals(8, result.ledgerWrites(), "步骤台账 7 笔 ＋ 审计台账 1 笔");
        assertEquals(7, fixture.stepRepository.appends);
        assertEquals(7, fixture.ledgerNodes().size());
        assertEquals(List.of("AUTHZ", "CLASSIFY", "CONTEXT_LOAD", "RETRIEVE", "RISK_GATE",
                "EMIT", "AUDIT"), fixture.ledgerNodes());
        assertEquals("SUCCEEDED", fixture.finalState("WFS-" + "a".repeat(32)));
        assertNotNull(result.answer());
        assertTrue(result.answer().contains("E-412"), "答案必须由在册命中经清洗后产出");
    }

    @Test
    @DisplayName("ML-2-02 每步台账行的码值全部在册且零原文（留痕列只有长度事实）")
    void ml2_02_ledger_rows_are_axis_clean() {
        MainlineFixture fixture = ready();
        String runId = "WFS-" + "b".repeat(32);
        fixture.run(fixture.happy(runId));

        List<MainlineStepPO> rows = fixture.stepRepository.rows;
        assertEquals(7, rows.size());
        for (MainlineStepPO row : rows) {
            assertEquals(runId, row.getRunId());
            assertTrue(MainlineStepRepository.METHOD_SURFACE.contains("append/1"),
                    "端口注册表必须包含 append/1（DEC-12 甲 的核对锚点）");
            assertNotNull(WorkflowNode.valueOf(row.getNodeCode()), "node_code 必须在册");
            assertNotNull(MainlinePhase.valueOf(row.getPhaseCode()), "phase_code 必须在册");
            assertFalse(row.getStageCode().contains(" "), "stage_code 必须是枚举码");
            assertNotNull(WorkflowVerdict.valueOf(row.getVerdictCode()), "verdict_code 必须在册");
            assertTrue(row.getFailureCode().isEmpty()
                            || WorkflowFailureCode.valueOf(row.getFailureCode()) != null,
                    "failure_code 空串或在册码，禁自由文本");
            assertTrue(row.getInputChars() > 0, "入参长度事实必须落账");
            assertNotNull(row.getStartedAt());
            assertNotNull(row.getFinishedAt());
            assertTrue(row.elapsedMillis() >= 0L);
        }
        String dump = String.join("|", rows.stream().map(MainlineStepPO::toString).toList());
        assertFalse(dump.contains(MainlineFixture.MSG_FULL), "台账行禁含入参原文");
    }

    // ==== 负向臂 ====

    @Test
    @DisplayName("ML-3-01 越权臂两步收口，零召回零模型，状态轴判 FAILED 且带码")
    void ml3_01_unauthorized_short_circuits_before_any_read() {
        MainlineFixture fixture = ready().withoutAuth();
        String runId = "WFS-" + "c".repeat(32);
        MainlineResult result = fixture.run(fixture.happy(runId));

        assertEquals(WorkflowMainline.CHAIN_DENIED, result.chainLength(), "越权必须两步收口");
        assertEquals(List.of(WorkflowNode.AUTHZ, WorkflowNode.AUDIT), result.nodeSequence());
        MainlineStepRecord authz = result.stepOf(WorkflowNode.AUTHZ);
        assertEquals(WorkflowStage.DENIED, authz.stage());
        assertEquals(WorkflowVerdict.DENIED, authz.verdict());
        assertEquals(WorkflowFailureCode.TOOL_DENIED_CONTEXT, authz.failureCode());
        assertEquals(List.of(MainlinePhase.INPUT_VALIDATE, MainlinePhase.GOVERNANCE),
                result.phases());
        assertEquals(MainlineOutcome.DENIED_BY_GUARD, result.outcome());
        assertEquals(0, result.modelCalls());
        assertEquals(0, result.retrievalCalls(), "越权链禁发生任何召回");
        assertEquals(0, fixture.retrieval.calls);
        assertEquals(0, fixture.chat.calls);
        assertEquals(3, result.stateAxisWrites());
        assertEquals("SUCCEEDED", fixture.finalState(runId),
                "受控拒答仍是链路按设计收口（执行态轴与业务结论轴不同轴）");
        assertEquals(WorkflowFailureCode.TOOL_DENIED_CONTEXT.code(),
                fixture.stateErrorCode(runId), "终态 FAILED 必须带业务失败码（D65 在册约束）");
    }

    @Test
    @DisplayName("ML-3-02 场景越白名单：入参门在身份门之前，两步收口且判 ARGS_INVALID")
    void ml3_02_scene_outside_whitelist_is_input_rejection() {
        MainlineFixture fixture = ready();
        String runId = "WFS-" + "d".repeat(32);
        MainlineResult result = fixture.run(
                fixture.request(runId, MainlineFixture.MSG_FULL, MainlineFixture.SCENE_OUTSIDE,
                        true, false));

        assertEquals(WorkflowMainline.CHAIN_DENIED, result.chainLength());
        MainlineStepRecord authz = result.stepOf(WorkflowNode.AUTHZ);
        assertEquals(WorkflowStage.ARGS_INVALID, authz.stage());
        assertEquals(WorkflowFailureCode.TOOL_ARGS_INVALID, authz.failureCode());
        assertEquals(0, fixture.chat.calls, "越界场景不得触达模型");
        assertEquals("SUCCEEDED", fixture.finalState(runId));
        assertEquals(WorkflowFailureCode.TOOL_ARGS_INVALID.code(), fixture.stateErrorCode(runId));
    }

    @Test
    @DisplayName("ML-3-03 身份权威缺席：走开发态最小身份视图并外显标志，链路仍完整")
    void ml3_03_missing_guard_authority_is_visible_not_disguised() {
        MainlineFixture fixture = ready();
        fixture.accessEnabled = false;
        String runId = "WFS-" + "e".repeat(32);
        MainlineResult result = fixture.run(fixture.happy(runId));

        assertTrue(result.state().devIdentity(),
                "AccessGuard 缺席必须外显（禁伪装成已鉴权）");
        assertEquals(MainlineOutcome.ANSWERED, result.outcome());
        assertEquals(WorkflowMainline.CHAIN_HAPPY, result.chainLength());
        assertNotNull(result.state().principal());
        assertEquals(MainlineFixture.SYNTHETIC_PREFIX + "owner",
                result.state().principal().userId(), "缺席时身份位取入口 owner");
    }

    @Test
    @DisplayName("ML-4-01 零可分类信号：三步收口，落 INTENT_CLASSIFY_FAILED 且禁与入参拒混淆")
    void ml4_01_unclassifiable_input_uses_own_failure_code() {
        MainlineFixture fixture = ready();
        String runId = "WFS-" + "f".repeat(32);
        MainlineResult result = fixture.run(fixture.request(runId, MainlineFixture.MSG_NOISE,
                MainlineFixture.SCENE, true, false));

        assertEquals(WorkflowMainline.CHAIN_CLASSIFY_FAILED, result.chainLength());
        assertEquals(List.of(WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, WorkflowNode.AUDIT),
                result.nodeSequence());
        MainlineStepRecord classify = result.stepOf(WorkflowNode.CLASSIFY);
        assertEquals(WorkflowFailureCode.INTENT_CLASSIFY_FAILED, classify.failureCode(),
                "分类失败必须与 TOOL_ARGS_INVALID（入参越门）分主体，否则运维无法归因");
        assertEquals(MainlineOutcome.REFUSED_CLASSIFICATION_INVALID, result.outcome());
        assertEquals(0, fixture.chat.calls);
        assertEquals(0, result.retrievalCalls());
    }

    @Test
    @DisplayName("ML-4-02 需澄清臂五步，零模型零检索，文案与轨道位取前代在册值")
    void ml4_02_clarification_arm_never_calls_model() {
        MainlineFixture fixture = ready();
        String runId = "WFS-" + "0123456789abcdef0123456789abcdef";
        MainlineResult result = fixture.run(fixture.request(runId, MainlineFixture.MSG_THIN,
                MainlineFixture.SCENE, true, false));

        assertEquals(WorkflowMainline.CHAIN_CLARIFY, result.chainLength());
        assertEquals(List.of(WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, WorkflowNode.CONTEXT_LOAD,
                WorkflowNode.EMIT, WorkflowNode.AUDIT), result.nodeSequence());
        assertEquals(WorkflowStage.CLARIFY_REQUIRED,
                result.stepOf(WorkflowNode.CLASSIFY).stage());
        assertEquals(MainlineOutcome.CLARIFICATION_REQUIRED, result.outcome());
        assertEquals(0, result.modelCalls(), "澄清轨禁触模型");
        assertEquals(0, result.retrievalCalls(), "澄清轨不进 RETRIEVE");
        assertEquals(WorkflowMainline.MODE_RULES, result.mode());
        assertEquals(WorkflowClarificationText.CLARIFY_MODEL_MARKER, result.model());
        assertTrue(result.answer().startsWith("目前还不能确定具体故障原因。"));
        assertTrue(result.answer().contains(WorkflowClarificationText.NO_SOURCE_NOTE.trim()),
                "澄清文案须保留在册结句");
        assertTrue(result.clarification().required());
        assertEquals(0, result.citations().size(), "澄清轨零引用（未进检索段）");
    }

    @Test
    @DisplayName("ML-5-01 空检索六步且零模型调用；未开检索时走直答轨仍零召回")
    void ml5_01_empty_retrieval_never_reaches_model() {
        MainlineFixture fixture = new MainlineFixture().withChatAnswer("不应被调用");
        String runId = "WFS-" + "11".repeat(16);
        MainlineResult result = fixture.run(fixture.happy(runId));

        assertEquals(WorkflowMainline.CHAIN_NO_EVIDENCE, result.chainLength());
        assertEquals(List.of(WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, WorkflowNode.CONTEXT_LOAD,
                WorkflowNode.RETRIEVE, WorkflowNode.EMIT, WorkflowNode.AUDIT),
                result.nodeSequence());
        MainlineStepRecord retrieve = result.stepOf(WorkflowNode.RETRIEVE);
        assertEquals(WorkflowStage.NO_HIT, retrieve.stage(), "零命中禁改写成检索失败（契约在册口径）");
        assertEquals(WorkflowFailureCode.NO_EVIDENCE, retrieve.failureCode());
        assertEquals(WorkflowStage.NO_USABLE_CONTEXT, result.stepOf(WorkflowNode.EMIT).stage());
        assertEquals(MainlineOutcome.REFUSED_NO_EVIDENCE, result.outcome());
        assertEquals(0, result.modelCalls(), "无可用上下文禁进入生成段（本代最关键的可观测判据）");
        assertEquals(0, fixture.chat.calls);
        assertTrue(result.answer().contains("未检索到可核验"), "受控返回必须是固定话术");
    }

    @Test
    @DisplayName("ML-5-02 未开引用检索：召回零调用，答案来自直答轨且响应四轴保真")
    void ml5_02_direct_track_preserves_response_axes() {
        MainlineFixture fixture = ready();
        String runId = "WFS-" + "22".repeat(16);
        MainlineResult result = fixture.run(
                fixture.request(runId, MainlineFixture.MSG_FULL, MainlineFixture.SCENE, false, false));

        assertEquals(WorkflowMainline.CHAIN_NO_EVIDENCE, result.chainLength());
        assertEquals(0, result.retrievalCalls(), "未开检索禁发生召回");
        assertEquals(0, fixture.retrieval.calls);
        assertEquals(1, fixture.orchestrator.calls, "直答轨必须被调用一次");
        assertEquals(Boolean.FALSE, fixture.orchestrator.lastRetrieveEnabled);
        assertEquals(1, result.modelCalls());
        assertEquals(MainlineOutcome.ANSWERED, result.outcome(), "直答轨成功即已交付答案");
        assertEquals("mock", result.mode(), "mode 必须取真件原值，禁本代自造");
        assertEquals("stub-direct", result.model());
        assertEquals(Boolean.TRUE, result.mocked());
        assertTrue(result.answer().contains("停机"));
    }

    @Test
    @DisplayName("ML-5-03 检索侧异常落 RETRIEVAL_FAILED，与零命中分码，链路仍走完 AUDIT")
    void ml5_03_retrieval_failure_is_not_no_hit() {
        MainlineFixture fixture = ready().withRetrievalFailure();
        String runId = "WFS-" + "33".repeat(16);
        MainlineResult result = fixture.run(fixture.happy(runId));

        MainlineStepRecord retrieve = result.stepOf(WorkflowNode.RETRIEVE);
        assertEquals(WorkflowStage.RETRIEVAL_FAILED, retrieve.stage());
        assertEquals(WorkflowFailureCode.TOOL_UPSTREAM_ERROR, retrieve.failureCode());
        assertEquals(WorkflowMainline.CHAIN_NO_EVIDENCE, result.chainLength());
        assertEquals(0, result.modelCalls());
        assertEquals(MainlineOutcome.REFUSED_NO_EVIDENCE, result.outcome());
        assertTrue(result.audited(), "读侧失败仍须审计收口");
    }

    // ==== 治理闸与超时 ====

    @Test
    @DisplayName("ML-6-01 风险闸：工具名未在册即 fail-closed 落 UNSUPPORTED")
    void ml6_01_unknown_gate_tool_fails_closed() {
        MainlineConfig config = new MainlineConfig();
        config.setGateToolName("two-fixture-not-registered");
        MainlineFixture fixture = new MainlineFixture(config).withDefaultHits()
                .withChatAnswer("不应被调用");
        String runId = "WFS-" + "44".repeat(16);
        MainlineResult result = fixture.run(fixture.happy(runId));

        assertEquals(WorkflowStage.UNSUPPORTED, result.stepOf(WorkflowNode.RISK_GATE).stage());
        assertEquals(WorkflowFailureCode.TOOL_ARGS_INVALID,
                result.stepOf(WorkflowNode.RISK_GATE).failureCode());
        assertEquals(List.of(WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, WorkflowNode.CONTEXT_LOAD,
                WorkflowNode.RETRIEVE, WorkflowNode.RISK_GATE, WorkflowNode.AUDIT),
                result.nodeSequence(), "未在册工具名必须在 EMIT 之前被拦下");
        assertEquals(0, result.modelCalls());
        assertEquals(WorkflowVerdict.DENIED, result.finalVerdict());
    }

    @Test
    @DisplayName("ML-6-02 预算闸在调用之前：超时臂零模型调用，且仍可判定重跑条件")
    void ml6_02_deadline_gate_blocks_the_call_itself() {
        MainlineConfig config = new MainlineConfig();
        config.setStepDeadlineMillis(5L); // 固定时钟每读一次前进 1ms，EMIT 步前已耗约 11ms
        MainlineFixture fixture = new MainlineFixture(config).withDefaultHits();
        String runId = "WFS-" + "55".repeat(16);
        MainlineResult result = fixture.run(fixture.happy(runId));

        MainlineStepRecord emit = result.stepOf(WorkflowNode.EMIT);
        assertEquals(WorkflowStage.TIMEOUT, emit.stage());
        assertEquals(WorkflowFailureCode.MODEL_TIMEOUT, emit.failureCode());
        assertEquals(0, result.modelCalls(), "预算耗尽时必须一次都不调模型");
        assertEquals(WorkflowMainline.CHAIN_HAPPY, result.chainLength());
        assertEquals(MainlineOutcome.REFUSED_GENERATION_TIMEOUT, result.outcome());
        assertEquals("SUCCEEDED", fixture.finalState(runId),
                "受控超时仍是正常收口（执行态轴与业务结论轴不同轴）");
    }

    @Test
    @DisplayName("ML-6-03 直答轨超时：真异常口径落 MODEL_TIMEOUT 且计入一次调用（禁就地重试）")
    void ml6_03_real_timeout_is_counted_and_not_retried() {
        MainlineFixture fixture = ready().withOrchestratorTimeout();
        String runId = "WFS-" + "66".repeat(16);
        MainlineResult result = fixture.run(
                fixture.request(runId, MainlineFixture.MSG_FULL, MainlineFixture.SCENE, false, false));

        MainlineStepRecord emit = result.stepOf(WorkflowNode.EMIT);
        assertEquals(WorkflowStage.TIMEOUT, emit.stage());
        assertEquals(WorkflowFailureCode.MODEL_TIMEOUT, emit.failureCode());
        assertEquals(1, result.modelCalls(), "超时是一次已发生的调用，禁伪装成零调用");
        assertEquals(1, fixture.orchestrator.calls, "主链禁在节点内重试");
        assertEquals(MainlineOutcome.REFUSED_GENERATION_TIMEOUT, result.outcome());
    }

    @Test
    @DisplayName("ML-6-04 生成段失败：真件吞异常后只能落 GENERATION_FAILED，已知边界如实记录")
    void ml6_04_generation_failure_maps_to_upstream() {
        MainlineFixture fixture = ready();
        fixture.chatFailure = new IllegalStateException("synthetic upstream break");
        String runId = "WFS-" + "77".repeat(16);
        MainlineResult result = fixture.run(fixture.happy(runId));

        assertEquals(WorkflowStage.GENERATION_FAILED, result.stepOf(WorkflowNode.EMIT).stage());
        assertEquals(WorkflowFailureCode.GENERATION_VALIDATION_FAILED,
                result.stepOf(WorkflowNode.EMIT).failureCode());
        assertEquals(1, result.modelCalls());
        assertEquals(MainlineOutcome.UPSTREAM_UNAVAILABLE, result.outcome());
    }

    // ==== 工单轨与审计失败 ====

    @Test
    @DisplayName("ML-7-01 工单轨八步唯一进入 APPROVAL，且 APPROVAL 零真件调用零写面")
    void ml7_01_approval_node_is_read_only() {
        MainlineFixture fixture = ready();
        String runId = "WFS-" + "88".repeat(16);
        MainlineResult result = fixture.run(new MainlineRequest(runId,
                MainlineFixture.SYNTHETIC_PREFIX + "t1", MainlineFixture.SYNTHETIC_PREFIX + "u1",
                MainlineFixture.SYNTHETIC_PREFIX + "owner", MainlineRequest.NO_SESSION, runId,
                MainlineFixture.SCENE, MainlineFixture.MSG_FULL, List.of(), true, true));

        assertEquals(WorkflowMainline.CHAIN_DRAFT, result.chainLength());
        assertEquals(1, result.occurrences(WorkflowNode.APPROVAL));
        MainlineStepRecord approval = result.stepOf(WorkflowNode.APPROVAL);
        assertEquals(WorkflowStage.PENDING_APPROVAL, approval.stage());
        assertEquals(0, approval.calls(), "APPROVAL 节点必须零真件调用（工作流不得自动批准）");
        assertEquals(WorkflowVerdict.DEFER_TO_HUMAN, approval.verdict());
        assertEquals(MainlineOutcome.APPROVAL_PENDING, result.outcome());
        assertTrue(result.state().draftProduced());
        assertEquals("SUCCEEDED", fixture.finalState(runId));
        assertEquals(8, result.stateAxisWrites(), "链长 8 但 APPROVAL 原地等待不计笔（WAITING_APPROVAL 无自环边）");
        assertEquals(9, result.ledgerWrites(), "步骤 8 笔 ＋ 审计 1 笔");
    }

    @Test
    @DisplayName("ML-7-02 审计不可用：整链判 AUDIT_UNAVAILABLE，禁把无账当成功（R5）")
    void ml7_02_audit_failure_is_fatal_to_the_run() {
        MainlineFixture fixture = ready();
        java.nio.file.Path blocker = fixture.ledgerDir.resolve("blocker.txt");
        try {
            java.nio.file.Files.writeString(blocker, "x");
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
        /* 台账父目录位被一个普通文件占据：ToolCallLedger#write 里的 createDirectories
           必抛 IOException 并被其 catch 转为 false——这是不碰权限、不删既有文件即可
           逼出写失败的确定形态（R5 fail-closed 的唯一可复现构造）。 */
        fixture.ledgerPath = blocker.resolve("mainline-ledger.jsonl");
        String runId = "WFS-" + "99".repeat(16);
        MainlineResult result = fixture.run(fixture.happy(runId));

        assertEquals(WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE,
                result.stepOf(WorkflowNode.AUDIT).failureCode());
        assertEquals(MainlineOutcome.AUDIT_UNAVAILABLE, result.outcome());
        /* {@code RunResult.audited} 的在册语义是"链路到达收口节点"而非"账已落成"：
           账是否落成看 AUDIT 步的 failure_code（本臂 APPROVAL_AUDIT_UNAVAILABLE）与
           {@code MainlineOutcome.AUDIT_UNAVAILABLE} 两处，这也是本代把审计失败上抬到结果轴的理由。 */
        assertTrue(result.audited(), "链路仍须到达收口节点（不是静默中断）");
        assertEquals("FAILED", fixture.finalState(runId));
        assertEquals(WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE.code(),
                fixture.stateErrorCode(runId));
    }

    @Test
    @DisplayName("ML-7-03 轮次收口并入 AUDIT：成功走 completeTurn，业务失败走 failTurn")
    void ml7_03_turn_close_is_folded_into_audit() {
        MainlineFixture happy = ready();
        happy.run(happy.happy("WFS-" + "aa".repeat(16)));
        assertEquals(1, happy.history.completed.size(), "成功链必须落一次轮次完成账");
        assertEquals(0, happy.history.failed.size());

        /* 用空检索臂而不是分类失败臂：后者在 CONTEXT_LOAD 之前就收口，
           轮次尚未开启，failTurn 无从谈起——"收口只针对已开启的轮次"正是本臂要钉的边界。 */
        MainlineFixture refused = new MainlineFixture().withChatAnswer("不应被调用");
        refused.run(refused.happy("WFS-" + "bb".repeat(16)));
        assertEquals(1, refused.history.failed.size(),
                "受控拒答同样要收口轮次，禁留 PENDING 悬挂");
        assertEquals(0, refused.history.completed.size());

        MainlineFixture denied = ready().withoutAuth();
        denied.run(denied.happy("WFS-" + "cc".repeat(16)));
        assertEquals(0, denied.conversation.calls,
                "身份门前失败时轮次尚未开启——收口只针对已开启的轮次");
        assertEquals(0, denied.history.failed.size());
    }

    // ==== 入参防御 ====

    @Test
    @DisplayName("ML-8-01 非法 runId 只跳状态轴，不影响台账轴与业务结论")
    void ml8_01_bad_run_id_skips_state_axis_only() {
        MainlineFixture fixture = ready();
        MainlineResult result = fixture.run(
                fixture.request("WFS-not-hex", MainlineFixture.MSG_FULL,
                        MainlineFixture.SCENE, true, false));

        assertEquals(WorkflowMainline.CHAIN_HAPPY, result.chainLength());
        assertEquals(MainlineOutcome.ANSWERED, result.outcome());
        assertEquals(0, result.stateAxisWrites(), "状态轴必须跳过（WFS 形态不合法）");
        assertEquals(0, result.state().stateAxisFailures(), "整链跳过是有意的，不得计入失败");
        assertEquals(7, result.state().stateAxisSkips());
        assertEquals(7, result.ledgerWrites() - 1, "台账轴不受影响：7 笔步骤账");
        assertEquals(7, fixture.stepRepository.rows.size());
    }

    @Test
    @DisplayName("ML-8-02 主链配置不自洽时装配期即抛（fail-fast 在容器不在业务路径）")
    void ml8_02_inconsistent_config_fails_at_wiring() {
        MainlineConfig config = new MainlineConfig();
        config.setMaxSteps(3);
        MainlineFixture fixture = ready();
        fixture.config = config;
        assertThrows(IllegalStateException.class, () -> new WorkflowMainline(fixture.buildDependencies()));
    }
}
