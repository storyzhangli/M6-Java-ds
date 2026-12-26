package com.zl.d73.workflow.resume;

import com.zl.d73.workflow.approval.ApprovalSuspensionService;
import com.zl.d73.workflow.resume.ApprovalResumeOutbox;
import com.zl.d73.workflow.resume.ResumeDispatcher;
import com.zl.d73.workflow.resume.ResumeFailureKind;
import com.zl.d73.workflow.resume.ResumeTaskPolicy;

/**
 * 恢复作业的执行口（把「关联状态轴写＋主链续跑」从审批编排里剥出来的可重试接缝）。
 *
 * <p><b>为什么要有这一层</b>：P1-02 要求恢复可重试，而 R1 的 {@code applyApproval} 把
 * 「裁决判定→关联轴写→续链」串成一段顺序代码，重试只能重跑整段——包括<b>已经生效的审批</b>。
 * 剥出本口之后：审批提交＝一次性事实（不再重执行），恢复＝可反复投递的作业，
 * 二者的一致性边界由 {@link ApprovalResumeOutbox}（同事务）与
 * {@link ResumeDispatcher}（认领／推进）分别承担。</p>
 *
 * <p><b>失败约定（P1-03）</b>：本口<b>不吞</b>异常。续链空产出与抛错一律包成
 * {@link ResumeExecutionException}（带封闭分类与安全码）向上抛，由派发器决定
 * 重试还是转人工；关联轴 CAS 判负则原样抛 {@code IllegalStateException}
 * （在册 {@code AP_FLOW_RESUME_CAS_LOST}），派发器按状态冲突收口。</p>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
@FunctionalInterface
public interface ResumeExecution {

    /**
     * 执行一次恢复。
     *
     * @param job 恢复作业（可由任务行重建）
     * @return 执行结果（零失败时才返回；失败按上文约定抛出）
     */
    ResumeRunResult run(ResumeJob job);

    /** 空执行口（缺装配时的显式降级；调用方必须能在任务上读到 FAILED，不得静默当成功）。 */
    static ResumeExecution noop() {
        return job -> new ResumeRunResult(0, "", false);
    }

    /**
     * 一次恢复的执行结果。
     *
     * @param stateAxisWrites   关联状态轴生效推进次数（建行不计，取值 0／1／2）
     * @param continuationRunId 续链产出的执行标识（空串＝未产出）
     * @param idempotentReplay  关联行已存在（同键重放），本次零二次写
     * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
     */
    record ResumeRunResult(int stateAxisWrites, String continuationRunId, boolean idempotentReplay) {

        /** 轴位数（结构测试现算对账）。 */
        public static final int AXIS_WIDTH = 3;

        /** 关联轴推进上限（与 R1 {@code ApprovalResumeOutcome.MAX_AXIS_WRITES} 同口径）。 */
        public static final int MAX_AXIS_WRITES = 2;

        public ResumeRunResult {
            if (stateAxisWrites < 0 || stateAxisWrites > MAX_AXIS_WRITES) {
                throw new IllegalArgumentException("RS_REJECT_WRITES_RANGE: 关联轴推进次数应属 0.."
                        + MAX_AXIS_WRITES + "（实测=" + stateAxisWrites + "）");
            }
            continuationRunId = continuationRunId == null ? "" : continuationRunId;
            if (idempotentReplay && stateAxisWrites > 0) {
                throw new IllegalArgumentException("RS_REJECT_REPLAY_WROTE: 幂等重放臂不得计第二笔推进"
                        + "（writes=" + stateAxisWrites + "）");
            }
            if (!idempotentReplay && stateAxisWrites == MAX_AXIS_WRITES && continuationRunId.isEmpty()) {
                throw new IllegalArgumentException("RS_REJECT_RESULT_FORM: 轴已推进却无续链标识，"
                        + "该形态应在执行口内包成 BLANK_CONTINUATION 抛出，不该成为成功结果");
            }
        }

        /** 是否真正续跑了主链。 */
        public boolean resumed() {
            return !continuationRunId.isEmpty();
        }

        /** 机读串（零原文）。 */
        public String machineCode() {
            return "RS-RES|writes=" + stateAxisWrites
                    + "|replay=" + idempotentReplay
                    + "|continuation=" + (continuationRunId.isEmpty() ? "-" : continuationRunId);
        }
    }

    /**
     * 执行失败（携带封闭分类与安全码，供派发器一次决定重试或转人工）。
     *
     * <p>{@code cause} 保留原始异常供日志与根因定位，但<b>不外显堆栈文本</b>——
     * 落任务表的只有 {@link #safeCode()}／{@link #safeSummary()}（P1-03 第 4 条）。</p>
     *
     * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
     */
    final class ResumeExecutionException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final ResumeFailureKind kind;
        private final String safeCode;
        private final String safeSummary;
        private final int axisWrites;

        public ResumeExecutionException(ResumeFailureKind kind, String safeCode, String safeSummary,
                                        Throwable cause, int axisWrites) {
            super(safeCode, cause);
            this.kind = kind == null ? ResumeFailureKind.BUSINESS_REJECT : kind;
            this.safeCode = safeCode == null ? ResumeTaskPolicy.codeOf(cause) : safeCode;
            this.safeSummary = safeSummary == null ? ResumeTaskPolicy.summaryOf(this.kind, cause)
                    : safeSummary;
            if (axisWrites < 0 || axisWrites > ResumeRunResult.MAX_AXIS_WRITES) {
                throw new IllegalArgumentException("RS_REJECT_WRITES_RANGE: 异常携带的轴写次数应属 0.."
                        + ResumeRunResult.MAX_AXIS_WRITES + "（实测=" + axisWrites + "）");
            }
            this.axisWrites = axisWrites;
        }

        /** 失败时已完成的关联轴推进次数（如实携带，便于「失败不回滚已写事实」的可观测性）。 */
        public int axisWrites() {
            return axisWrites;
        }

        public ResumeFailureKind kind() {
            return kind;
        }

        public String safeCode() {
            return safeCode;
        }

        public String safeSummary() {
            return safeSummary;
        }

        /** 空产出（R1 只有 WARN 沉默的那一形，本代升级为可持久化的失败事实）。 */
        public static ResumeExecutionException blankContinuation(int axisWrites) {
            return new ResumeExecutionException(ResumeFailureKind.BLANK_CONTINUATION,
                    "AP_FLOW_RESUME_NOT_CONTINUED",
                    ResumeTaskPolicy.summaryOf(ResumeFailureKind.BLANK_CONTINUATION, null), null,
                    axisWrites);
        }

        /** 由续链抛出的原始异常包装（分类与码全部由策略现算，禁调用方自填）。 */
        public static ResumeExecutionException of(Throwable failure, int axisWrites) {
            ResumeFailureKind kind = ResumeTaskPolicy.kindOf(failure);
            return new ResumeExecutionException(kind, ResumeTaskPolicy.codeOf(failure),
                    ResumeTaskPolicy.summaryOf(kind, failure), failure, axisWrites);
        }

        /** 与 {@code ApprovalSuspensionService} 的常量对齐（防两处空串口径漂移）。 */
        public boolean noContinuationProduced() {
            return safeCode.equals("AP_FLOW_RESUME_NOT_CONTINUED")
                    && ApprovalSuspensionService.NO_CONTINUATION.isEmpty();
        }
    }
}
