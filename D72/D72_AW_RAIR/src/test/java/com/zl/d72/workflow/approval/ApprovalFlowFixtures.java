package com.zl.d72.workflow.approval;

import com.zl.d72.common.ResultCode;
import com.zl.d72.tool.approval.TicketApprovalResult;
import com.zl.d72.tool.approval.TicketApprovalService;
import com.zl.d72.tool.draft.TicketDraftStatus;
import com.zl.d72.workflow.mainline.MainlineClock;
import com.zl.d72.workflow.model.WorkflowNode;
import com.zl.d72.workflow.state.WorkflowRunState;
import com.zl.d72.workflow.state.WorkflowStatePO;
import com.zl.d72.workflow.state.WorkflowStateRecorder;
import com.zl.d72.workflow.state.WorkflowStateRepository;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 审批族测试支撑件（AS／FS／AB 三族共用，禁在各测试类里各写一套替身）。
 *
 * <p><b>替身边界（写清以免被当成假绿）</b>：本件的 {@link FakeStateRepository} 只替
 * <b>库访问</b>，不替任何判定——状态迁移合法性、步序闸、节点闸、事件键形态全部由在册
 * {@code WorkflowStateMachine}／{@code WorkflowStateRecorder}／{@code WorkflowStateEventPolicy}
 * 真跑。因此 FS 族验的是「本代编排有没有绕过在册闸」，不是「在册闸对不对」（后者属 D65 的 SM 族）。
 * 同理 {@link #approval} 造的是 {@code TicketApprovalService} 的<b>真实返回值形态</b>
 * （九参记录），真库审批链路与审计落账由 {@code ApprovalFlowBootTest} 的 boot 臂取证。</p>
 *
 * @author 项目迭代（人工审批与暂停恢复）
 */
final class ApprovalFlowFixtures {

    static final String TENANT = "two-fixture-d72-approval";

    static final String APPROVER = "two-fixture-admin";

    static final String REQUESTER = "two-fixture-requester";

    static final String DRAFT = "DR-" + "ab".repeat(16);

    static final String PAUSED_RUN = "WFS-" + "cd".repeat(16);

    static final String SESSION = "two-fixture-session-1";

    /** 与 {@code MainlineClock.fixed} 同取值的固定墙钟（DEC-10 甲：禁件内自取系统时间）。 */
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 22, 10, 0, 0);

    private ApprovalFlowFixtures() {
        throw new AssertionError("测试支撑件禁实例化");
    }

    /** 固定时钟臂。 */
    static MainlineClock clock() {
        return new MainlineClock() {
            @Override
            public LocalDateTime now() {
                return NOW;
            }

            @Override
            public long nanoTime() {
                return 1_000_000L;
            }
        };
    }

    /**
     * 状态仓储替身：只替库面，所有推进仍经真在册 Recorder（由服务侧调用）。
     *
     * <p>{@code casAlwaysLoses} 位用于注入 CAS 判负（FS-07），
     * {@code insertCount}/{@code casApplied} 供「写次数不涨」类断言现算。</p>
     */
    static final class FakeStateRepository implements WorkflowStateRepository {

        private final Map<String, WorkflowStatePO> rows = new LinkedHashMap<>();

        int insertCount;

        int casApplied;

        boolean casAlwaysLoses;

        @Override
        public int insert(WorkflowStatePO row) {
            insertCount++;
            if (!WorkflowRunState.CREATED.code().equals(row.getState())) {
                throw new IllegalStateException("FAKE_INSERT_STATE: 建行只能是 CREATED，实="
                        + row.getState());
            }
            if (row.getVersion() != WorkflowStateRecorder.INITIAL_VERSION) {
                throw new IllegalStateException("FAKE_INSERT_VERSION: 建行 version 必须为 0，实="
                        + row.getVersion());
            }
            if (rows.containsKey(row.getRunId())) {
                // 与真库一致：uk_two_workflow_state_run 冲突抛 Spring 翻译后的异常类型。
                throw new DuplicateKeyException("FAKE_UK_STATE_RUN: run_id 已存在");
            }
            rows.put(row.getRunId(), copy(row));
            return 1;
        }

        @Override
        public boolean advanceCas(WorkflowStatePO next, int expectedVersion) {
            WorkflowStatePO current = rows.get(next.getRunId());
            if (current == null || casAlwaysLoses || current.getVersion() != expectedVersion) {
                return false;
            }
            rows.put(next.getRunId(), copy(next));
            casApplied++;
            return true;
        }

        @Override
        public List<WorkflowStatePO> findByRunId(String runId) {
            WorkflowStatePO row = rows.get(runId);
            return row == null ? List.of() : List.of(copy(row));
        }

        @Override
        public long countByTenant(String tenantId) {
            long n = 0;
            for (WorkflowStatePO row : rows.values()) {
                if (tenantId == null || tenantId.equals(row.getTenantId())) {
                    n++;
                }
            }
            return n;
        }

        /** 直接播种一行（用于造「已挂起」的前态，不经 insert 以免影响建臂计数）。 */
        void seed(WorkflowStatePO row) {
            rows.put(row.getRunId(), copy(row));
        }

        /** 全部行的只读快照（交付物与断言共用，禁在测试里改内部图）。 */
        List<WorkflowStatePO> snapshot() {
            List<WorkflowStatePO> out = new ArrayList<>();
            for (WorkflowStatePO row : rows.values()) {
                out.add(copy(row));
            }
            return out;
        }
    }

    /** 造一条挂起／终态状态行（列轴与 {@code two_workflow_state} 一致，时间轴取 {@link #NOW}）。 */
    static WorkflowStatePO stateRow(String runId, WorkflowRunState state, WorkflowNode node,
                                    String draftId, int stepSeq, int version, String lastEventKey) {
        WorkflowStatePO po = new WorkflowStatePO();
        po.setId((long) runId.hashCode());
        po.setRunId(runId);
        po.setTenantId(TENANT);
        po.setUserId(REQUESTER);
        po.setSessionId(SESSION);
        po.setDraftId(draftId == null ? "" : draftId);
        po.setState(state.code());
        po.setCurrentNode(node.code());
        po.setStepSeq(stepSeq);
        po.setVersion(version);
        po.setLastEventKey(lastEventKey);
        po.setErrorCode("");
        po.setErrorSummary("");
        po.setTraceId("TRC-D72-0001");
        po.setStartedAt(NOW.minusMinutes(5));
        po.setUpdatedAt(NOW);
        return po;
    }

    /** 逐字段复制（防测试侧拿到内部可变对象后改写，造成「断言自己改过的值」）。 */
    private static WorkflowStatePO copy(WorkflowStatePO src) {
        WorkflowStatePO out = new WorkflowStatePO();
        out.setId(src.getId());
        out.setRunId(src.getRunId());
        out.setTenantId(src.getTenantId());
        out.setUserId(src.getUserId());
        out.setSessionId(src.getSessionId());
        out.setDraftId(src.getDraftId());
        out.setState(src.getState());
        out.setCurrentNode(src.getCurrentNode());
        out.setStepSeq(src.getStepSeq());
        out.setVersion(src.getVersion());
        out.setLastEventKey(src.getLastEventKey());
        out.setErrorCode(src.getErrorCode());
        out.setErrorSummary(src.getErrorSummary());
        out.setTraceId(src.getTraceId());
        out.setStartedAt(src.getStartedAt());
        out.setUpdatedAt(src.getUpdatedAt());
        return out;
    }

    /** 裁决结果构造器（九参在册记录）。 */
    static TicketApprovalResult result(ResultCode code, String approvalId,
                                       TicketDraftStatus stored, TicketDraftStatus view,
                                       boolean effective) {
        return new TicketApprovalResult(code, approvalId, DRAFT, stored.name(), view.name(),
                NOW.plusHours(24).toString(), effective, "TRC-D72-0001", "REQ-D72-0001");
    }

    /**
     * 审批服务替身：{@code approve} 与 {@code view} 各返调用方指定的在册结果形态，
     * 并记录调用次数（供 AB 族「执行体与审批入口调用计数」对账）。
     */
    static TicketApprovalService approval(TicketApprovalResult approveResult,
                                          TicketApprovalResult viewResult,
                                          AtomicInteger approveCalls,
                                          AtomicInteger viewCalls) {
        TicketApprovalService mock = Mockito.mock(TicketApprovalService.class);
        Mockito.when(mock.approve(ArgumentMatchers.anyString(), ArgumentMatchers.anyString(),
                        ArgumentMatchers.anyString(), ArgumentMatchers.anyString(),
                        ArgumentMatchers.anyString(), ArgumentMatchers.anyString(),
                        ArgumentMatchers.anyString()))
                .thenAnswer(invocation -> {
                    approveCalls.incrementAndGet();
                    return approveResult;
                });
        Mockito.when(mock.view(ArgumentMatchers.anyString(), ArgumentMatchers.anyString(),
                        ArgumentMatchers.anyString(), ArgumentMatchers.anyString()))
                .thenAnswer(invocation -> {
                    viewCalls.incrementAndGet();
                    return viewResult;
                });
        return mock;
    }

    /** 计数的续链口（AB／AS 族的核心断言源：哪些臂必须让它保持 0）。 */
    static AtomicInteger countingContinuation() {
        return new AtomicInteger();
    }

    /** 绑定计数与返回值的续链口。 */
    static ApprovalSuspensionService.ApprovalContinuation continuation(AtomicInteger counter,
                                                                      String returns) {
        return (tenantId, userId, draftId, sessionId, associationRunId, traceId) -> {
            counter.incrementAndGet();
            return returns;
        };
    }

    /**
     * 剥块注释、行注释与字符串字面量后的可扫描文本。
     *
     * <p>形制对齐同仓 {@code RecoveryStructureTest#codeOnly}：结构闸扫的是<b>代码</b>，
     * 不扫 javadoc——否则「类注里提到 EXPIRED」也会被判红，读者只能靠删注释让测试变绿。</p>
     */
    static String codeOnly(String raw) {
        String noBlock = raw.replaceAll("(?s)/\\*.*?\\*/", " ");
        String noLine = noBlock.replaceAll("(?m)^\\s*//.*$", " ");
        return noLine.replaceAll("(?s)\"[^\"]*\"", "\"\"");
    }

    /**
     * 扫出 {@code Owner.CONST} 形式的枚名引用（只取全大写段，禁把方法名算进来）。
     *
     * @param body  已剥注释的源码文本
     * @param owner 枚举类型简名
     */
    static List<String> enumRefs(String body, String owner) {
        List<String> out = new ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile(owner + "\\.([A-Z][A-Z0-9_]*)").matcher(body);
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }
}
