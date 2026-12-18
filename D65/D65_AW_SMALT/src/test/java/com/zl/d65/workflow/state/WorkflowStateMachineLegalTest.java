package com.zl.d65.workflow.state;

import com.zl.d65.workflow.model.WorkflowFailureCode;
import com.zl.d65.workflow.model.WorkflowNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SM-2 族｜合法边正向臂（任务书 §4 行 SM-2，配额 10 例，非 boot）。
 *
 * <p>覆盖主轨／澄清支轨／审批支轨／审批驳回回跑／取消／超时／失败／RUNNING 自环，
 * 每臂同时核对 {@code step_seq} 严格 ＋1 与 {@code version} 严格 ＋1（DEC-04 甲 双列互检、
 * DEC-05 甲 版本口径）。</p>
 *
 * @author D65 项目迭代（工作流状态机与合法转换）
 */
@DisplayName("SM-2 族｜20 条合法边的正向推进与双列互检")
class WorkflowStateMachineLegalTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 18, 10, 0, 0);

    private static final String TENANT = "two-fixture-tenant-sm";

    private static final String USER = "two-fixture-user-sm";

    private static final String TRACE = "two-fixture-trace-sm";

    @Test
    @DisplayName("SM-2-1 建行产生 CREATED／step_seq=1／version=0，且空串占位符不写 NA")
    void openProducesCreatedRow() {
        String key = WorkflowStateEventPolicy.keyOf(TENANT, runId("a1"), WorkflowRunState.CREATED,
                WorkflowRunState.CREATED, WorkflowNode.AUTHZ.code(), WorkflowStateRecorder.INITIAL_STEP);
        WorkflowStateMachine.Outcome opened = WorkflowStateMachine.open(runId("a1"), TENANT, USER,
                null, null, WorkflowNode.AUTHZ, TRACE, key, T0);
        WorkflowStatePO row = opened.row();
        assertEquals(WorkflowRunState.CREATED, WorkflowRunState.of(row.getState()));
        assertEquals(1, row.getStepSeq());
        assertEquals(0, row.getVersion());
        assertEquals("", row.getErrorCode(), "无失败必须写空串（对齐 D64 failure_code 纪律）");
        assertEquals("", row.getErrorSummary());
        assertEquals("", row.getSessionId(), "无会话必须写空串");
        assertEquals("", row.getDraftId());
        assertEquals(WorkflowNode.AUTHZ.code(), row.getCurrentNode());
        assertEquals(T0, row.getStartedAt());
        assertEquals(T0, row.getUpdatedAt());
        assertFalse(opened.reused());
        assertEquals(WorkflowStateMachine.REASON_OPENED, opened.reason());
        assertNull(row.getId(), "建行不得自赋主键（AUTO 由库给）");
    }

    @Test
    @DisplayName("SM-2-2 主轨八步跑通：CREATED → 6 次 RUNNING 自环 → SUCCEEDED 落在 AUDIT")
    void mainTrackReachesSucceededOnAudit() {
        WorkflowNode[] nodes = {WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, WorkflowNode.CONTEXT_LOAD,
                WorkflowNode.RETRIEVE, WorkflowNode.RISK_GATE, WorkflowNode.EMIT,
                WorkflowNode.APPROVAL, WorkflowNode.AUDIT};
        WorkflowRunState[] states = {WorkflowRunState.CREATED, WorkflowRunState.RUNNING,
                WorkflowRunState.RUNNING, WorkflowRunState.RUNNING, WorkflowRunState.RUNNING,
                WorkflowRunState.RUNNING, WorkflowRunState.RUNNING, WorkflowRunState.SUCCEEDED};
        WorkflowStatePO row = WorkflowStateMachine.drive(runId("b1"), TENANT, USER, TRACE,
                nodes, states, T0);
        assertEquals(WorkflowRunState.SUCCEEDED.code(), row.getState());
        assertEquals(WorkflowNode.AUDIT.code(), row.getCurrentNode());
        assertEquals(8, row.getStepSeq(), "八步推进 step_seq 必须到 8");
        assertEquals(7, row.getVersion(), "version 从 0 起，每步 +1 ⇒ 7");
        assertEquals("", row.getErrorCode(), "主轨成功不带失败码");
        assertEquals(T0.plusSeconds(7), row.getUpdatedAt());
    }

    @Test
    @DisplayName("SM-2-3 澄清支轨：RUNNING → WAITING_INPUT → RUNNING 合法回跑")
    void clarifyBranchReturnsToRunning() {
        WorkflowStatePO running = runningAt(WorkflowNode.RETRIEVE, "c1");
        WorkflowStateMachine.Outcome wait = WorkflowStateMachine.apply(running,
                WorkflowRunState.WAITING_INPUT, WorkflowNode.RETRIEVE,
                WorkflowStateRecorder.eventKeyFor(running, WorkflowRunState.WAITING_INPUT,
                        WorkflowNode.RETRIEVE), null, "缺少设备序列号", 1, T0.plusSeconds(1));
        assertTrue(wait.row().getErrorSummary().contains("设备序列号"), "等待补充原因应留在摘要列");
        WorkflowStateMachine.Outcome back = WorkflowStateMachine.apply(wait.row(),
                WorkflowRunState.RUNNING, WorkflowNode.RETRIEVE,
                WorkflowStateRecorder.eventKeyFor(wait.row(), WorkflowRunState.RUNNING,
                        WorkflowNode.RETRIEVE), null, null, 2, T0.plusSeconds(2));
        assertEquals(WorkflowRunState.RUNNING.code(), back.row().getState());
        assertEquals(4, back.row().getStepSeq());
        assertEquals(3, back.row().getVersion());
        assertEquals("", back.row().getErrorSummary(), "摘要为 null 时落空串，禁写 null");
    }

    @Test
    @DisplayName("SM-2-4 审批支轨：RUNNING → WAITING_APPROVAL（EMIT）→ SUCCEEDED（AUDIT）")
    void approvalBranchSucceeds() {
        WorkflowStatePO emit = runningAt(WorkflowNode.EMIT, "d1");
        WorkflowStatePO waiting = WorkflowStateMachine.apply(emit,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT,
                WorkflowStateRecorder.eventKeyFor(emit, WorkflowRunState.WAITING_APPROVAL,
                        WorkflowNode.EMIT), null, null, emit.getVersion(), T0.plusSeconds(1)).row();
        assertEquals(WorkflowRunState.WAITING_APPROVAL.code(), waiting.getState());
        WorkflowStatePO done = WorkflowStateMachine.apply(waiting, WorkflowRunState.SUCCEEDED,
                WorkflowNode.AUDIT, WorkflowStateRecorder.eventKeyFor(waiting,
                        WorkflowRunState.SUCCEEDED, WorkflowNode.AUDIT), null, null,
                waiting.getVersion(), T0.plusSeconds(2)).row();
        assertEquals(WorkflowRunState.SUCCEEDED.code(), done.getState());
        assertEquals(WorkflowNode.AUDIT.code(), done.getCurrentNode());
        assertTrue(WorkflowRunState.of(done.getState()).terminal(), "SUCCEEDED 必须是终态");
    }

    @Test
    @DisplayName("SM-2-5 审批驳回回跑：WAITING_APPROVAL → RUNNING（APPROVAL 节点）")
    void approvalRejectionReturnsToRunning() {
        WorkflowStatePO emit = runningAt(WorkflowNode.EMIT, "e1");
        WorkflowStatePO waiting = WorkflowStateMachine.apply(emit,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.APPROVAL,
                WorkflowStateRecorder.eventKeyFor(emit, WorkflowRunState.WAITING_APPROVAL,
                        WorkflowNode.APPROVAL), null, null, 1, T0.plusSeconds(1)).row();
        assertEquals(WorkflowNode.APPROVAL.code(), waiting.getCurrentNode());
        WorkflowStatePO back = WorkflowStateMachine.apply(waiting, WorkflowRunState.RUNNING,
                WorkflowNode.APPROVAL, WorkflowStateRecorder.eventKeyFor(waiting,
                        WorkflowRunState.RUNNING, WorkflowNode.APPROVAL),
                WorkflowFailureCode.APPROVAL_ARGS_INVALID, "驳回：证据不足",
                waiting.getVersion(), T0.plusSeconds(2)).row();
        assertEquals(WorkflowRunState.RUNNING.code(), back.getState());
        assertEquals("APPROVAL_ARGS_INVALID", back.getErrorCode(),
                "非 FAILED 态允许携带上一次失败码（读侧靠 error_code 是否为空判断）");
    }

    @Test
    @DisplayName("SM-2-6 取消边：四枚非终态均可 →CANCELLED")
    void cancelIsLegalFromEveryOpenState() {
        for (WorkflowRunState from : WorkflowRunState.openStates()) {
            WorkflowStatePO row = rowIn(from, "f-" + from.name().charAt(0));
            WorkflowStateMachine.Outcome out = WorkflowStateMachine.apply(row,
                    WorkflowRunState.CANCELLED, WorkflowNode.valueOf(row.getCurrentNode()),
                    WorkflowStateRecorder.eventKeyFor(row, WorkflowRunState.CANCELLED,
                            WorkflowNode.valueOf(row.getCurrentNode())), null, "调用方取消",
                    row.getVersion(), T0.plusSeconds(1));
            assertEquals(WorkflowRunState.CANCELLED.code(), out.row().getState(), "取消臂失败：" + from);
            assertTrue(out.row().getUpdatedAt().isAfter(out.row().getStartedAt()));
        }
    }

    @Test
    @DisplayName("SM-2-7 超时边：四枚非终态均可 →EXPIRED")
    void expireIsLegalFromEveryOpenState() {
        for (WorkflowRunState from : WorkflowRunState.openStates()) {
            WorkflowStatePO row = rowIn(from, "g-" + from.name().charAt(0));
            WorkflowStateMachine.Outcome out = WorkflowStateMachine.apply(row,
                    WorkflowRunState.EXPIRED, WorkflowNode.valueOf(row.getCurrentNode()),
                    WorkflowStateRecorder.eventKeyFor(row, WorkflowRunState.EXPIRED,
                            WorkflowNode.valueOf(row.getCurrentNode())),
                    WorkflowFailureCode.TOOL_TIMEOUT, null, row.getVersion(), T0.plusSeconds(1));
            assertEquals(WorkflowRunState.EXPIRED.code(), out.row().getState(), "超时臂失败：" + from);
            assertEquals("TOOL_TIMEOUT", out.row().getErrorCode());
            assertEquals("", out.row().getErrorSummary());
        }
    }

    @Test
    @DisplayName("SM-2-8 失败边：四枚非终态 →FAILED 且 error_code 与摘要同时落列")
    void failIsLegalFromEveryOpenState() {
        for (WorkflowRunState from : WorkflowRunState.openStates()) {
            WorkflowStatePO row = rowIn(from, "h-" + from.name().charAt(0));
            WorkflowNode node = WorkflowNode.valueOf(row.getCurrentNode());
            WorkflowStateMachine.Outcome out = WorkflowStateMachine.apply(row,
                    WorkflowRunState.FAILED, node,
                    WorkflowStateRecorder.eventKeyFor(row, WorkflowRunState.FAILED, node),
                    WorkflowFailureCode.NO_EVIDENCE, "检索零命中，无法给出结论",
                    row.getVersion(), T0.plusSeconds(1));
            assertEquals(WorkflowRunState.FAILED.code(), out.row().getState());
            assertEquals("NO_EVIDENCE", out.row().getErrorCode());
            assertEquals("检索零命中，无法给出结论", out.row().getErrorSummary());
        }
    }

    @Test
    @DisplayName("SM-2-9 RUNNING 自环沿 D64 EDGES 前进（DEC-09 甲 的正向半臂）")
    void runningSelfLoopAdvancesNode() {
        WorkflowStatePO authz = runningAt(WorkflowNode.AUTHZ, "i1");
        WorkflowStatePO classify = WorkflowStateMachine.apply(authz, WorkflowRunState.RUNNING,
                WorkflowNode.CLASSIFY, WorkflowStateRecorder.eventKeyFor(authz,
                        WorkflowRunState.RUNNING, WorkflowNode.CLASSIFY), null, null,
                authz.getVersion(), T0.plusSeconds(1)).row();
        assertEquals(WorkflowRunState.RUNNING.code(), classify.getState());
        assertEquals(WorkflowNode.CLASSIFY.code(), classify.getCurrentNode());
        assertEquals(authz.getStepSeq() + 1, classify.getStepSeq());
        assertEquals(authz.getVersion() + 1, classify.getVersion());
    }

    @Test
    @DisplayName("SM-2-10 每次生效推进 step_seq／version 各 +1，且 Outcome 的 reused 与 reason 自洽")
    void stepAndVersionAdvanceMonotonically() {
        WorkflowStatePO row = runningAt(WorkflowNode.RETRIEVE, "j1");
        int step = row.getStepSeq();
        int version = row.getVersion();
        for (int i = 0; i < 3; i++) {
            WorkflowNode next = i == 0 ? WorkflowNode.RISK_GATE : (i == 1 ? WorkflowNode.EMIT
                    : WorkflowNode.APPROVAL);
            WorkflowStateMachine.Outcome out = WorkflowStateMachine.apply(row,
                    WorkflowRunState.RUNNING, next,
                    WorkflowStateRecorder.eventKeyFor(row, WorkflowRunState.RUNNING, next),
                    null, null, row.getVersion(), T0.plusSeconds(10 + i));
            assertEquals(WorkflowStateMachine.REASON_APPLIED, out.reason());
            assertFalse(out.reused());
            assertEquals(step + i + 1, out.row().getStepSeq());
            assertEquals(version + i + 1, out.row().getVersion());
            row = out.row();
        }
        assertEquals(5, row.getStepSeq(), "建行 1 步 ＋ 进 RUNNING 1 步 ＋ 3 次自环 ＝ 5");
        assertEquals(4, row.getVersion(), "version 自 0 起，4 次生效推进 ⇒ 4");
    }

    /** 造一行处于 {@code RUNNING@node} 的状态行（CREATED@AUTHZ → RUNNING@node 两步）。 */
    private static WorkflowStatePO runningAt(WorkflowNode node, String tag) {
        WorkflowStatePO created = WorkflowStateMachine.open(runId(tag), TENANT, USER, "", "",
                WorkflowNode.AUTHZ, TRACE,
                WorkflowStateEventPolicy.keyOf(TENANT, runId(tag), WorkflowRunState.CREATED,
                        WorkflowRunState.CREATED, WorkflowNode.AUTHZ.code(),
                        WorkflowStateRecorder.INITIAL_STEP), T0).row();
        return WorkflowStateMachine.apply(created, WorkflowRunState.RUNNING, node,
                WorkflowStateRecorder.eventKeyFor(created, WorkflowRunState.RUNNING, node),
                null, null, created.getVersion(), T0.plusSeconds(1)).row();
    }

    /** 造一行处于指定非终态（先走 RUNNING，再迁到目标态；仅用于取消／超时／失败臂）。 */
    private static WorkflowStatePO rowIn(WorkflowRunState state, String tag) {
        if (state == WorkflowRunState.CREATED) {
            return WorkflowStateMachine.open(runId(tag), TENANT, USER, "", "", WorkflowNode.AUTHZ,
                    TRACE, WorkflowStateEventPolicy.keyOf(TENANT, runId(tag),
                            WorkflowRunState.CREATED, WorkflowRunState.CREATED,
                            WorkflowNode.AUTHZ.code(), WorkflowStateRecorder.INITIAL_STEP),
                    T0).row();
        }
        if (state == WorkflowRunState.RUNNING) {
            return runningAt(WorkflowNode.CONTEXT_LOAD, tag);
        }
        WorkflowStatePO running = runningAt(state == WorkflowRunState.WAITING_APPROVAL
                ? WorkflowNode.EMIT : WorkflowNode.RETRIEVE, tag);
        return WorkflowStateMachine.apply(running, state, running.getCurrentNode() == null
                        ? WorkflowNode.RETRIEVE : WorkflowNode.valueOf(running.getCurrentNode()),
                WorkflowStateRecorder.eventKeyFor(running, state,
                        WorkflowNode.valueOf(running.getCurrentNode())), null, null,
                running.getVersion(), T0.plusSeconds(1)).row();
    }

    private static String runId(String tag) {
        StringBuilder hex = new StringBuilder();
        String seed = "d65sm" + tag;
        for (int i = 0; i < 32; i++) {
            hex.append(Character.forDigit((seed.charAt(i % seed.length()) * 31 + i * 7) & 0xF, 16));
        }
        return "WFS-" + hex;
    }
}
