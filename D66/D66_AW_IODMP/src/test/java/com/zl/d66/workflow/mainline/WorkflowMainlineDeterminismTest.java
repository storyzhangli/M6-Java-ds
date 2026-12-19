package com.zl.d66.workflow.mainline;

import com.zl.d66.workflow.model.WorkflowFailureCode;
import com.zl.d66.workflow.model.WorkflowNode;
import com.zl.d66.workflow.state.WorkflowStateEventPolicy;
import com.zl.d66.workflow.state.WorkflowStatePO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ML-D／ML-S 族：确定性可重放与敏感面（本代主题的"确定性"两字唯一的可执行定义）。
 *
 * <p><b>为什么这里的断言比行为族更严</b>：{@code MainlineClock.fixed} 让时钟成为注入量而非
 * 环境量，因此"同一入参 → 逐步完全相同"在本代是<b>可断言的硬命题</b>，不是"尽量稳定"。
 * 一旦将来有人把节点耗时改成读系统钟、或在决策里引入 {@code UUID}/{@code HashMap} 迭代序，
 * 本族会立刻变红——这正是它存在的目的。</p>
 *
 * <p>敏感面判据沿用已锁口径：实质读法（零凭据明文、零凭据摘要；文件完整性哈希豁免），
 * 扫描对象是<b>落盘的两面账</b>与三个 {@code toString}，不是源码注释。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
@DisplayName("ML-D 确定性 ＋ ML-S 敏感面")
class WorkflowMainlineDeterminismTest {

    private static MainlineFixture ready() {
        return new MainlineFixture().withDefaultHits().withChatAnswer(
                "E-412 表示主轴过热，建议停机后检查冷却系统。[S1]");
    }

    // ==== 确定性 ====

    @Test
    @DisplayName("ML-D-01 同一入参两次跑：逐步四轴、阶段序、调用计数、时间戳全格相同")
    void mld_01_same_input_same_steps() {
        MainlineFixture fixture = ready();
        MainlineResult first = fixture.run(fixture.happy("WFS-" + "d1".repeat(16)));
        MainlineResult second = fixture.run(fixture.happy("WFS-" + "d2".repeat(16)));

        assertEquals(first.chainLength(), second.chainLength());
        assertEquals(first.nodeSequence(), second.nodeSequence());
        assertEquals(first.phases(), second.phases());
        assertEquals(first.stepPhases(), second.stepPhases());
        assertEquals(first.outcome(), second.outcome());
        assertEquals(first.modelCalls(), second.modelCalls());
        assertEquals(first.retrievalCalls(), second.retrievalCalls());
        assertEquals(first.ledgerWrites(), second.ledgerWrites());
        assertEquals(first.stateAxisWrites(), second.stateAxisWrites());
        assertEquals(first.citations().size(), second.citations().size());
        assertEquals(first.answer(), second.answer());
        for (int i = 0; i < first.steps().size(); i++) {
            MainlineStepRecord a = first.steps().get(i);
            MainlineStepRecord b = second.steps().get(i);
            assertEquals(a.seq(), b.seq(), "第 " + i + " 步序号漂移");
            assertEquals(a.node(), b.node(), "第 " + i + " 步节点漂移");
            assertEquals(a.phase(), b.phase(), "第 " + i + " 步阶段漂移");
            assertEquals(a.stage(), b.stage(), "第 " + i + " 步结论轴漂移");
            assertEquals(a.verdict(), b.verdict(), "第 " + i + " 步裁决轴漂移");
            assertEquals(a.failureCode(), b.failureCode(), "第 " + i + " 步失败码漂移");
            assertEquals(a.calls(), b.calls(), "第 " + i + " 步真件调用数漂移");
            assertEquals(a.elapsedMillis(), b.elapsedMillis(),
                    "固定时钟下步耗时必须是确定值（非负且可核对）");
            assertTrue(a.elapsedMillis() >= 0L, "耗时列口径：非负");
        }
    }

    @Test
    @DisplayName("ML-D-02 跨工装实例仍逐步相同（无实例态泄漏，无静态累加）")
    void mld_02_no_cross_instance_state_leak() {
        MainlineResult a = ready().run(ready().happy("WFS-" + "a1".repeat(16)));
        MainlineResult b = ready().run(ready().happy("WFS-" + "b2".repeat(16)));
        assertEquals(a.nodeSequence(), b.nodeSequence());
        assertEquals(a.stepPhases(), b.stepPhases());
        assertEquals(a.steps().size(), b.steps().size());
        for (int i = 0; i < a.steps().size(); i++) {
            assertEquals(a.steps().get(i).stage(), b.steps().get(i).stage());
            assertEquals(a.steps().get(i).verdict(), b.steps().get(i).verdict());
        }
    }

