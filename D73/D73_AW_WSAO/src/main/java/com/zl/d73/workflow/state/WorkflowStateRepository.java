package com.zl.d73.workflow.state;

import com.zl.d73.workflow.state.WorkflowStateMachine;
import com.zl.d73.workflow.state.WorkflowStatePO;

import java.util.List;

/**
 * 状态行仓储端口（任务书 §2.4；接口面即约束面——SM-6 用反射断言本接口<b>无
 * {@code delete*}</b>，夹具清理只允许测试侧显式 SQL 并留痕）。
 *
 * <p><b>与 {@code WorkflowRunRepository} 的接口差异是设计结论，不是遗漏</b>：
 * 后者只有 {@code append/findByRunId/countByTenant}（只追加，无更新），本端口必须
 * 提供 {@code advanceCas}——状态行的语义就是「当前位可被推进」。两表分工见
 * {@link WorkflowStatePO} 类注释。</p>
 *
 * <p><b>调用方约定</b>：{@code advanceCas} 返回 {@code false} 表示 CAS 判负
 * （版本已被他人推进）。调用方<b>不得</b>把它当失败重试到成功为止——按 DEC-06，
 * 正确处置是重新读行、重新算事件键，或直接放弃本次推进并记 {@code FAILED}。</p>
 *
 * @author  项目迭代（工作流状态机与合法转换）
 */
public interface WorkflowStateRepository {

    /**
     * 建状态行（恒 {@code CREATED}／{@code version=0}）。
     *
     * @return 影响行数（实现方保证恰为 1，否则抛）
     */
    int insert(WorkflowStatePO row);

    /**
     * CAS 推进：{@code WHERE run_id = ? AND version = expectedVersion}，命中即
     * {@code version = expectedVersion + 1}。
     *
     * @param next            由 {@link WorkflowStateMachine#apply} 产生的目标行
     * @param expectedVersion 调用方看到的当前版本
     * @return {@code true}＝生效（影响 1 行）；{@code false}＝判负（并发或版本漂移）
     */
    boolean advanceCas(WorkflowStatePO next, int expectedVersion);

    /** 按 runId 读当前行（唯一键，命中 0 或 1 行；多行即库面事故，抛）。 */
    List<WorkflowStatePO> findByRunId(String runId);

    /** 租户维度计数（供 boot 臂做前后对账，禁用于业务判定）。 */
    long countByTenant(String tenantId);
}
