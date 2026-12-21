package com.zl.d68.workflow.run;

import com.zl.d68.workflow.WorkflowEngine;
import com.zl.d68.workflow.model.WorkflowFailureCode;
import com.zl.d68.workflow.model.WorkflowNode;
import com.zl.d68.workflow.model.WorkflowStage;
import com.zl.d68.workflow.model.WorkflowVerdict;
import com.zl.d68.workflow.run.MybatisWorkflowRunRepository;
import com.zl.d68.workflow.run.TwoWorkflowRunPO;

import java.time.LocalDateTime;

/**
 * {@link WorkflowEngine.RunResult} → {@link TwoWorkflowRunPO} 的纯映射件
 * （DEC-11 乙；零库访问、零判据复制）。
 *
 * <p><b>为什么单独一件</b>：写库的合法性判定必须与引擎结论<b>同源</b>。若在 Repository
 * 里就地拼串，就会出现「第二套路径口径」——本代反复强调的 BR-5（判定权威单点）同样适用于
 * 轨迹面。因此映射与校验集中在此，{@code MybatisWorkflowRunRepository} 只负责 {@code insert}。</p>
 *
 * <p><b>拒绝态清单（全部机读前缀 {@code WF_RUN_REJECT_*}）</b>：</p>
 * <ol>
 *   <li>{@code AUDITED_FALSE}：引擎未收口（I2 违例在本代是抛异常而非返回半条链，
 *       此处仍留一道闸——防调用方自己 new 一个 {@code RunResult} 绕过引擎）；</li>
 *   <li>{@code PATH_BLANK}／{@code PATH_OVERFLOW}：路径串空或超列宽 256；</li>
 *   <li>{@code COUNT_MISMATCH}：{@code node_count} ≠ {@code nodePath} 分段数；</li>
 *   <li>{@code TERMINAL_NOT_AUDIT}：末节点不是 {@link WorkflowNode#AUDIT}；</li>
 *   <li>{@code ENTRY_NOT_AUTHZ}：首节点不是 {@link WorkflowNode#AUTHZ}；</li>
 *   <li>{@code IDENTITY_BLANK}：租户／用户／traceId 任一为空（禁匿名轨迹）；</li>
 *   <li>{@code CLOCK_ORDER}：{@code finishedAt} 早于 {@code startedAt}（回填时钟即拒）。</li>
 * </ol>
 *
 * <p>{@code failureCode} 为空时落<b>空串</b>，不写 {@code NA}／「无」——对齐
 * {@code two_ticket_approval.comment} 的在册纪律（读侧 {@code isEmpty()} 即判据）。</p>
 *
 * <p><b>{@code verdict}／{@code final_stage} 取业务轴而非收口轴</b>（{@code RunResult.businessVerdict()}
 * 与 {@code businessStage()}）：最后一步恒为 {@code AUDIT}，它的结论只说明「台账写没写成」。
 * 若按 {@code finalVerdict} 记账，一条越权被拒的链路会被记成 {@code ANSWER}——把拒绝洗成放行，
 * 属任务书 §13 死路 4。收口态另由 {@code audited} 列表达（恒 1，且 {@code WF_RUN_REJECT_AUDITED_FALSE}
 * 拒未收口结果）。</p>
 */
public final class WorkflowRunRecorder {

    /** 无失败时的库面表示（空串，非 {@code NA}）。 */
    public static final String NO_FAILURE = "";

    /** 节点序连接符（与 {@code RunResult.path()} 同一常量源）。 */
    public static final String PATH_DELIMITER = ">";

    private WorkflowRunRecorder() {
    }

