package com.zl.d71.workflow.resume;

import com.zl.d71.workflow.approval.ApprovalSuspensionService;
import com.zl.d71.workflow.mainline.MainlineClock;
import com.zl.d71.workflow.model.WorkflowNode;
import com.zl.d71.workflow.resume.ResumeDispatcher;
import com.zl.d71.workflow.resume.ResumeExecution;
import com.zl.d71.workflow.resume.ResumeJob;
import com.zl.d71.workflow.state.WorkflowRunState;
import com.zl.d71.workflow.state.WorkflowStateMachine;
import com.zl.d71.workflow.state.WorkflowStateEventPolicy;
import com.zl.d71.workflow.state.WorkflowStatePO;
import com.zl.d71.workflow.state.WorkflowStateRecorder;
import com.zl.d71.workflow.state.WorkflowStateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 关联状态轴执行器（把 R1 的「三段轴写＋续链」搬进可重试作业，<b>零复制状态机</b>）。
 *
 * <p><b>本件仍然不自建任何写通路</b>：三段推进逐笔经 {@code WorkflowStateMachine.open／apply}
 * ＋ {@code WorkflowStateRecorder} 的迁移／步序／节点三闸＋ {@code advanceCas}，
 * 与 R1 完全同形——R2 改的是<b>调用它的位置与时机</b>（从审批同段顺序代码，改为
 * 认领后可反复投递的作业），不改它怎么写状态轴（§二.4／§二.5 约束）。</p>
 *
 * <p><b>撞唯一键不等于重放（R2 的关键修正）</b>：关联行撞 {@code uk_two_workflow_state_run}
 * 时本件先<b>读回那一行</b>再分流——已在终态才按 {@code writes=0、idempotentReplay=true}
 * 收口（且批准臂<b>仍继续补跑续链</b>，对应「执行成功但消费端未确认」）；
 * 停在 {@code CREATED}／{@code RUNNING} 的半开行则按在册闸<b>续写剩余推进</b>（2 笔／1 笔），
 * 因为 R1 一律当重放会把中断留下的半开轴永久锁死；
 * 冲突却读不到行（并发事务未提交）按可重试的瞬时失败抛出，不终止任务。</p>
 *
 * <p><b>收口态两形</b>：批准放行＝{@code SUCCEEDED@AUDIT}（在册边「WAITING_APPROVAL→SUCCEEDED」
 * ＋ recorder 的 {@code SUCCEEDED⇒AUDIT} 闸）；驳回结束＝{@code CANCELLED@APPROVAL}
 * 且<b>不</b>调续链（R1 的「结束不等于继续」口径原样保留）。其余收口态本件一律拒，
 * 因为 {@code FAILED} 需要失败码而本代两臂都不产生失败事实。</p>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
public final class AssociationAxisExecutor implements ResumeExecution {

    private static final Logger LOG = LoggerFactory.getLogger(AssociationAxisExecutor.class);

    private final WorkflowStateRepository stateRepository;
    private final MainlineClock clock;
    private final ApprovalSuspensionService.ApprovalContinuation continuation;

    public AssociationAxisExecutor(WorkflowStateRepository stateRepository, MainlineClock clock,
                                   ApprovalSuspensionService.ApprovalContinuation continuation) {
        if (stateRepository == null || clock == null || continuation == null) {
            throw new IllegalArgumentException("RS_REJECT_NULL: 状态仓储、时钟与续链口三者不可为 null"
                    + "（时钟与续链口须显式注入，禁在方法内自取系统时间）");
        }
        this.stateRepository = stateRepository;
        this.clock = clock;
        this.continuation = continuation;
    }

    /**
     * 批准放行臂的执行体：关联轴收口到 {@code SUCCEEDED@AUDIT} ＋ 续链一次。
     *
     * <p>续链空产出与抛错一律包成 {@link ResumeExecutionException} 向上抛（携带领取前已完成的
     * 轴写次数），由 {@link ResumeDispatcher} 决定重试还是转人工——本件<b>不吞</b>异常，
     * 也不在失败时回滚已写的状态轴（那是 D65 的当前位事实，回滚等于伪造执行历史）。</p>
     */
    @Override
    public ResumeRunResult run(ResumeJob job) {
        if (job == null) {
            throw new IllegalArgumentException("RS_REJECT_NULL: 恢复作业不可为 null");
        }
        LocalDateTime now = clock.now();
        AxisWriteResult axis;
        try {
            axis = writeAxis(job, WorkflowRunState.SUCCEEDED, WorkflowNode.AUDIT, now);
        } catch (DuplicateKeyException exists) {
            // 上一次尝试已建起关联行（可能只推到一半）。R1 在此直接按重放返回，
            // 于是「进程在执行中退出」会留下永不收口的 RUNNING 行；R2 改为续写未完成轴。
            axis = resumeAxis(job, WorkflowRunState.SUCCEEDED, WorkflowNode.AUDIT, now);
        }
        String produced;
        try {
            produced = continuation.continueAfterApproval(job.tenantId(), job.operatorUserId(),
                    job.draftId(), job.sessionId(), job.resumeRunId(), job.traceId());
        } catch (RuntimeException failure) {
            throw ResumeExecutionException.of(failure, axis.stateAxisWrites());
        }
        if (produced == null || produced.isBlank()) {
            // R1 在此只留一条 WARN 便沉默返回；本代改为抛出，使「批准了却什么都没继续」成为可持久化事实。
            throw ResumeExecutionException.blankContinuation(axis.stateAxisWrites());
        }
        return new ResumeRunResult(axis.stateAxisWrites(), produced, axis.idempotentReplay());
    }