    @Test
    @DisplayName("ML-D-03 步骤序号连续且节点唯一（八节点链禁重复进入）")
    void mld_03_seq_is_contiguous_and_nodes_unique() {
        MainlineResult result = ready().run(ready().happy("WFS-" + "c3".repeat(16)));
        List<Integer> seqs = new ArrayList<>();
        for (MainlineStepRecord step : result.steps()) {
            seqs.add(step.seq());
        }
        for (int i = 0; i < seqs.size(); i++) {
            assertEquals(i + 1, seqs.get(i),
                    "步序号从 1 起连续（在册口径＝WorkflowEngine Step.index()+1，与 two_mainline_step.step_seq 同源）");
        }
        assertEquals(result.steps().size(),
                result.steps().stream().map(MainlineStepRecord::node).distinct().count(),
                "本代六臂均无节点重入（有界重试属 D67 射程）");
    }

    @Test
    @DisplayName("ML-D-04 runId 隔离：两条链的账面按 run 分组互不串账")
    void mld_04_runs_are_isolated_on_ledger() {
        MainlineFixture fixture = ready();
        String runA = "WFS-" + "aa".repeat(16);
        String runB = "WFS-" + "bb".repeat(16);
        MainlineResult a = fixture.run(fixture.happy(runA));
        MainlineResult b = fixture.run(fixture.happy(runB));

        assertEquals(a.chainLength(), fixture.stepRepository.rows.stream()
                .filter(row -> row.getRunId().equals(runA)).count());
        assertEquals(b.chainLength(), fixture.stepRepository.rows.stream()
                .filter(row -> row.getRunId().equals(runB)).count());
        assertEquals(2 * a.chainLength(), fixture.stepRepository.rows.size());
        assertFalse(a.steps().equals(b.steps()) && a.runId().equals(b.runId()),
                "两次跑的 runId 必须不同（否则无法分账）");
        assertEquals(runA, a.runId());
        assertEquals(runB, b.runId());
    }

    @Test
    @DisplayName("ML-D-05 同 runId 重放：步骤账按唯一键拒收，链路本身不崩且结论不变")
    void mld_05_replay_is_rejected_by_unique_key_not_exception() {
        MainlineFixture fixture = ready();
        String runId = "WFS-" + "e5".repeat(16);
        MainlineResult first = fixture.run(fixture.happy(runId));
        long rowsAfterFirst = fixture.stepRepository.rows.size();
        MainlineResult second = fixture.run(fixture.happy(runId));

        assertEquals(first.chainLength(), second.chainLength(), "重放不得改变链形");
        assertEquals(first.outcome(), second.outcome());
        assertTrue(fixture.stepRepository.rejections > 0,
                "唯一键 (run_id, step_seq) 冲突必须被拒收而不是覆盖");
        assertEquals(rowsAfterFirst, fixture.stepRepository.rows.size(), "冲突行不入库（拒收而非覆盖）");
    }

    @Test
    @DisplayName("ML-D-06 两面账开关独立：关掉任一面，另一面笔数与业务结论都不受影响")
    void mld_06_ledger_switches_are_orthogonal() {
        MainlineConfig noStep = new MainlineConfig();
        noStep.setStepLedgerEnabled(false);
        MainlineFixture stepOff = new MainlineFixture(noStep).withDefaultHits()
                .withChatAnswer("E-412 主轴过热。[S1]");
        MainlineResult a = stepOff.run(stepOff.happy("WFS-" + "f6".repeat(16)));
        assertEquals(0, stepOff.stepRepository.rows.size(), "步骤账开关关掉必须零行");
        assertEquals(8, a.stateAxisWrites(), "状态轴不受步骤账开关影响");
        assertEquals(MainlineOutcome.ANSWERED, a.outcome(), "账面开关不得改业务结论");

        MainlineConfig noState = new MainlineConfig();
        noState.setStateAxisEnabled(false);
        MainlineFixture stateOff = new MainlineFixture(noState).withDefaultHits()
                .withChatAnswer("E-412 主轴过热。[S1]");
        MainlineResult b = stateOff.run(stateOff.happy("WFS-" + "07".repeat(16)));
        assertEquals(0, b.stateAxisWrites());
        assertEquals(0, stateOff.stateRepository.rows.size());
        assertEquals(8, b.ledgerWrites(), "步骤账 7 笔 ＋ 审计 1 笔不受状态轴开关影响");
        assertEquals(MainlineOutcome.ANSWERED, b.outcome());
    }

