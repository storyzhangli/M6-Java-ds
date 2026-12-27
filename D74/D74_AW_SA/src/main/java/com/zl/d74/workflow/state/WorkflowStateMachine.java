package com.zl.d74.workflow.state;

import com.zl.d74.workflow.model.WorkflowFailureCode;
import com.zl.d74.workflow.model.WorkflowNode;
import com.zl.d74.workflow.state.WorkflowRunState;
import com.zl.d74.workflow.state.WorkflowStateEventPolicy;
import com.zl.d74.workflow.state.WorkflowStatePO;
import com.zl.d74.workflow.state.WorkflowStateRecorder;
import com.zl.d74.workflow.state.WorkflowStateTransitions;

import java.time.LocalDateTime;

/**
 * 纯函数状态机（任务书 §2.4；<b>零 Spring、零库访问、零隐式时钟</b>）。
 *
 * <p><b>职责边界</b>：本件只做两件事——幂等判定（DEC-06 甲）与推进派发（合法性判定委派给
 * {@link WorkflowStateTransitions}／{@link WorkflowStateRecorder}）。它<b>不</b>持有任何状态，
 * 因此同一次输入必得同一次输出，可被 SM-5 用 8 虚拟线程并发打而不需要锁；
 * 真库的并发正确性由 {@code MybatisWorkflowStateRepository} 的
 * {@code WHERE run_id = ? AND version = ?} 承担（DEC-05 甲），两层的判据是同一条，
 * 故 SM-5（内存桩）与 SM-B（真库）互为双轨证据，而非重复劳动。</p>
 *
 * <p><b>重放语义</b>（与 D64 台账的「重复 runId 不做幂等重放」刻意相反）：</p>
 * <ul>
 *   <li>台账是<b>历史</b>，重放等于伪造执行历史 → 抛 {@code DuplicateKeyException}；</li>
 *   <li>状态行是<b>当前位</b>，同一事件重投必须返回「未二次生效」，否则一次网络重试就会
 *       把 {@code step_seq} 与 {@code version} 各推进一步，R8 的「重复事件」判据即失效；</li>
 *   <li>但「同键不同载荷」（同一事件键却给出不同目标态／节点／错误码）不可静默吞掉——
 *       这是载荷篡改信号，抛 {@code WF_STATE_REJECT_EVENT_CONFLICT}
 *       （对齐 {@code APPROVAL_IDEMPOTENCY_CONFLICT} 的同键不同载荷语义，码值登记于 §16）。</li>
 * </ul>
 *
 * @author  项目迭代（工作流状态机与合法转换）
 */
public final class WorkflowStateMachine {

    /** 推进结果已生效（版本 +1）。 */
    public static final String REASON_APPLIED = "APPLIED";

    /** 同事件键同载荷，未二次生效（版本不变）。 */
    public static final String REASON_REUSED = "REUSED";

    /** 建行结果。 */
    public static final String REASON_OPENED = "OPENED";

    private WorkflowStateMachine() {
        throw new AssertionError("纯函数状态机禁实例化");
    }

    /**
     * 一次推进的结果。
     *
     * @param row              推进后的行（{@code reused} 时为入参行本身，未产生新值）
     * @param reused           是否为幂等重放（未生效）
     * @param summaryTruncated 摘要是否发生截断（留痕，禁静默）
     * @param reason           机读结论（{@link #REASON_APPLIED}/{@link #REASON_REUSED}）
     */
    public record Outcome(WorkflowStatePO row, boolean reused, boolean summaryTruncated, String reason) {

        /** 生效判定与结论码必须同真同假（SM-2/SM-4 断言此不变量，防两套口径）。 */
        public Outcome {
            if (reused != REASON_REUSED.equals(reason)) {
                throw new IllegalStateException("WF_STATE_REJECT_ILLEGAL_TRANSITION: reused 与 reason"
                        + " 不自洽（reused=" + reused + ", reason=" + reason + "）");
            }
        }
    }

    /** 建状态行（唯一入口态 {@code CREATED}）。 */
    public static Outcome open(String runId, String tenantId, String userId, String sessionId,
                              String draftId, WorkflowNode node, String traceId, String eventKey,
                              LocalDateTime now) {
        WorkflowStatePO po = WorkflowStateRecorder.initial(runId, tenantId, userId, sessionId,
                draftId, node, traceId, eventKey, now);
        return new Outcome(po, false, false, REASON_OPENED);
    }

