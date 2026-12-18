package com.zl.d65.workflow.run;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zl.d65.workflow.WorkflowEngine;
import com.zl.d65.workflow.model.WorkflowNode;
import com.zl.d65.workflow.run.TwoWorkflowRunPO;
import com.zl.d65.workflow.run.WorkflowRunRecorder;
import com.zl.d65.workflow.run.WorkflowRunRepository;
import com.zl.d65.workflow.run.mapper.TwoWorkflowRunMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * {@link WorkflowRunRepository} 的 MyBatis-Plus 实现（DEC-11 乙）。
 *
 * <p><b>写面只有一句 {@code insert}</b>：不调用 {@code update*}/{@code delete*}，
 * 也不拼原生 SQL（WF-4 族以反射断言本类零 {@code JdbcTemplate}/{@code Statement} 引用）。</p>
 *
 * <p><b>重复 runId 不做幂等重放</b>：唯一键命中即抛 {@link
 * org.springframework.dao.DuplicateKeyException} 原样上抛——轨迹重放等于伪造执行历史，
 * 与 {@code two_ticket_approval} 的「重放返回既有行」刻意不同（那里是业务裁决，
 * 这里是账本）。该差异是本代设计结论之一，登记于文档 §差异表。</p>
 */
@Repository
public class MybatisWorkflowRunRepository implements WorkflowRunRepository {

    private static final Logger LOG = LoggerFactory.getLogger(MybatisWorkflowRunRepository.class);

    /** {@code node_path} 列宽 256；8 节点全路径最长 8×13+7＝111，留足余量但仍设防。 */
    static final int MAX_PATH_CHARS = 256;

    private final TwoWorkflowRunMapper mapper;

    public MybatisWorkflowRunRepository(TwoWorkflowRunMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper 不可为 null");
    }

    @Override
    public int append(WorkflowEngine.RunResult result, String tenantId, String userId,
                      String traceId, LocalDateTime startedAt) {
        TwoWorkflowRunPO po = WorkflowRunRecorder.toPO(result, tenantId, userId, traceId, startedAt);
        int rows = mapper.insert(po);
        if (rows != 1) {
            throw new IllegalStateException("WF_RUN_APPEND_UNEXPECTED: run=" + po.getRunId()
                    + " 期望影响 1 行，实=" + rows);
        }
        LOG.debug("two_workflow_run 追加 runId={} 步数={} verdict={}",
                po.getRunId(), po.getNodeCount(), po.getVerdict());
        return rows;
    }

    @Override
    public List<TwoWorkflowRunPO> findByRunId(String runId) {
        requireNonBlank(runId, "WF_RUN_QUERY_BLANK: runId 不可为空");
        LambdaQueryWrapper<TwoWorkflowRunPO> q = Wrappers.<TwoWorkflowRunPO>lambdaQuery()
                .eq(TwoWorkflowRunPO::getRunId, runId);
        List<TwoWorkflowRunPO> list = mapper.selectList(q);
        if (list.size() > 1) {
            throw new IllegalStateException("WF_RUN_UNIQUE_BROKEN: run=" + runId + " 命中 "
                    + list.size() + " 行（uk_two_workflow_run_id 失效，属库面事故）");
        }
        return list;
    }

    @Override
    public long countByTenant(String tenantId) {
        requireNonBlank(tenantId, "WF_RUN_QUERY_BLANK: tenantId 不可为空");
        LambdaQueryWrapper<TwoWorkflowRunPO> q = Wrappers.<TwoWorkflowRunPO>lambdaQuery()
                .eq(TwoWorkflowRunPO::getTenantId, tenantId);
        Long n = mapper.selectCount(q);
        return n == null ? 0L : n;
    }

    private static void requireNonBlank(String v, String message) {
        if (v == null || v.trim().isEmpty()) {
            throw new IllegalArgumentException(message);
        }
    }

    /** 供测试与文档核对入口节点常量（避免他处硬编 {@code "AUTHZ"} 字面量）。 */
    static String entryNodeName() {
        return WorkflowNode.AUTHZ.name();
    }
}