    @Test
    @DisplayName("ML-D-07 CAS 判负臂：状态轴停在前一步，业务结论与步骤账照旧")
    void mld_07_cas_loss_does_not_break_the_chain() {
        MainlineFixture fixture = ready();
        MainlineResult before = fixture.run(fixture.happy("WFS-" + "18".repeat(16)));
        fixture.stateRepository.forceCasLoss = true;
        MainlineResult after = fixture.run(fixture.happy("WFS-" + "29".repeat(16)));

        assertEquals(before.chainLength(), after.chainLength(), "D65 在册口径：CAS 判负不重试");
        assertEquals(MainlineOutcome.ANSWERED, after.outcome());
        assertEquals(1, after.stateAxisWrites(),
                "建行不是 CAS 动作（insert 恒成功），判负只发生在推进上；因此全败臂仍有 1 笔初始行");
        assertTrue(after.state().stateAxisFailures() >= 1,
                "判负必须计入 failures（与有意的 skips 分列）");
        assertEquals(0, after.state().stateAxisSkips());
        assertTrue(fixture.stateRepository.casLosses >= 1);
    }

    // ==== 敏感面 ====

    @Test
    @DisplayName("ML-S-01 三面落盘零消息原文、零凭据词面（含 toString 投影）")
    void mls_01_no_message_text_and_no_credential_on_disk() throws IOException {
        MainlineFixture fixture = ready();
        String runId = "WFS-" + "3a".repeat(16);
        MainlineResult result = fixture.run(fixture.happy(runId));

        StringBuilder corpus = new StringBuilder();
        for (MainlineStepPO row : fixture.stepRepository.rows) {
            corpus.append(row);
        }
        for (WorkflowStatePO row : fixture.stateRepository.rows.values()) {
            corpus.append(row).append(row.getErrorSummary()).append(row.getLastEventKey());
        }
        Path ledger = fixture.ledgerDir.resolve("mainline-ledger.jsonl");
        assertTrue(Files.exists(ledger), "审计台账必须真实落盘（本代唯一写文件面）");
        corpus.append(Files.readString(ledger));
        corpus.append(result).append(result.state()).append(result.state().request());

        String text = corpus.toString();
        for (String forbidden : List.of(MainlineFixture.MSG_FULL, "CK-6150", "SN-88213")) {
            assertFalse(text.contains(forbidden), "落盘面禁含消息原文：" + forbidden);
        }
        for (String keyword : List.of("password", "api-key", "apikey", "Bearer",
                "authorizationBearer", "secret", "token")) {
            assertFalse(text.toLowerCase().contains(keyword.toLowerCase()),
                    "落盘面禁含凭据词面：" + keyword);
        }
        assertFalse(fixture.request(runId, MainlineFixture.MSG_FULL,
                MainlineFixture.SCENE, true, false).toString().contains(MainlineFixture.MSG_FULL),
                "请求投影同样禁原文");
    }

    @Test
    @DisplayName("ML-S-02 状态轴摘要与事件键走 D65 单源：脱敏、限长、形态三判据")
    void mls_02_state_axis_reuses_d65_guards() {
        MainlineFixture fixture = ready();
        fixture.run(fixture.happy("WFS-" + "4b".repeat(16)));
        WorkflowStatePO row = fixture.stateRepository.rows.values().iterator().next();
        assertTrue(WorkflowStateEventPolicy.RUN_ID_PATTERN.matcher(row.getRunId()).matches());
        assertTrue(WorkflowStateEventPolicy.EVENT_KEY_PATTERN.matcher(row.getLastEventKey())
                .matches(), "事件键必须是在册 WS- 形态（单源 keyOf，禁主链自拼）");
        assertTrue(row.getErrorSummary().length() <= WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH);
        assertFalse(row.getErrorSummary().contains(MainlineFixture.MSG_FULL));
        assertTrue(row.getErrorSummary().contains("主链推进至节点"), "摘要走主链固定话术");
        for (String code : List.of(row.getErrorCode(), row.getState(), row.getCurrentNode())) {
            assertNotNullish(code);
        }
        assertEquals(MainlineFixture.SYNTHETIC_PREFIX + "t1", row.getTenantId(),
                "身份位取权威 AuthContext（非入参位）");
    }

    private static void assertNotNullish(String value) {
        assertTrue(value != null, "状态行的码列禁 null（空串是在册表达）");
    }