    /** 便捷面：由当前行派生事件键与时钟后推进（{@code now} 由调用方注入，本件不取系统时钟）。 */
    public static Outcome apply(WorkflowStatePO current, WorkflowRunState to, WorkflowNode node,
                                String eventKey, WorkflowFailureCode failureCode, String errorSummary,
                                int expectedVersion, LocalDateTime now) {
        if (current == null) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NULL: 当前状态行不可为 null");
        }
        if (eventKey == null || eventKey.isBlank()) {
            throw new IllegalArgumentException("WF_STATE_REJECT_EVENT_BLANK: 推进必须携带事件键"
                    + "（幂等判定唯一入口）");
        }
        // 终态闸置于幂等判定之前：终态行拒绝<b>一切</b>写请求（含同键重放），
        // 否则「迟到的重复回执」会先撞上载荷比对，把简单不变量拆成两条判据（SM-3-7 钉死）。
        WorkflowRunState from = WorkflowRunState.of(current.getState());
        if (from.terminal()) {
            throw new IllegalArgumentException("WF_STATE_REJECT_TERMINAL_OUTGOING: 当前行已处于终态 "
                    + from + "，任何事件（含同键重放）一律拒绝（run="
                    + WorkflowStateEventPolicy.redact(current.getRunId()) + "）");
        }
        if (eventKey.equals(current.getLastEventKey())) {
            return replay(current, to, node, failureCode, errorSummary);
        }
        boolean truncated = WorkflowStateRecorder.summaryTruncated(errorSummary);
        WorkflowStatePO next = WorkflowStateRecorder.advance(current, to, node, eventKey,
                failureCode, errorSummary, expectedVersion, now);
        return new Outcome(next, false, truncated, REASON_APPLIED);
    }

    /**
     * 重放判定（私有）：同键同载荷 → 无副作用返回原行；同键不同载荷 → 抛冲突。
     *
     * <p>「同载荷」的判据取<b>已落库的当前行</b>而不是「本次请求构造出的新行」——因为重放
     * 的定义是「这个事件已经把行推成了现在这样」。</p>
     */
    private static Outcome replay(WorkflowStatePO current, WorkflowRunState to, WorkflowNode node,
                                  WorkflowFailureCode failureCode, String errorSummary) {
        String code = failureCode == null ? WorkflowStateRecorder.NO_FAILURE : failureCode.code();
        String summary = errorSummary == null ? "" : errorSummary.strip();
        boolean samePayload = current.getState().equals(to.code())
                && current.getCurrentNode().equals(node == null ? "" : node.code())
                && current.getErrorCode().equals(code)
                && (summary.isEmpty() || current.getErrorSummary().equals(summary));
        if (!samePayload) {
            throw new IllegalStateException("WF_STATE_REJECT_EVENT_CONFLICT: 同事件键不同载荷"
                    + "（run=" + WorkflowStateEventPolicy.redact(current.getRunId())
                    + "，键已落库态=" + current.getState() + "/" + current.getCurrentNode()
                    + "，本次请求=" + to.code() + "/" + (node == null ? "null" : node.code()) + "）");
        }
        return new Outcome(current, true, false, REASON_REUSED);
    }

    /**
     * 合法路径推演（SM-2 主轨与交付物②共用）：从给定的状态／节点序列逐步推进，任一步非法即抛。
     *
     * @param runId／tenantId／userId／traceId 身份与关联轴
     * @param nodes                            节点序列（首节点为建行节点）
     * @param states                           与 {@code nodes} 同序的目标状态（首元素必须为 CREATED）
     * @param start                            建行时刻
     * @return 末态行
     */
    public static WorkflowStatePO drive(String runId, String tenantId, String userId, String traceId,
                                        WorkflowNode[] nodes, WorkflowRunState[] states,
                                        LocalDateTime start) {
        if (nodes == null || states == null || nodes.length != states.length || nodes.length == 0) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NULL: 节点序列与状态序列必须同长非空");
        }
        if (states[0] != WorkflowRunState.CREATED) {
            throw new IllegalArgumentException("WF_STATE_REJECT_ILLEGAL_TRANSITION: 推演首元素必须为"
                    + " CREATED（实=" + states[0] + "）");
        }
        String key = WorkflowStateEventPolicy.keyOf(tenantId, runId, WorkflowRunState.CREATED,
                WorkflowRunState.CREATED, nodes[0].code(), WorkflowStateRecorder.INITIAL_STEP);
        WorkflowStatePO row = open(runId, tenantId, userId, "", "", nodes[0], traceId, key, start)
                .row();
        LocalDateTime clock = start;
        for (int i = 1; i < states.length; i++) {
            clock = clock.plusSeconds(1);
            WorkflowRunState from = WorkflowRunState.of(row.getState());
            String nextKey = WorkflowStateEventPolicy.keyOf(tenantId, runId, from, states[i],
                    nodes[i].code(), row.getStepSeq() + 1);
            WorkflowFailureCode code = states[i] == WorkflowRunState.FAILED
                    ? WorkflowFailureCode.TOOL_UPSTREAM_ERROR : null;
            row = apply(row, states[i], nodes[i], nextKey, code,
                    states[i] == WorkflowRunState.FAILED ? "探针注入的上游异常" : null,
                    row.getVersion(), clock).row();
        }
        return row;
    }
}
