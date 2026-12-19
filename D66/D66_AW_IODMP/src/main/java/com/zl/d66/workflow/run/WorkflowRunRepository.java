package com.zl.d66.workflow.run;

import com.zl.d66.workflow.WorkflowEngine;
import com.zl.d66.workflow.run.TwoWorkflowRunPO;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 工作流轨迹的只追加读面／写面（DEC-11 乙）。
 *
 * <p><b>接口面即约束面</b>：本接口<b>没有</b> {@code update}/{@code delete}/{@code truncate}
 * 任何形态的方法——只追加纪律在类型系统上就不可绕过（对齐
 * {@code TicketApprovalRepository} 的 I5 处理）。夹具行的清理不在本接口，
 * 由 boot 验证件用显式 SQL 完成并留痕（{@code tenant_id LIKE 'two-fixture-%'}）。</p>
 *
 * <p><b>与引擎的关系</b>：引擎（{@link WorkflowEngine}）是纯函数，不持有本接口，
 * 也不会在 {@code run()} 内自动落账——落账是调用方的显式动作（DEC-01 甲）。
 * 因此「工作流跑过」与「库里有一行」是两件事，本代的文档与测试分别取证。</p>
 */
public interface WorkflowRunRepository {

    /**
     * 追加一条 run 轨迹。
     *
     * <p>拒绝态（不落库、抛 {@link IllegalArgumentException}，机读前缀 {@code WF_RUN_REJECT_*}）：
     * ① {@code result.audited()!=true}——I2 未收口的半条链禁入账；
     * ② {@code node_count} 与 {@code node_path} 分段数不等——图与台账口径断裂；
     * ③ 身份轴为空串／null——禁写「匿名轨迹」。</p>
     *
     * @return 实际落库行数（恒 1；0 即异常，由实现抛出）
     */
    int append(WorkflowEngine.RunResult result, String tenantId, String userId,
               String traceId, LocalDateTime startedAt);

    /** 按 runId 读回（至多 1 行；多行＝唯一键失效，属库面事故，直接抛）。 */
    List<TwoWorkflowRunPO> findByRunId(String runId);

    /** 该租户的轨迹行数（对账臂用，禁用于业务判定）。 */
    long countByTenant(String tenantId);
}
