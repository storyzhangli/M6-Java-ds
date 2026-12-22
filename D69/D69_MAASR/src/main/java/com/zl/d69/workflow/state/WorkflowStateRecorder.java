package com.zl.d69.workflow.state;

import com.zl.d69.workflow.WorkflowDefinition;
import com.zl.d69.workflow.model.WorkflowFailureCode;
import com.zl.d69.workflow.model.WorkflowNode;
import com.zl.d69.workflow.state.WorkflowRunState;
import com.zl.d69.workflow.state.WorkflowStateEventPolicy;
import com.zl.d69.workflow.state.WorkflowStatePO;
import com.zl.d69.workflow.state.WorkflowStateTransitions;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * 状态行组装与入参校验件（任务书 §2.4；零库访问、零判据复制——迁移合法性唯一权威是
 * {@link WorkflowStateTransitions}，节点相邻性唯一权威是 D64 的 {@link WorkflowDefinition}）。
 *
 * <p><b>为什么映射与校验单独一件</b>：同 D64 {@code WorkflowRunRecorder} 的理由——写库合法性
 * 必须与判定同源。若在 Repository 里就地拼 {@code step_seq}/{@code version}，就会出现第二套
 * 推进口径，SM-4/SM-5 的断言将无法指明「谁拒的」。</p>
 *
 * <p><b>拒绝态清单（机读前缀 {@code WF_STATE_REJECT_*}，逐条落测 SM-3/SM-4/SM-6）</b>：</p>
 * <ol>
 *   <li>{@code _NULL}：必需入参为 null（含状态／节点／时间）；</li>
 *   <li>{@code _TERMINAL_OUTGOING}：从终态出发推进（表内终态出边恒空）；</li>
 *   <li>{@code _ILLEGAL_TRANSITION}：迁移不在表内（含 {@code CREATED→SUCCEEDED}）；</li>
 *   <li>{@code _STEP_BACKWARD}：显式步序 ≤ 当前步序（重放必须走幂等键，不是回退）；</li>
 *   <li>{@code _NODE_NOT_ADJACENT}：节点违反本代节点闸（见下方三闸）；</li>
 *   <li>{@code _EVENT_BLANK}：事件键缺失或形态非法；</li>
 *   <li>{@code _EVENT_OVERFLOW}：标识类列宽越界（键／runId／身份，越界即拒禁截断）；</li>
 *   <li>{@code _VERSION_BLANK}：显式版本为负或与当前版本不匹配；</li>
 *   <li>{@code _IDENTITY_BLANK}：租户／用户／traceId 任一为空（禁匿名状态行）；</li>
 *   <li>{@code _SUMMARY_SENSITIVE}：摘要含凭据字面／裸摘要／Prompt 标记（DEC-08）；</li>
 *   <li>{@code _SUMMARY_OVERFLOW}：严格面下摘要超 512（宽松面截断留痕，二者语义不同）；</li>
 *   <li>{@code _SESSION_FORM}：sessionId 非法（超宽或写 {@code NA}/{@code 无} 占位）；</li>
 *   <li>{@code _DRAFT_FORM}：draftId 非空且形态不符；</li>
 *   <li>{@code _FAILURE_BLANK}：进入 {@code FAILED} 却不带 {@code error_code}（R5，§16 新增码）。</li>
 * </ol>
 *
 * <p><b>节点三闸</b>（DEC-04 甲 的「双列互检」落点，把状态轴钉回 D64 图面，防「状态说在审批、
 * 节点说在检索」）：</p>
 * <ol>
 *   <li>{@code SUCCEEDED} 必须落在 {@code AUDIT}——I2「审计必须落账」的库面版本；</li>
 *   <li>{@code WAITING_APPROVAL} 必须落在 {@code EMIT} 或 {@code APPROVAL}；</li>
 *   <li>{@code RUNNING → RUNNING} 自环必须沿 {@link WorkflowDefinition#successors} 前进
 *       （DEC-09 甲：自环合法，但「同节点原地自增步序」不是推进，是伪造进度）。</li>
 * </ol>
 *
 * @author  项目迭代（工作流状态机与合法转换）
 */
public final class WorkflowStateRecorder {

    /** 无失败时的库面表示（空串，非 {@code NA}）——对齐 D64 {@code NO_FAILURE} 纪律。 */
    public static final String NO_FAILURE = "";

    /** 建行的初始终态版本位（{@code version} 恒从 0 起，DEC-05 甲）。 */
    public static final int INITIAL_VERSION = 0;

    /** 建行步序（{@code step_seq >= 1}，DDL 注释同值）。 */
    public static final int INITIAL_STEP = 1;

    /** {@code WAITING_APPROVAL} 允许落在的节点集（闸 2）。 */
    public static final Set<WorkflowNode> APPROVAL_WAIT_NODES =
            Collections.unmodifiableSet(EnumSet.of(WorkflowNode.EMIT, WorkflowNode.APPROVAL));

    private WorkflowStateRecorder() {
    }

    /**
     * 建状态行（唯一允许产生 {@link WorkflowRunState#CREATED} 的入口）。
     *
     * <p>刻意不提供「直接从 {@code RUNNING} 建线」的重载：跳过 {@code CREATED} 等于伪造
     * 「建行即在建」的历史，SM-3 有反向断言。</p>
     */
    public static WorkflowStatePO initial(String runId, String tenantId, String userId,
                                          String sessionId, String draftId, WorkflowNode node,
                                          String traceId, String eventKey, LocalDateTime now) {
        WorkflowStateEventPolicy.requireValidRunId(runId);
        requireNonBlank(tenantId, "tenantId");
        requireNonBlank(userId, "userId");
        requireNonBlank(traceId, "traceId");
        WorkflowStateEventPolicy.requireValidSessionId(sessionId);
        WorkflowStateEventPolicy.requireValidDraftId(draftId);
        if (node == null) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NULL: 建行的 current_node 不可为 null");
        }
        WorkflowStateEventPolicy.requireValidKey(eventKey);
        if (now == null) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NULL: 建行时刻不可为 null（禁隐式时钟）");
        }
        if (node == WorkflowNode.AUDIT) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NODE_NOT_ADJACENT: 建行即收口"
                    + "等于伪造执行历史，AUDIT 只能由 SUCCEEDED 迁入时落到");
        }

        WorkflowStatePO po = new WorkflowStatePO();
        po.setRunId(runId);
        po.setTenantId(tenantId);
        po.setUserId(userId);
        po.setSessionId(sessionId == null ? "" : sessionId);
        po.setDraftId(draftId == null ? "" : draftId);
        po.setState(WorkflowRunState.CREATED.code());
        po.setCurrentNode(node.code());
        po.setStepSeq(INITIAL_STEP);
        po.setVersion(INITIAL_VERSION);
        po.setLastEventKey(eventKey);
        po.setErrorCode(NO_FAILURE);
        po.setErrorSummary(NO_FAILURE);
        po.setTraceId(traceId);
        po.setStartedAt(now);
        po.setUpdatedAt(now);
        return po;
    }

    /**
     * 推进（宽松面）：摘要超 512 时截断留痕，由 {@link #summaryTruncated} 判定。
     *
     * @param expectedVersion 调用方看到的当前版本；不等于 {@code current.version} 即拒
     *                        （DEC-05 甲：判定在应用层先做一道，库层再靠 {@code WHERE version=?}）
     */
    public static WorkflowStatePO advance(WorkflowStatePO current, WorkflowRunState to,
                                          WorkflowNode node, String eventKey,
                                          WorkflowFailureCode failureCode, String errorSummary,
                                          int expectedVersion, LocalDateTime now) {
        return advanceInternal(current, to, node, eventKey, failureCode, errorSummary,
                expectedVersion, now, false);
    }

    /** 推进（严格面）：摘要超 {@code 512} 直接抛 {@code _SUMMARY_OVERFLOW}，禁静默丢字。 */
    public static WorkflowStatePO advanceStrict(WorkflowStatePO current, WorkflowRunState to,
                                                WorkflowNode node, String eventKey,
                                                WorkflowFailureCode failureCode, String errorSummary,
                                                int expectedVersion, LocalDateTime now) {
        return advanceInternal(current, to, node, eventKey, failureCode, errorSummary,
                expectedVersion, now, true);
    }

    private static WorkflowStatePO advanceInternal(WorkflowStatePO current, WorkflowRunState to,
                                                   WorkflowNode node, String eventKey,
                                                   WorkflowFailureCode failureCode, String errorSummary,
                                                   int expectedVersion, LocalDateTime now,
                                                   boolean strictSummary) {
        if (current == null || to == null) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NULL: 当前行与目标状态均不可为 null");
        }
        if (now == null) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NULL: 推进时刻不可为 null（禁隐式时钟）");
        }
        WorkflowRunState from = WorkflowRunState.of(current.getState());
        if (expectedVersion < 0 || expectedVersion != current.getVersion()) {
            throw new IllegalArgumentException("WF_STATE_REJECT_VERSION_BLANK: 期望版本与当前行不一致"
                    + "（期望=" + expectedVersion + "，实=" + current.getVersion() + "）");
        }
        WorkflowStateTransitions.assertLegal(from, to);
        WorkflowStateEventPolicy.requireValidKey(eventKey);
        int stepSeq = requireStepForward(current, from, to);

        if (node == null) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NULL: 推进后的 current_node 不可为 null");
        }
        requireNodeGate(from, to, node, current.getCurrentNode());

        String code = failureCode == null ? NO_FAILURE : failureCode.code();
        if (code.length() > WorkflowStateEventPolicy.ERROR_CODE_MAX_LENGTH) {
            throw new IllegalArgumentException("WF_STATE_REJECT_EVENT_OVERFLOW: error_code 超列宽 "
                    + WorkflowStateEventPolicy.ERROR_CODE_MAX_LENGTH + "（实测=" + code.length() + "）");
        }
        if (to == WorkflowRunState.FAILED && failureCode == null) {
            throw new IllegalArgumentException("WF_STATE_REJECT_FAILURE_BLANK: 进入 FAILED 必须携带"
                    + " error_code（R5；run=" + WorkflowStateEventPolicy.redact(current.getRunId()) + "）");
        }
        if (strictSummary && WorkflowStateEventPolicy.truncated(errorSummary)) {
            throw new IllegalArgumentException("WF_STATE_REJECT_SUMMARY_OVERFLOW: 严格面下摘要超 "
                    + WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH + "（实测="
                    + (errorSummary == null ? 0 : errorSummary.strip().length()) + "）");
        }
        String summary = WorkflowStateEventPolicy.sanitizeSummary(errorSummary);

        WorkflowStatePO next = new WorkflowStatePO();
        next.setId(current.getId());
        next.setRunId(current.getRunId());
        next.setTenantId(current.getTenantId());
        next.setUserId(current.getUserId());
        next.setSessionId(current.getSessionId());
        next.setDraftId(current.getDraftId());
        next.setState(to.code());
        next.setCurrentNode(node.code());
        next.setStepSeq(stepSeq);
        next.setVersion(expectedVersion + 1);
        next.setLastEventKey(eventKey);
        next.setErrorCode(code);
        next.setErrorSummary(summary);
        next.setTraceId(current.getTraceId());
        next.setStartedAt(current.getStartedAt());
        next.setUpdatedAt(now);
        return next;
    }

    /** 步序闸：非重放推进必须严格 ＋1（{@code CREATED→RUNNING} 自 1 起即 2）。 */
    private static int requireStepForward(WorkflowStatePO current, WorkflowRunState from,
                                          WorkflowRunState to) {
        Integer step = current.getStepSeq();
        if (step == null || step < INITIAL_STEP) {
            throw new IllegalArgumentException("WF_STATE_REJECT_STEP_BACKWARD: 当前行步序非法（实测="
                    + step + "），下限 " + INITIAL_STEP);
        }
        if (from == WorkflowRunState.CREATED && to == WorkflowRunState.CREATED) {
            throw new IllegalArgumentException("WF_STATE_REJECT_ILLEGAL_TRANSITION: CREATED 不自环");
        }
        return step + 1;
    }

    /** 节点三闸（见类注释）。 */
    private static void requireNodeGate(WorkflowRunState from, WorkflowRunState to,
                                        WorkflowNode node, String currentNodeRaw) {
        if (to == WorkflowRunState.SUCCEEDED) {
            if (node != WorkflowNode.AUDIT) {
                throw new IllegalArgumentException("WF_STATE_REJECT_NODE_NOT_ADJACENT: SUCCEEDED 必须落在"
                        + " AUDIT（I2 审计收口），实=" + node);
            }
            WorkflowNode previous = WorkflowNode.valueOf(currentNodeRaw);
            if (!WorkflowDefinition.successors(previous).contains(WorkflowNode.AUDIT)) {
                throw new IllegalArgumentException("WF_STATE_REJECT_NODE_NOT_ADJACENT: 收口必须沿 D64"
                        + " EDGES 进入 AUDIT（" + previous + " 的后继="
                        + WorkflowDefinition.successors(previous) + "）");
            }
        }
        if (to == WorkflowRunState.WAITING_APPROVAL && !APPROVAL_WAIT_NODES.contains(node)) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NODE_NOT_ADJACENT: WAITING_APPROVAL"
                    + " 只允许落在 " + APPROVAL_WAIT_NODES + "，实=" + node);
        }
        if (to == WorkflowRunState.WAITING_INPUT && node == WorkflowNode.AUDIT) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NODE_NOT_ADJACENT: 等待用户补充不可能"
                    + "发生在审计收口节点");
        }
        if (from == WorkflowRunState.RUNNING && to == WorkflowRunState.RUNNING) {
            WorkflowNode previous = WorkflowNode.valueOf(currentNodeRaw);
            if (!WorkflowDefinition.successors(previous).contains(node)) {
                throw new IllegalArgumentException("WF_STATE_REJECT_NODE_NOT_ADJACENT: RUNNING 自环必须"
                        + "沿 D64 EDGES 前进（" + previous + " 的后继="
                        + WorkflowDefinition.successors(previous) + "，实=" + node + "）");
            }
        }
    }

    /** 便捷面：由当前行派生下一个合法事件键（SM-2/SM-B 与调用方共用同一取键口径）。 */
    public static String eventKeyFor(WorkflowStatePO current, WorkflowRunState to, WorkflowNode node) {
        return WorkflowStateEventPolicy.keyOf(current.getTenantId(), current.getRunId(),
                WorkflowRunState.of(current.getState()), to, node.code(),
                current.getStepSeq() + 1);
    }

    /** 摘要是否会被截断（宽松面留痕判据，供调用方决定是否改走严格面）。 */
    public static boolean summaryTruncated(String raw) {
        return WorkflowStateEventPolicy.truncated(raw);
    }

    private static void requireNonBlank(String value, String axisName) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("WF_STATE_REJECT_IDENTITY_BLANK: " + axisName + " 不可为空");
        }
        if (value.length() > WorkflowStateEventPolicy.ID_MAX_LENGTH) {
            throw new IllegalArgumentException("WF_STATE_REJECT_EVENT_OVERFLOW: " + axisName
                    + " 超列宽 " + WorkflowStateEventPolicy.ID_MAX_LENGTH + "（实测=" + value.length() + "）");
        }
        if (value.contains(WorkflowStateEventPolicy.AXIS_SEPARATOR)) {
            throw new IllegalArgumentException("WF_STATE_REJECT_IDENTITY_BLANK: " + axisName
                    + " 禁含分隔符 '|'（会造成键轴歧义）");
        }
    }
}