    /**
     * 映射并校验。
     *
     * @param startedAt  首步时刻（调用方时钟，入参注入以便重放；null 即取当前时刻）
     * @param finishedAt 末步时刻（null 即取当前时刻）
     */
    public static TwoWorkflowRunPO toPO(WorkflowEngine.RunResult result, String tenantId,
                                        String userId, String traceId,
                                        LocalDateTime startedAt, LocalDateTime finishedAt) {
        if (result == null) {
            throw new IllegalArgumentException("WF_RUN_REJECT_RESULT_NULL");
        }
        if (!result.audited()) {
            throw new IllegalArgumentException("WF_RUN_REJECT_AUDITED_FALSE: run=" + result.runId());
        }
        String path = result.path();
        if (path == null || path.isEmpty()) {
            throw new IllegalArgumentException("WF_RUN_REJECT_PATH_BLANK: run=" + result.runId());
        }
        if (path.length() > MybatisWorkflowRunRepository.MAX_PATH_CHARS) {
            throw new IllegalArgumentException("WF_RUN_REJECT_PATH_OVERFLOW: run=" + result.runId()
                    + " 长度=" + path.length());
        }
        if (result.size() != path.split(java.util.regex.Pattern.quote(PATH_DELIMITER)).length) {
            throw new IllegalArgumentException("WF_RUN_REJECT_COUNT_MISMATCH: run=" + result.runId()
                    + " size=" + result.size() + " 分段=" + path.split(
                    java.util.regex.Pattern.quote(PATH_DELIMITER)).length);
        }
        WorkflowEngine.Step first = result.steps().get(0);
        WorkflowEngine.Step last = result.steps().get(result.steps().size() - 1);
        if (first.node() != WorkflowNode.AUTHZ) {
            throw new IllegalArgumentException("WF_RUN_REJECT_ENTRY_NOT_AUTHZ: 实=" + first.node());
        }
        if (last.node() != WorkflowNode.AUDIT) {
            throw new IllegalArgumentException("WF_RUN_REJECT_TERMINAL_NOT_AUDIT: 实=" + last.node());
        }
        requireNonBlank(tenantId, "WF_RUN_REJECT_IDENTITY_BLANK: tenantId");
        requireNonBlank(userId, "WF_RUN_REJECT_IDENTITY_BLANK: userId");
        requireNonBlank(traceId, "WF_RUN_REJECT_IDENTITY_BLANK: traceId");

        LocalDateTime start = startedAt == null ? LocalDateTime.now() : startedAt;
        LocalDateTime end = finishedAt == null ? LocalDateTime.now() : finishedAt;
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("WF_RUN_REJECT_CLOCK_ORDER: run=" + result.runId()
                    + " start=" + start + " finish=" + end);
        }

        WorkflowVerdict verdict = result.businessVerdict();
        WorkflowStage stage = result.businessStage();
        WorkflowFailureCode code = result.businessFailureCode();
        if (verdict == null || stage == null) {
            throw new IllegalArgumentException("WF_RUN_REJECT_VERDICT_OR_STAGE_NULL: run=" + result.runId());
        }
        if (result.finalStage() == null) {
            throw new IllegalArgumentException("WF_RUN_REJECT_CLOSING_STAGE_NULL: run=" + result.runId());
        }

        TwoWorkflowRunPO po = new TwoWorkflowRunPO();
        po.setRunId(result.runId());
        po.setTenantId(tenantId);
        po.setUserId(userId);
        po.setEntryNode(first.node().name());
        po.setTerminalNode(last.node().name());
        po.setNodePath(path);
        po.setNodeCount(result.size());
        po.setVerdict(verdict.name());
        po.setFinalStage(stage.name());
        po.setFailureCode(code == null ? NO_FAILURE : code.code());
        po.setAudited(Boolean.TRUE);
        po.setTraceId(traceId);
        po.setStartedAt(start);
        po.setFinishedAt(end);
        return po;
    }

    /** 便捷面：末步时刻取当前（boot 验证件用；对账臂不依赖此重载）。 */
    public static TwoWorkflowRunPO toPO(WorkflowEngine.RunResult result, String tenantId,
                                        String userId, String traceId, LocalDateTime startedAt) {
        return toPO(result, tenantId, userId, traceId, startedAt, null);
    }

    private static void requireNonBlank(String v, String message) {
        if (v == null || v.trim().isEmpty()) {
            throw new IllegalArgumentException(message);
        }
    }
}
