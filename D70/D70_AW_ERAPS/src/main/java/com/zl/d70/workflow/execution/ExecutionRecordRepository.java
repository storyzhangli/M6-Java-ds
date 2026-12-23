package com.zl.d70.workflow.execution;

import com.zl.d70.workflow.state.WorkflowStatePO;

import java.util.List;
import java.util.Set;

/**
 * 执行记录读端口（DEC-03 甲：新增只读端口，<b>不动</b> D65 冻结端口
 * {@code WorkflowStateRepository}）。
 *
 * <p><b>为什么必须新增而不是扩既有端口</b>：{@code WorkflowStateRepository} 是 D65 交付并被
 * 冻结的写读端口（{@code insert/advanceCas/findByRunId/countByTenant} 四法），其形制被
 * {@code WorkflowStateHygieneTest} 的 SM-6 族反射钉住（含「接口零 {@code delete*}」）。
 * 把「按状态集合扫描未完成行」塞进去＝改公共契约，需逐项授权且会波及 D65／D66／D69 三代在册断言；
 * 本代诉求只是<b>读</b>，故另立端口，既有端口逐字不动。</p>
 *
 * <p><b>本端口只有读法，没有写法</b>：恢复动作的写面必须走 {@code WorkflowStateRepository#advanceCas}
 * （唯一在册 CAS 写入口，见 {@code WorkflowMainline:740} 与 {@code AssociationAxisExecutor:139}），
 * 本端口若出现任何写方法即为旁路写，破坏乐观锁仲裁。{@code ExecutionStructureTest} 以反射
 * 断言本接口方法集恰等于 {@link #METHOD_SURFACE}。</p>
 *
 * @author  项目迭代（执行记录与持久化状态）
 */
public interface ExecutionRecordRepository {

    /** 方法面（封闭集：新增公开方法必须同步此集，否则本代结构断言即红）。 */
    Set<String> METHOD_SURFACE = Set.of("scanOpen", "findByRunId", "countOpen", "readStateRow",
            "staleMillis");

    /**
     * 扫描某租户下的<b>未完成</b>执行记录（重启后恢复的候选集来源）。
     *
     * <p>状态集合不写入本包字面量，唯一权威＝{@code WorkflowRunState.openStates()}；
     * 谓词形制 {@code WHERE tenant_id = ? AND state IN (open…)} 已被实测走
     * {@code idx_two_workflow_state_tenant}（EXPLAIN 见 docs/temp_docs/D70/D70-scan-03-db-raw.txt），
     * 故零新索引。</p>
     *
     * @param tenantId 租户（不可空，跨租户扫描会破既有隔离面）
     * @param limit    批量上限（1..1000，越界即拒，同 {@code findDue} 在册形制）
     * @return 按 {@code updated_at} 升序（最陈旧者优先）的执行记录；无未完成行返回空表
     */
    List<ExecutionRecord> scanOpen(String tenantId, int limit);

    /**
     * 按 run 读取执行记录（含终态行，用于"重启后回读同一事实"）。
     *
     * @param tenantId 租户谓词（不匹配即返回空表，禁跨租户点读）
     * @param runId    实例标识
     */
    List<ExecutionRecord> findByRunId(String tenantId, String runId);

    /** 未完成行数（证据件的计数口径，与 {@link #scanOpen} 同一谓词）。 */
    long countOpen(String tenantId);

    /**
     * 裸读状态主行（恢复动作需要它以 {@code version} 为 CAS 凭据）。
     *
     * <p>返回 PO 而非聚合：聚合是不可变的判定视图，写入口只认 PO，
     * 本端口不做第二次封装以免出现两份状态形状。带租户谓词——写路径的行来源
     * 必须与扫描谓词同租户，否则跨租户收口无人拦截。</p>
     *
     * @return 命中返回该行，未命中返回 {@code null}
     */
    WorkflowStatePO readStateRow(String tenantId, String runId);

    /**
     * 本轮生效的陈旧阈值毫秒（{@code <= 0}＝关闭陈旧判定）。
     *
     * <p>真值只在实现侧存一份，服务侧回读而非自存，防「服务与仓储各有一个阈值」的两套口径。</p>
     */
    long staleMillis();
}
