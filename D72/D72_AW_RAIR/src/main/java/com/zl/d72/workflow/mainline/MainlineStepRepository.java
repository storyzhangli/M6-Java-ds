package com.zl.d72.workflow.mainline;

import com.zl.d72.workflow.mainline.MainlineStepPO;

import java.util.List;

/**
 * 主链步骤台账端口（DEC-06 乙；接口面即约束面——方法集由
 * {@link #METHOD_SURFACE} 注册表钉死，ML-1 用反射现算核对，禁"非空集"弱断言，DEC-12 甲）。
 *
 * <p><b>为什么没有 {@code delete*}</b>：本表只追加，业务侧不存在"删掉某一步"的合法语义。
 * 清理只发生在测试夹具收尾，且必须走测试侧显式 SQL 并留痕（沿用 D65 对
 * {@code WorkflowStateRepository} 的同一条纪律与 SM-6 的反射断言）。一旦端口带删除，
 * 「步序台账」就从证据降级为可编辑日志。</p>
 *
 * <p><b>为什么没有 {@code update*}</b>：与 {@code WorkflowStateRepository#advanceCas} 的差异
 * 是设计结论，不是遗漏——状态行的语义是"当前位可被推进"，步行的语义是"已经发生过"。
 * 主链若要改一步，唯一合法做法是新建一次 run。</p>
 *
 * <p><b>调用方约定</b>：{@link #append} 期望影响恰 1 行，否则抛
 * {@code ML_LEDGER_APPEND_UNEXPECTED}；{@code (run_id, step_seq)} 唯一键冲突
 * 不做 upsert 掩盖——它等于"引擎节点重入不变量被绕过"，属库面事故，必须可见。</p>
 *
 * @author  项目迭代（确定性主流程实现）
 */
public interface MainlineStepRepository {

    /**
     * 方法面注册表（{@code 方法名/入参个数}）。DEC-12 甲：本集即权威，
     * 增删方法必须同时改本表并过 ML-1，禁"随手加个查询"。
     */
    java.util.Set<String> METHOD_SURFACE = java.util.Set.of(
            "append/1",
            "findByRunId/1",
            "countByRunId/1",
            "countByTenant/1");

    /** 追加一行步留痕，返回影响行数（实现方保证恰为 1，否则抛）。 */
    int append(MainlineStepPO row);

    /** 按 run 读全部步行（{@code step_seq} 升序，禁依赖库默认返回序）。 */
    List<MainlineStepPO> findByRunId(String runId);

    /** 行数对账用（本代「写入 N 行」的证据口径，禁拿 {@code TABLE_ROWS} 估算替代）。 */
    long countByRunId(String runId);

    /** 租户维度计数（供 boot／夹具臂做前后对账，禁用于业务判定）。 */
    long countByTenant(String tenantId);
}
