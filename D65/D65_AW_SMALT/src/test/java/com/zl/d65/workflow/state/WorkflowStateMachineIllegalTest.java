package com.zl.d65.workflow.state;

import com.zl.d65.workflow.model.WorkflowFailureCode;
import com.zl.d65.workflow.model.WorkflowNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SM-3 族｜非法迁移与非法输入必拒（任务书 §4 行 SM-3，配额 14 例，非 boot）。
 *
 * <p>每例都断言<b>机读前缀</b>，不只断言「抛了异常」——空 {@code assertThrows} 会让
 * 「因为别的原因抛」也变绿（D64 已记教训）。负向臂与正向臂同等重要（项目规范 §4.4）。</p>
 *
 * @author D65 项目迭代（工作流状态机与合法转换）
 */
@DisplayName("SM-3 族｜非法迁移、终态再推进、步序回退与节点非相邻的拒绝语义")
class WorkflowStateMachineIllegalTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 18, 11, 0, 0);

    private static final String TENANT = "two-fixture-tenant-sm3";

    private static final String USER = "two-fixture-user-sm3";

    private static final String TRACE = "two-fixture-trace-sm3";

    @Test
    @DisplayName("SM-3-1 CREATED→SUCCEEDED 被拒（判据 1：未跑节点即收口＝伪造执行历史）")
    void createdCannotSucceedDirectly() {
        WorkflowStatePO created = created("k1");
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(created, WorkflowRunState.SUCCEEDED,
                        WorkflowNode.AUDIT, key(created, WorkflowRunState.SUCCEEDED,
                                WorkflowNode.AUDIT), null, null, 0, T0.plusSeconds(1)));
        assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_ILLEGAL_TRANSITION"), ex.getMessage());
    }

    @Test
    @DisplayName("SM-3-2 CREATED→WAITING_INPUT／WAITING_APPROVAL 均被拒（还没执行就挂起）")
    void createdCannotWaitDirectly() {
        WorkflowStatePO created = created("k2");
        for (WorkflowRunState to : new WorkflowRunState[]{WorkflowRunState.WAITING_INPUT,
                WorkflowRunState.WAITING_APPROVAL}) {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> WorkflowStateMachine.apply(created, to, WorkflowNode.AUTHZ,
                            key(created, to, WorkflowNode.AUTHZ), null, null, 0, T0.plusSeconds(1)),
                            "应拒：" + to);
            assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_ILLEGAL_TRANSITION"),
                    ex.getMessage());
        }
    }

    @Test
    @DisplayName("SM-3-3 CREATED 自环被拒（重放入队不是状态迁移，由幂等键承担）")
    void createdCannotSelfLoop() {
        WorkflowStatePO created = created("k3");
        assertFalse(WorkflowStateTransitions.isLegal(WorkflowRunState.CREATED,
                WorkflowRunState.CREATED));
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateTransitions.assertLegal(WorkflowRunState.CREATED,
                        WorkflowRunState.CREATED));
        assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_ILLEGAL_TRANSITION"), ex.getMessage());
    }

    @Test
    @DisplayName("SM-3-4 WAITING_INPUT→WAITING_APPROVAL 被拒（不得跳过执行直接出草稿）")
    void clarifyCannotJumpToApproval() {
        WorkflowStatePO waiting = waitingInput("k4");
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(waiting, WorkflowRunState.WAITING_APPROVAL,
                        WorkflowNode.EMIT, key(waiting, WorkflowRunState.WAITING_APPROVAL,
                                WorkflowNode.EMIT), null, null, waiting.getVersion(),
                        T0.plusSeconds(1)));
        assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_ILLEGAL_TRANSITION"), ex.getMessage());
    }

    @Test
    @DisplayName("SM-3-5 两枚等待态自环被拒（表内无此边；重复挂起由事件键判 reused）")
    void waitingStatesCannotSelfLoop() {
        for (WorkflowRunState s : new WorkflowRunState[]{WorkflowRunState.WAITING_INPUT,
                WorkflowRunState.WAITING_APPROVAL}) {
            assertFalse(WorkflowStateTransitions.isLegal(s, s), "表内不应在册 " + s + " 自环");
        }
        WorkflowStatePO waiting = waitingInput("k5");
        assertThrows(IllegalArgumentException.class, () -> WorkflowStateTransitions.assertLegal(
                WorkflowRunState.WAITING_INPUT, WorkflowRunState.WAITING_INPUT));
        assertEquals(WorkflowRunState.WAITING_INPUT.code(), waiting.getState());
    }

    @Test
    @DisplayName("SM-3-6 终态 4 行 × 8 列＝32 格全部抛 _TERMINAL_OUTGOING")
    void everyTerminalOutgoingCellIsRejected() {
        int cells = 0;
        for (WorkflowRunState from : WorkflowRunState.terminalStates()) {
            for (WorkflowRunState to : WorkflowRunState.values()) {
                cells++;
                IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                        () -> WorkflowStateTransitions.assertLegal(from, to),
                        "终态出边未拒：" + from + "→" + to);
                assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_TERMINAL_OUTGOING"),
                        from + "→" + to + " 的机读码不符：" + ex.getMessage());
            }
        }
        assertEquals(32, cells);
    }

    @Test
    @DisplayName("SM-3-7 已收口的行不能被状态机再推进（含同事件键的“复活”尝试）")
    void succeededRowCannotBeRevived() {
        WorkflowStatePO done = succeeded("k7");
        String sameKey = done.getLastEventKey();
        IllegalArgumentException outer = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(done, WorkflowRunState.RUNNING,
                        WorkflowNode.RETRIEVE, sameKey, null, null, done.getVersion(),
                        T0.plusSeconds(5)));
        assertTrue(outer.getMessage().startsWith("WF_STATE_REJECT_TERMINAL_OUTGOING"),
                "同键重放不得先于终态闸通过：" + outer.getMessage());
        IllegalArgumentException other = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(done, WorkflowRunState.FAILED,
                        WorkflowNode.RETRIEVE, key(done, WorkflowRunState.FAILED,
                                WorkflowNode.RETRIEVE), WorkflowFailureCode.TOOL_UPSTREAM_ERROR,
                        "迟到的失败回执", done.getVersion(), T0.plusSeconds(6)));
        assertTrue(other.getMessage().startsWith("WF_STATE_REJECT_TERMINAL_OUTGOING"),
                other.getMessage());
    }

    @Test
    @DisplayName("SM-3-8 步序回退被拒（手改 PO 的 step_seq 即 _STEP_BACKWARD）")
    void stepBackwardIsRejected() {
        WorkflowStatePO row = running("k8", WorkflowNode.RETRIEVE);
        row.setStepSeq(0);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(row, WorkflowRunState.FAILED,
                        WorkflowNode.RETRIEVE, key(row, WorkflowRunState.FAILED,
                                WorkflowNode.RETRIEVE), WorkflowFailureCode.TOOL_TIMEOUT, "超时",
                        row.getVersion(), T0.plusSeconds(1)));
        assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_STEP_BACKWARD"), ex.getMessage());
    }

    @Test
    @DisplayName("SM-3-9 RUNNING 自环但节点不动＝伪造进度，被拒（DEC-09 甲 的反向半臂）")
    void runningSelfLoopWithoutNodeAdvanceIsRejected() {
        WorkflowStatePO row = running("k9", WorkflowNode.RETRIEVE);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(row, WorkflowRunState.RUNNING,
                        WorkflowNode.RETRIEVE, key(row, WorkflowRunState.RUNNING,
                                WorkflowNode.RETRIEVE), null, null, row.getVersion(),
                        T0.plusSeconds(1)));
        assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_NODE_NOT_ADJACENT"), ex.getMessage());
        assertTrue(ex.getMessage().contains("EDGES"), "文案应指明权威是 D64 EDGES：" + ex.getMessage());
    }

    @Test
    @DisplayName("SM-3-10 SUCCEEDED 不落 AUDIT 被拒（非相邻节点上的“成功”即拒绝洗白）")
    void succeededMustLandOnAudit() {
        WorkflowStatePO row = running("k10", WorkflowNode.RETRIEVE);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(row, WorkflowRunState.SUCCEEDED,
                        WorkflowNode.RETRIEVE, key(row, WorkflowRunState.SUCCEEDED,
                                WorkflowNode.RETRIEVE), null, null, row.getVersion(),
                        T0.plusSeconds(1)));
        assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_NODE_NOT_ADJACENT"), ex.getMessage());
        assertTrue(ex.getMessage().contains("AUDIT"), ex.getMessage());
    }

    @Test
    @DisplayName("SM-3-11 WAITING_APPROVAL 只许落 EMIT／APPROVAL（闸 2）")
    void waitingApprovalNodeGate() {
        WorkflowStatePO row = running("k11", WorkflowNode.RETRIEVE);
        for (WorkflowNode bad : new WorkflowNode[]{WorkflowNode.AUTHZ, WorkflowNode.RETRIEVE,
                WorkflowNode.RISK_GATE, WorkflowNode.AUDIT}) {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> WorkflowStateMachine.apply(row, WorkflowRunState.WAITING_APPROVAL, bad,
                            key(row, WorkflowRunState.WAITING_APPROVAL, bad), null, null,
                            row.getVersion(), T0.plusSeconds(1)), "应拒节点：" + bad);
            assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_NODE_NOT_ADJACENT"),
                    ex.getMessage());
        }
        assertEquals(2, WorkflowStateRecorder.APPROVAL_WAIT_NODES.size());
    }

    @Test
    @DisplayName("SM-3-12 WAITING_INPUT 不可能发生在 AUDIT（等待补充与收口矛盾）")
    void waitingInputCannotBeAtAudit() {
        WorkflowStatePO row = running("k12", WorkflowNode.EMIT);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(row, WorkflowRunState.WAITING_INPUT,
                        WorkflowNode.AUDIT, key(row, WorkflowRunState.WAITING_INPUT,
                                WorkflowNode.AUDIT), null, null, row.getVersion(),
                        T0.plusSeconds(1)));
        assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_NODE_NOT_ADJACENT"), ex.getMessage());
    }

    @Test
    @DisplayName("SM-3-13 进入 FAILED 不带 error_code 被拒（R5；_FAILURE_BLANK）")
    void failedRequiresErrorCode() {
        WorkflowStatePO row = running("k13", WorkflowNode.RETRIEVE);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(row, WorkflowRunState.FAILED,
                        WorkflowNode.RETRIEVE, key(row, WorkflowRunState.FAILED,
                                WorkflowNode.RETRIEVE), null, "上游炸了", row.getVersion(),
                        T0.plusSeconds(1)));
        assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_FAILURE_BLANK"), ex.getMessage());
    }

    @Test
    @DisplayName("SM-3-14 版本不符与 null 入参各自给码（_VERSION_BLANK／_NULL，不混成一个信号）")
    void versionMismatchAndNullGuards() {
        WorkflowStatePO row = running("k14", WorkflowNode.RETRIEVE);
        IllegalArgumentException stale = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(row, WorkflowRunState.FAILED,
                        WorkflowNode.RETRIEVE, key(row, WorkflowRunState.FAILED,
                                WorkflowNode.RETRIEVE), WorkflowFailureCode.TOOL_TIMEOUT, "超时",
                        row.getVersion() - 1, T0.plusSeconds(1)));
        assertTrue(stale.getMessage().startsWith("WF_STATE_REJECT_VERSION_BLANK"), stale.getMessage());

        IllegalArgumentException nullRow = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(null, WorkflowRunState.RUNNING,
                        WorkflowNode.CLASSIFY, "WS-00000000000000000000000000000000", null, null,
                        0, T0));
        assertTrue(nullRow.getMessage().startsWith("WF_STATE_REJECT_NULL"), nullRow.getMessage());

        IllegalArgumentException nullTo = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(row, null, WorkflowNode.RETRIEVE,
                        key(row, WorkflowRunState.FAILED, WorkflowNode.RETRIEVE), null, null,
                        row.getVersion(), T0));
        assertTrue(nullTo.getMessage().startsWith("WF_STATE_REJECT_NULL"), nullTo.getMessage());

        IllegalArgumentException nullClock = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(row, WorkflowRunState.FAILED,
                        WorkflowNode.RETRIEVE, key(row, WorkflowRunState.FAILED,
                                WorkflowNode.RETRIEVE), WorkflowFailureCode.TOOL_TIMEOUT, null,
                        row.getVersion(), null));
        assertTrue(nullClock.getMessage().startsWith("WF_STATE_REJECT_NULL"),
                "禁隐式时钟（可重放性要求）：" + nullClock.getMessage());

        IllegalArgumentException blankKey = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(row, WorkflowRunState.FAILED,
                        WorkflowNode.RETRIEVE, "  ", WorkflowFailureCode.TOOL_TIMEOUT, null,
                        row.getVersion(), T0));
        assertTrue(blankKey.getMessage().startsWith("WF_STATE_REJECT_EVENT_BLANK"),
                blankKey.getMessage());
    }

    private static WorkflowStatePO created(String tag) {
        String run = runId(tag);
        return WorkflowStateMachine.open(run, TENANT, USER, "", "", WorkflowNode.AUTHZ, TRACE,
                WorkflowStateEventPolicy.keyOf(TENANT, run, WorkflowRunState.CREATED,
                        WorkflowRunState.CREATED, WorkflowNode.AUTHZ.code(),
                        WorkflowStateRecorder.INITIAL_STEP), T0).row();
    }

    private static WorkflowStatePO running(String tag, WorkflowNode node) {
        WorkflowStatePO c = created(tag);
        return WorkflowStateMachine.apply(c, WorkflowRunState.RUNNING, node,
                WorkflowStateRecorder.eventKeyFor(c, WorkflowRunState.RUNNING, node),
                null, null, c.getVersion(), T0.plusSeconds(1)).row();
    }

    private static WorkflowStatePO waitingInput(String tag) {
        WorkflowStatePO r = running(tag, WorkflowNode.RETRIEVE);
        return WorkflowStateMachine.apply(r, WorkflowRunState.WAITING_INPUT, WorkflowNode.RETRIEVE,
                WorkflowStateRecorder.eventKeyFor(r, WorkflowRunState.WAITING_INPUT,
                        WorkflowNode.RETRIEVE), null, null, r.getVersion(),
                T0.plusSeconds(1)).row();
    }

    private static WorkflowStatePO succeeded(String tag) {
        WorkflowStatePO r = running(tag, WorkflowNode.APPROVAL);
        return WorkflowStateMachine.apply(r, WorkflowRunState.SUCCEEDED, WorkflowNode.AUDIT,
                WorkflowStateRecorder.eventKeyFor(r, WorkflowRunState.SUCCEEDED,
                        WorkflowNode.AUDIT), null, null, r.getVersion(), T0.plusSeconds(1)).row();
    }

    private static String key(WorkflowStatePO row, WorkflowRunState to, WorkflowNode node) {
        return WorkflowStateRecorder.eventKeyFor(row, to, node);
    }

    private static String runId(String tag) {
        StringBuilder hex = new StringBuilder();
        String seed = "d65sm3" + tag;
        for (int i = 0; i < 32; i++) {
            hex.append(Character.forDigit((seed.charAt(i % seed.length()) * 17 + i * 5) & 0xF, 16));
        }
        return "WFS-" + hex;
    }
}