    /**
     * 驳回臂的执行体：关联轴收口到 {@code CANCELLED@APPROVAL}，<b>零续链调用</b>。
     *
     * <p>驳回不建恢复任务（没有要恢复的东西），因此它不走 {@link ResumeDispatcher}，
     * 由服务侧就地调用本方法——但轴写仍与批准臂共用同一段在册闸代码，禁两套写法。</p>
     */
    public AxisWriteResult runClosing(ResumeJob job) {
        if (job == null) {
            throw new IllegalArgumentException("RS_REJECT_NULL: 收口作业不可为 null");
        }
        LocalDateTime now = clock.now();
        try {
            return writeAxis(job, WorkflowRunState.CANCELLED,
                    ApprovalSuspensionService.ASSOCIATION_NODE, now);
        } catch (DuplicateKeyException exists) {
            LOG.info("驳回关联行已存在，按在册闸续写收口：resume={}", job.resumeRunId());
            return resumeAxis(job, WorkflowRunState.CANCELLED,
                    ApprovalSuspensionService.ASSOCIATION_NODE, now);
        }
    }

    /**
     * 关联状态轴三段写：{@code CREATED@APPROVAL}（带真实 draftId）→ {@code RUNNING@APPROVAL}
     * → 收口态。返回生效推进次数（建行不计、重放不计），供「重复批准不涨」断言。
     */
    private AxisWriteResult writeAxis(ResumeJob job, WorkflowRunState closing, WorkflowNode closingNode,
                                      LocalDateTime now) {
        if (closing != WorkflowRunState.SUCCEEDED && closing != WorkflowRunState.CANCELLED) {
            throw new IllegalArgumentException("RS_REJECT_CLOSING_STATE: 本件只支持 SUCCEEDED／CANCELLED"
                    + " 两种收口（实测=" + closing.name() + "），FAILED 需失败码而本代两臂无失败事实");
        }
        String key0 = WorkflowStateEventPolicy.keyOf(job.tenantId(), job.resumeRunId(),
                WorkflowRunState.CREATED, WorkflowRunState.CREATED,
                ApprovalSuspensionService.ASSOCIATION_NODE.code(), WorkflowStateRecorder.INITIAL_STEP);
        WorkflowStatePO row = WorkflowStateMachine.open(job.resumeRunId(), job.tenantId(),
                job.operatorUserId(), job.sessionId(), job.draftId(),
                ApprovalSuspensionService.ASSOCIATION_NODE, job.traceId(), key0, now).row();
        stateRepository.insert(row);
        WorkflowStatePO step1 = WorkflowStateMachine.apply(row, WorkflowRunState.RUNNING,
                ApprovalSuspensionService.ASSOCIATION_NODE, WorkflowStateEventPolicy.keyOf(
                        job.tenantId(), job.resumeRunId(), WorkflowRunState.CREATED,
                        WorkflowRunState.RUNNING, ApprovalSuspensionService.ASSOCIATION_NODE.code(),
                        row.getStepSeq() + 1), null, null, row.getVersion(), now).row();
        if (!stateRepository.advanceCas(step1, row.getVersion())) {
            throw new IllegalStateException("AP_FLOW_RESUME_CAS_LOST: 关联行首次推进 CAS 判负");
        }
        WorkflowStatePO step2 = WorkflowStateMachine.apply(step1, closing, closingNode,
                WorkflowStateEventPolicy.keyOf(job.tenantId(), job.resumeRunId(),
                        WorkflowRunState.RUNNING, closing, closingNode.code(),
                        step1.getStepSeq() + 1), null, null, step1.getVersion(), now).row();
        if (!stateRepository.advanceCas(step2, step1.getVersion())) {
            throw new IllegalStateException("AP_FLOW_RESUME_CAS_LOST: 关联行收口 CAS 判负");
        }
        return new AxisWriteResult(2, false);
    }