    @Test
    @DisplayName("ML-S-03 审计台账行 21 键齐备且键名与 D65 件一致，值面零凭据")
    void mls_03_audit_entry_shape_is_authoritative() throws IOException {
        MainlineFixture fixture = ready();
        fixture.run(fixture.happy("WFS-" + "5c".repeat(16)));
        String line = Files.readString(fixture.ledgerDir.resolve("mainline-ledger.jsonl")).strip();
        Map<String, Object> parsed = new com.fasterxml.jackson.databind.ObjectMapper()
                .readValue(line, Map.class);
        assertEquals(21, parsed.size(),
                "统计口径：ToolCallLedgerEntry 21 组件，台账行键数必须等量（零自增列）");
        for (String key : List.of("ts", "toolName", "catalogVersion", "riskLevel", "sideEffect",
                "actorUserId", "tenantId", "role", "action", "targetRef", "requestId", "traceId",
                "argsSha256", "paramCount", "permissionDecision", "status", "reasonCode",
                "resultCount", "elapsedMillis", "timeoutMillis", "remoteCalled")) {
            assertTrue(parsed.containsKey(key), "缺键：" + key);
        }
        assertEquals("workflow_mainline_run", parsed.get("toolName"));
        assertEquals("R2", parsed.get("riskLevel"));
        assertEquals("DB_WRITE", parsed.get("sideEffect"));
        assertEquals("ANSWERED", parsed.get("status"));
        assertEquals(Boolean.FALSE, parsed.get("remoteCalled"),
                "主链审计位禁声称发生远程调用");
        String argsSha256 = String.valueOf(parsed.get("argsSha256"));
        assertTrue(argsSha256.length() == 64, "argsSha256 是标识串的 SHA-256（非消息原文哈希）");
        assertFalse(line.contains(MainlineFixture.MSG_FULL));
    }

    @Test
    @DisplayName("ML-S-04 受控拒答臂的码列全在册，且状态行不为拒答消失（哨兵身份位可查）")
    void mls_04_denied_arm_keeps_ledger_with_sentinel_identity() {
        MainlineFixture fixture = ready();
        fixture.accessEnabled = true;
        fixture.authContext = null;
        String runId = "WFS-" + "6d".repeat(16);
        MainlineRequest request = new MainlineRequest(runId, "", "", "two-fixture-owner",
                MainlineRequest.NO_SESSION, runId, MainlineFixture.SCENE,
                MainlineFixture.MSG_FULL, List.of(), true, false);
        MainlineResult result = fixture.run(request);

        assertEquals(2, result.chainLength());
        List<MainlineStepPO> rows = fixture.stepRepository.findByRunId(runId);
        assertEquals(2, rows.size(), "生产形状（入参租户为空）下两笔步骤账仍须落齐");
        assertEquals(WorkflowMainline.UNATTRIBUTED, rows.get(0).getTenantId(),
                "无法归因必须写成哨兵，禁静默丢账");
        WorkflowStatePO state = fixture.stateRepository.findByRunId(runId).get(0);
        assertEquals(WorkflowFailureCode.TOOL_DENIED_CONTEXT.code(), state.getErrorCode());
        assertEquals("SUCCEEDED", state.getState());
    }

    @Test
    @DisplayName("ML-S-05 哨兵只影响身份位：节点码、阶段码、结论码仍全部取自在册枚举")
    void mls_05_sentinel_does_not_touch_business_axes() {
        MainlineFixture fixture = ready();
        fixture.accessEnabled = true;
        fixture.authContext = null;
        String runId = "WFS-" + "7e".repeat(16);
        MainlineResult result = fixture.run(new MainlineRequest(runId, "", "",
                "two-fixture-owner", MainlineRequest.NO_SESSION, runId,
                MainlineFixture.SCENE, MainlineFixture.MSG_FULL, List.of(), true, false));

        MainlineStepPO first = fixture.stepRepository.findByRunId(runId).get(0);
        assertEquals(WorkflowNode.AUTHZ.name(), first.getNodeCode());
        assertEquals(MainlinePhase.INPUT_VALIDATE.name(), first.getPhaseCode());
        assertEquals("DENIED", first.getVerdictCode());
        assertEquals(WorkflowFailureCode.TOOL_DENIED_CONTEXT.code(), first.getFailureCode());
        assertFalse(first.getStageCode().isBlank());
        assertTrue(result.ledgerWrites() >= 3, "两笔步骤账 ＋ 一笔审计账");
    }
}
