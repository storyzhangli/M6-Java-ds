package com.zl.d70.workflow.failure;

import com.zl.d70.workflow.failure.FailureSource;
import com.zl.d70.workflow.failure.LoopGuard;
import com.zl.d70.workflow.failure.RecoveryDisposition;
import com.zl.d70.workflow.failure.RecoveryReason;
import com.zl.d70.workflow.model.WorkflowFailureCode;
import com.zl.d70.workflow.state.WorkflowRunState;

import java.util.Objects;

/**
 * 恢复判定结论（{@code RecoveryPolicy} 的唯一输出形制，自校验 record）。
 *
 * <p><b>为什么要自校验而不是让调用方各取所需</b>：本件同时携带「处置＋理由＋落状态」三轴，
 * 三轴之间存在硬关系（例如 {@code RETRY_REDRIVE} 只能配 {@code REDRIVE_ALLOWED}，
 * {@code BLOCKED_BY_CHAIN_BUDGET} 必须落 {@code EXPIRED} 而非 {@code FAILED}）。
 * 一旦某处拼装出错，台账就会出现「说重驱却落 FAILED」这类互相洗白的行——
 * 本仓对核心契约的一贯纪律是用封闭类型＋构造期自证把这类错误压到拼装点
 * （同 {@code WorkflowNodeContract}／{@code MainlineRequest}）。</p>
 *
 * @param chainId             链标识
 * @param runId               本次 run 标识
 * @param attemptNo           本次尝试序号（首跑＝1）
 * @param source              失败源；无失败时为 {@code null}
 * @param failureCode         末次失败码；无失败时为 {@code null}
 * @param disposition         处置（4 值封闭）
 * @param reason              判定理由（10 值封闭）
 * @param closingState        本 run 在工作流状态轴上的落点（在册 8 值之一）
 * @param redriveCap          生效的重驱上限（把判定条件与结论同表留下，便于事后复算）
 * @param chainStepUpperBound 该上限下的最坏链步数（可复算的护栏证据）
 * @author 项目迭代（失败分支、重试与终止）
 */
public record RecoveryDecision(String chainId,
                               String runId,
                               int attemptNo,
                               FailureSource source,
                               WorkflowFailureCode failureCode,
                               RecoveryDisposition disposition,
                               RecoveryReason reason,
                               WorkflowRunState closingState,
                               int redriveCap,
                               int chainStepUpperBound) {

    public RecoveryDecision {
        Objects.requireNonNull(chainId, "chainId 不可为 null");
        Objects.requireNonNull(runId, "runId 不可为 null");
        Objects.requireNonNull(disposition, "disposition 不可为 null");
        Objects.requireNonNull(reason, "reason 不可为 null");
        Objects.requireNonNull(closingState, "closingState 不可为 null");
        if (attemptNo < LoopGuard.FIRST_ATTEMPT) {
            throw new IllegalArgumentException("WF_DECISION_REJECT_ATTEMPT: attemptNo=" + attemptNo);
        }
        if (source != null && failureCode == null) {
            throw new IllegalArgumentException("WF_DECISION_SOURCE_WITHOUT_CODE: " + source
                    + " 必须挂在具体失败码上，否则台账无法与 18 枚在册码对账");
        }
        if (failureCode != null && source != FailureSource.of(failureCode)) {
            throw new IllegalArgumentException("WF_DECISION_SOURCE_MISMATCH: " + failureCode
                    + " 的在册源是 " + FailureSource.of(failureCode) + "，实传 " + source);
        }
        if (failureCode == null && reason != RecoveryReason.NO_FAILURE) {
            throw new IllegalArgumentException("WF_DECISION_NO_FAILURE_BRANCH: 无失败码时理由只能是 "
                    + RecoveryReason.NO_FAILURE + "，实=" + reason);
        }
        // 三轴硬关系：处置↔理由↔落状态
        if (disposition == RecoveryDisposition.RETRY_REDRIVE
                && (reason != RecoveryReason.REDRIVE_ALLOWED
                || closingState != WorkflowRunState.RUNNING)) {
            throw new IllegalArgumentException("WF_DECISION_REDRIVE_FORM: 重驱必须理由为放行且落 RUNNING，实="
                    + reason + "/" + closingState);
        }
        if (disposition.closesChain() && closingState == WorkflowRunState.RUNNING) {
            throw new IllegalArgumentException("WF_DECISION_CLOSED_WITH_OPEN_STATE: " + disposition
                    + " 结束整条链，不能落非终止的 RUNNING");
        }
        if (reason.blocking() && !disposition.closesChain()) {
            throw new IllegalArgumentException("WF_DECISION_BLOCKING_NOT_CLOSING: 拒绝类理由 " + reason
                    + " 必须配收口处置");
        }
        if (reason == RecoveryReason.BLOCKED_BY_CHAIN_BUDGET
                && closingState != WorkflowRunState.EXPIRED) {
            throw new IllegalArgumentException("WF_DECISION_BUDGET_STATE: 预算耗尽按 DEC-04 甲 必须落 "
                    + WorkflowRunState.EXPIRED + "，实=" + closingState);
        }
        if (disposition == RecoveryDisposition.TERMINATE
                && !(closingState == WorkflowRunState.FAILED || closingState == WorkflowRunState.EXPIRED)) {
            throw new IllegalArgumentException("WF_DECISION_TERMINATE_STATE: TERMINATE 只能落 "
                    + WorkflowRunState.FAILED + "/" + WorkflowRunState.EXPIRED + "，实=" + closingState);
        }
    }

    /** 是否放行重驱（调用方唯一该看的布尔，禁自己比枚举名）。 */
    public boolean permitsRedrive() {
        return disposition == RecoveryDisposition.RETRY_REDRIVE;
    }

    /** 是否已终止重驱尝试（含预算耗尽与上限耗尽两类，均为链级收口）。 */
    public boolean retryStopped() {
        return disposition == RecoveryDisposition.TERMINATE;
    }

    /** 台账用机器码（处置与理由拼接为单列可读值，禁含文本原文）。 */
    public String machineCode() {
        return disposition.name() + "|" + reason.name() + "|" + closingState.code();
    }

    /** 投影面：只有轴值，禁含任何业务文本。 */
    @Override
    public String toString() {
        return "RecoveryDecision{chain=" + chainId + ", run=" + runId + ", attempt=" + attemptNo
                + ", source=" + (source == null ? "" : source.name())
                + ", code=" + (failureCode == null ? "" : failureCode.name())
                + ", disposition=" + disposition.name() + ", reason=" + reason.name()
                + ", state=" + closingState.code() + ", cap=" + redriveCap
                + ", worstSteps=" + chainStepUpperBound + "}";
    }
}