    /**
     * 撞 {@code uk_two_workflow_state_run} 后的续写臂（R2 新增，P1-02 重点场景
     * 「任务执行中进程退出」的真实解）。
     *
     * <p><b>为什么不能像 R1 那样一律按重放返回</b>：唯一键冲突只说明<b>行存在</b>，
     * 不说明<b>行已收口</b>。上一次尝试可能刚建完行就退出（停在 {@code CREATED}），
     * 也可能推了一段就退出（停在 {@code RUNNING}）。R1 把这两种都当重放，
     * 结果是关联行永远停在半开位——恢复承诺事实上没有完成，却对外报「幂等收口」。</p>
     *
     * <p><b>三形分流</b>：</p>
     * <ol>
     *   <li>读到终态行（{@code SUCCEEDED}/{@code CANCELLED}）＝真重放 →
     *       {@code writes=0, idempotentReplay=true}，但调用方<b>仍继续补跑续链</b>
     *       （对应「执行成功但消费端未确认成功」）；</li>
     *   <li>读到 {@code CREATED}＝连第一段推进都没落 → 补 {@code RUNNING} 再补收口（2 笔）；</li>
     *   <li>读到 {@code RUNNING}＝只欠收口 → 补收口（1 笔）。</li>
     * </ol>
     *
     * <p>读不到行（并发事务尚未提交却已占住唯一键的窗口）按<b>瞬时冲突</b>抛出：
     * 它不是状态冲突，终止会让一次纯粹的时间交错吃掉整个恢复承诺。</p>
     */
    private AxisWriteResult resumeAxis(ResumeJob job, WorkflowRunState closing,
                                       WorkflowNode closingNode, LocalDateTime now) {
        List<WorkflowStatePO> rows = stateRepository.findByRunId(job.resumeRunId());
        if (rows == null || rows.isEmpty()) {
            throw new RuntimeException("RS_RETRY_AXIS_INVISIBLE: 关联行唯一键冲突但读不到行"
                    + "（并发事务未提交的瞬时窗口），按可重试失败处理");
        }
        if (rows.size() > 1) {
            throw new IllegalStateException("RS_REJECT_ROW_AMBIGUOUS: 同一 runId 读到 " + rows.size()
                    + " 行，与 uk_two_workflow_state_run 冲突，禁任选一行续写");
        }
        WorkflowStatePO row = rows.get(0);
        WorkflowRunState at = WorkflowRunState.of(row.getState());
        if (at.terminal()) {
            LOG.info("关联行已在终态，按幂等重放收口：未产生第二笔推进（resume={}，state={}）",
                    job.resumeRunId(), at.name());
            return new AxisWriteResult(0, true);
        }
        int writes = 0;
        WorkflowStatePO current = row;
        if (at == WorkflowRunState.CREATED) {
            WorkflowStatePO step = WorkflowStateMachine.apply(current, WorkflowRunState.RUNNING,
                    ApprovalSuspensionService.ASSOCIATION_NODE, WorkflowStateEventPolicy.keyOf(
                            job.tenantId(), job.resumeRunId(), WorkflowRunState.CREATED,
                            WorkflowRunState.RUNNING,
                            ApprovalSuspensionService.ASSOCIATION_NODE.code(),
                            current.getStepSeq() + 1), null, null, current.getVersion(), now).row();
            if (!stateRepository.advanceCas(step, current.getVersion())) {
                throw new IllegalStateException("AP_FLOW_RESUME_CAS_LOST: 续写 RUNNING CAS 判负");
            }
            writes++;
            current = step;
        }
        WorkflowStatePO close = WorkflowStateMachine.apply(current, closing, closingNode,
                WorkflowStateEventPolicy.keyOf(job.tenantId(), job.resumeRunId(),
                        WorkflowRunState.of(current.getState()), closing, closingNode.code(),
                        current.getStepSeq() + 1), null, null, current.getVersion(), now).row();
        if (!stateRepository.advanceCas(close, current.getVersion())) {
            throw new IllegalStateException("AP_FLOW_RESUME_CAS_LOST: 续写收口 CAS 判负");
        }
        writes++;
        return new AxisWriteResult(writes, false);
    }

    /**
     * 一次轴写的物理结果。
     *
     * @param stateAxisWrites 生效推进次数（建行不计；0＝重放，2＝两段推进全部生效）
     * @param idempotentReplay 关联行已存在（同键重放）
     * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
     */
    public record AxisWriteResult(int stateAxisWrites, boolean idempotentReplay) {

        /** 轴位数（结构测试现算对账）。 */
        public static final int AXIS_WIDTH = 2;

        public AxisWriteResult {
            if (stateAxisWrites < 0 || stateAxisWrites > ResumeRunResult.MAX_AXIS_WRITES) {
                throw new IllegalArgumentException("RS_REJECT_WRITES_RANGE: 轴写次数应属 0.."
                        + ResumeRunResult.MAX_AXIS_WRITES + "（实测=" + stateAxisWrites + "）");
            }
            if (idempotentReplay && stateAxisWrites > 0) {
                throw new IllegalArgumentException("RS_REJECT_REPLAY_WROTE: 重放臂不得计第二笔推进");
            }
        }
    }
}
