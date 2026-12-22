package com.zl.d69.workflow.approval;

import com.zl.d69.access.AccessGuard;
import com.zl.d69.access.AccessPolicyService;
import com.zl.d69.access.AuthContext;
import com.zl.d69.access.AuthContextHolder;
import com.zl.d69.knowledge.retrieval.RetrievalException;
import com.zl.d69.tool.ToolCallContext;
import com.zl.d69.tool.adapter.CreateTicketDraftToolAdapter;
import com.zl.d69.tool.approval.TicketApprovalService;
import com.zl.d69.tool.approval.TicketApprovalWriter;
import com.zl.d69.tool.config.ToolProperties;
import com.zl.d69.tool.draft.TicketApprovalRepository;
import com.zl.d69.tool.draft.TicketDraftRepository;
import com.zl.d69.workflow.model.WorkflowNode;
import com.zl.d69.workflow.state.WorkflowRunState;
import com.zl.d69.workflow.state.WorkflowStateMachine;
import com.zl.d69.workflow.state.WorkflowStateEventPolicy;
import com.zl.d69.workflow.state.WorkflowStatePO;
import com.zl.d69.workflow.state.WorkflowStateRecorder;
import com.zl.d69.workflow.state.WorkflowStateRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * E2E 族｜「草稿→挂起→人工裁决→恢复／收口→审计」真库端到端（DEC-14 甲／DEC-16 甲）。
 *
 * <p><b>本族覆盖的五段</b>：①真草稿（{@code CreateTicketDraftToolAdapter} 建键落库，
 * 非手拼 PO）；②真挂起状态行（{@code WorkflowStateMachine} 三笔推进到
 * {@code WAITING_APPROVAL@EMIT}）；③真审批（{@code TicketApprovalService} 的 CAS 与
 * 双载体审计）；④本代关联状态行（{@code draft_id} 列首次被真实消费）；⑤审计回读对账
 * （库面 18 列＋JSONL 16 字段＋状态轴 16 列）。
 * <b>不覆盖的一段</b>：批准后的续链执行体——本族各臂一律用<b>自建计数桩</b>续链口，批准臂
 * 不注入容器的 {@code ApprovalSuspensionService} bean。依据是本轮实测发现的：按
 * {@code ApprovalFlowConfiguration} 装配，bean 的续链口是<b>真主链</b>
 * （{@code WorkflowMainline#run}），批准后会在 {@code two_mainline_step}／{@code two_workflow_run}
 * 落真实行（首轮实测遗留 36 行），既撞坏 {@code WorkflowMainlineBootTest#reconcileBefore}
 * 的「前态无本代合成步行」归零前提，也让本族「其余 two_ 表零漂移」自证失去意义。
 * 真主链自身由 D66 的 boot 臂在册覆盖，本代只证「批准臂恰好调用一次、其余四臂 0 次」，
 * 并在收尾回收首轮遗留行。</p>
 *
 * <p><b>门控</b>：{@code D69_BOOT_RUN=true} 缺位时整类 {@code NOT RUN}（不写证据件，
 * 由 DL-03 如实登记 NOT RUN）。</p>
 *
 * @author 项目迭代（人工审批与暂停恢复）
 */
@EnabledIfEnvironmentVariable(named = "D69_BOOT_RUN", matches = "true")
@SpringBootTest
@ActiveProfiles("tool")
@TestPropertySource(properties = {
        "app.tool.enabled=true",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        "app.access.enabled=false",
        "logging.level.root=WARN",
        "app.tool.ledger-path=docs/temp_docs/D69/boot/approval-tool-ledger.jsonl",
        "app.tool.approval-ledger-path=docs/temp_docs/D69/boot/approval-ledger.jsonl",
        "app.workflow.approval.enabled=true",
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import(ApprovalFlowBootTest.E2eBootTestFixture.class)
@DisplayName("E2E 族｜审批与暂停恢复真库端到端：批准、驳回、重复、越权、过期留痕、终态挂起行写前拒绝")
class ApprovalFlowBootTest {

    private static final String TENANT = "two-fixture-d69-e2e";

    private static final String APPROVER = "two-fixture-d69-admin";

    private static final String REQUESTER = "two-fixture-d69-user";

    private static final String SESSION = "two-fixture-d69-session";

    private static final Path LEDGER = Path.of("docs/temp_docs/D69/boot/approval-ledger.jsonl");

    private static final Path EVIDENCE = Path.of("../../docs/evidence/D69/db/boot-approval-flow.md");

    private static final List<String> FRAMES = new ArrayList<>();

    private static final Map<String, String> ROW_BASELINE = new LinkedHashMap<>();

    /** 本族写过的草稿与状态行标识（清理与对账共用，禁按表全清）。 */
    private static final List<String> WRITTEN_DRAFTS = new ArrayList<>();

    private static final List<String> WRITTEN_RUNS = new ArrayList<>();

    private static final AtomicInteger RUN_SEQ = new AtomicInteger();

    @Autowired
    void bindDataSource(DataSource injected) {
        dataSource = injected;
    }

    private static DataSource dataSource;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private TicketApprovalService approvalService;

    @Autowired
    private WorkflowStateRepository stateRepository;

    @Autowired
    private TicketDraftRepository draftRepository;

    @Autowired
    private TicketApprovalRepository approvalRepository;

    @Autowired
    private TicketApprovalWriter approvalWriter;

    @Autowired
    private ToolProperties toolProperties;

    @Autowired
    private ApprovalSuspensionService suspensionService;

    /** 续链桩返回值（批准臂用；仅需非空即可满足 {@code resumed ⇒ continuationRunId 非空} 的在册互检）。 */
    private static final String CONTINUATION_RUN_ID = "WFS-" + "f0".repeat(16);

    /** 本族自建计数桩的续链调用数（每臂前归零，作「恰好一次／0 次」的现算依据）。 */
    private final AtomicInteger stubContinuationCalls = new AtomicInteger();

    /**
     * 自建编排实例：审批入口与状态仓储用<b>容器真 bean</b>（真库真审计），
     * 续链口用计数桩（理由见类注）。禁改回注入 {@link #suspensionService} 跑批准臂。
     */
    private ApprovalSuspensionService bootService(String continuationReturns) {
        return new ApprovalSuspensionService(approvalService, stateRepository,
                new ApprovalFlowFixturesClockBridge(),
                (tenantId, userId, draftId, sessionId, associationRunId, traceId) -> {
                    stubContinuationCalls.incrementAndGet();
                    return continuationReturns;
                });
    }

    @BeforeAll
    void snapshotBaseline() throws Exception {
        Files.createDirectories(LEDGER.getParent());
        Files.deleteIfExists(LEDGER);
        // 先回收他表遗留：本轮之前的批准臂曾误用容器 bean（续链口＝真主链），
        // 在 two_mainline_step／two_workflow_run 留下本租户行，会让
        // WorkflowMainlineBootTest 的「前态无本代合成步行」归零前提直接红（实测 36 行）。
        List<String> reclaimed = reclaimSideTables();
        frame("回收他表遗留行（前后两次之一，开跑前） = " + reclaimed
                + "（口径：tenant_id = '" + TENANT + "'）");
        for (String table : twoTables()) {
            ROW_BASELINE.put(table, String.valueOf(countOf(table, "1=1")));
        }
        frame("前态全部 two_ 表行数基线 = " + ROW_BASELINE);
        assertEquals(0L, countOf("two_ticket_draft", "tenant_id = '" + TENANT + "'"),
                "统计口径：本代夹具租户的草稿残留行（非 0＝上一轮清理没跑完）");
        assertEquals(0L, countOf("two_mainline_step", "tenant_id = '" + TENANT + "'"),
                "统计口径：本代夹具租户的主链步行（回收后应为 0，防串他族归零前提）");
        assertEquals(1, context.getBeanNamesForType(ApprovalSuspensionService.class).length,
                "统计口径：灰度键 app.workflow.approval.enabled=true 下的服务 bean 枚数（恰 1）");
        assertEquals(1, context.getBeanNamesForType(WorkflowStateRepository.class).length,
                "统计口径：状态仓储 bean 枚数（本代零建表，必须复用 D65 在册行）");
    }

    /** 回收「本代不该拥有」的他表行（仅按本代精确租户，绝不按前缀批量删）。 */
    private static List<String> reclaimSideTables() throws Exception {
        List<String> out = new ArrayList<>();
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            for (String table : List.of("two_mainline_step", "two_workflow_run")) {
                out.add(table + "=" + s.executeUpdate(
                        "DELETE FROM `" + table + "` WHERE tenant_id = '" + TENANT + "'"));
            }
        }
        return out;
    }

    @BeforeEach
    void bindAdminIdentity() {
        stubContinuationCalls.set(0);
        AuthContextHolder.restore(new AuthContext(APPROVER, TENANT, "dept-d69", Set.of(),
                AuthContext.ROLE_ADMIN));
    }

    // ==================== E2E-01 批准恢复 ====================

    @Test
    @DisplayName("E2E-01 批准端到端：草稿转 APPROVED、关联状态行带真实 draftId 并收口 SUCCEEDED@AUDIT、审计双载体各＋1")
    void approvedEndToEnd() throws Exception {
        String draftId = createDraft("SN-D69B-01");
        String pausedRun = seedPausedRow();
        long ledgerBefore = ledgerLines();
        long approvalRowsBefore = countOf("two_ticket_approval", "tenant_id = '" + TENANT + "'");

        ApprovalFlowDecision suspension = bootService("").suspend(TENANT, APPROVER, true, draftId,
                pausedRun, "TRC-D69-BOOT-01", "REQ-D69-BOOT-01");
        assertEquals(ApprovalFlowEvent.SUSPENSION_REGISTERED, suspension.event(),
                "挂起核验必须先成立，否则恢复臂是在给一个不存在的挂起做动作");

        ApprovalResumeOutcome out = bootService(CONTINUATION_RUN_ID)
                .applyApproval(new ApprovalSuspensionService
                .ResumeSpec(TENANT, APPROVER, true, draftId, pausedRun, SESSION, "APPROVED",
                "报警码与停机事实一致，同意派单", "TRC-D69-BOOT-01", "REQ-D69-BOOT-01"));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, out.event(), "实=" + out.machineCode());
        assertEquals(2, out.stateAxisWrites());
        assertTrue(out.resumed(), "统计口径：批准臂的续链标志（续链口有产出即为 true）");
        assertEquals(1, stubContinuationCalls.get(), "统计口径：批准臂的续链调用数（应恰 1）");
        assertEquals(ApprovalFlowEvent.RESUME_SUCCEEDED, out.terminalEvent(),
                "收口事件必须由 outcome 派生，禁停留在放行判定值");

        assertEquals("APPROVED", draftStatus(draftId), "统计口径：two_ticket_draft.status 实际值");
        WorkflowStatePO association = associationRow(draftId, out);
        assertEquals(draftId, association.getDraftId(),
                "G1 闭环证据：two_workflow_state.draft_id 首次被真实 DR- 值填充（前代恒空串）");
        assertEquals(WorkflowRunState.SUCCEEDED.code(), association.getState());
        assertEquals(WorkflowNode.AUDIT.code(), association.getCurrentNode());
        assertEquals(2, association.getVersion(), "统计口径：关联行版本（0 建行＋2 推进）");

        assertEquals(1L, countOf("two_ticket_approval", "draft_id = '" + draftId + "'"),
                "统计口径：本草稿的审批行数（批准应恰 1）");
        assertEquals(approvalRowsBefore + 1,
                countOf("two_ticket_approval", "tenant_id = '" + TENANT + "'"));
        assertEquals(ledgerBefore + 1, ledgerLines(), "统计口径：approval-ledger.jsonl 行数增量");
        assertEquals(WorkflowRunState.WAITING_APPROVAL.code(), stateOf(pausedRun),
                "挂起原行保持不动：恢复走独立关联行（§16 B 组的口径，禁读成「链原地复活」）");
        frame("E2E-01 批准：" + out.machineCode() + "；关联行 run=" + association.getRunId()
                + " draft=" + association.getDraftId());
    }

    // ==================== E2E-02 驳回保留理由 ====================

    @Test
    @DisplayName("E2E-02 驳回端到端：草稿转 REJECTED、关联行收口 CANCELLED、理由原文只在审批表 comment 列")
    void rejectedEndToEndKeepsReason() throws Exception {
        String draftId = createDraft("SN-D69B-02");
        String pausedRun = seedPausedRow();
        String reason = "现场缺少二次确认，请先补停机时的报警码与责任班组";
        ApprovalResumeOutcome out = bootService("").applyApproval(
                new ApprovalSuspensionService.ResumeSpec(TENANT, APPROVER, true, draftId, pausedRun,
                        SESSION, "REJECTED", reason, "TRC-D69-BOOT-02", "REQ-D69-BOOT-02"));
        assertEquals(ApprovalFlowEvent.REJECT_CLOSED, out.event());
        assertEquals(0, stubContinuationCalls.get(), "统计口径：驳回臂的续链调用数（应为 0，驳回即结束）");
        assertEquals(ApprovalFlowEvent.REJECT_CLOSED, out.terminalEvent(),
                "驳回虽推进状态轴但不续跑：收口事件必须仍是 REJECT_CLOSED，不得被派生成续跑族");
        assertEquals("REJECTED", draftStatus(draftId));
        WorkflowStatePO association = associationRow(draftId, out);
        assertEquals(WorkflowRunState.CANCELLED.code(), association.getState());
        assertEquals("", association.getErrorSummary(), "状态轴不得留理由原文（D65 敏感面纪律同族）");
        assertFalse(association.getErrorSummary().contains("报警码"));

        String stored = queryOne("SELECT comment FROM two_ticket_approval WHERE draft_id = '"
                + draftId + "'", "comment");
        assertEquals(reason, stored, "统计口径：two_ticket_approval.comment 的落库原文（理由唯一权威位）");
        String ledgerTail = lastLedgerLine();
        assertTrue(ledgerTail.contains("\"commentSha256\"") && !ledgerTail.contains(reason),
                "JSONL 只留摘要与长度，禁留原文，实=" + ledgerTail);
        assertTrue(ledgerTail.contains("\"commentLength\":" + reason.length()),
                "统计口径：台账 commentLength 与原文长度对账");
        frame("E2E-02 驳回：" + out.machineCode() + "；comment 列长度=" + reason.length()
                + "，状态轴 error_summary 长度=" + association.getErrorSummary().length());
    }

    // ==================== E2E-03 重复批准 ====================

    @Test
    @DisplayName("E2E-03 重复批准：第二次判 DUPLICATE，审批行数仍 1、关联行版本不涨、台账仍 1 行")
    void duplicateApprovalDoesNotDoubleWrite() throws Exception {
        String draftId = createDraft("SN-D69B-03");
        String pausedRun = seedPausedRow();
        ApprovalResumeOutcome first = bootService(CONTINUATION_RUN_ID).applyApproval(
                new ApprovalSuspensionService.ResumeSpec(TENANT, APPROVER, true, draftId, pausedRun,
                        SESSION, "APPROVED", "同意派单", "TRC-D69-BOOT-03", "REQ-D69-BOOT-03"));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, first.event());
        assertEquals(1, stubContinuationCalls.get(), "统计口径：首次批准的续链调用数（应恰 1）");
        WorkflowStatePO afterFirst = associationRow(draftId, first);
        stubContinuationCalls.set(0);

        ApprovalResumeOutcome second = bootService(CONTINUATION_RUN_ID).applyApproval(
                new ApprovalSuspensionService.ResumeSpec(TENANT, APPROVER, true, draftId, pausedRun,
                        SESSION, "APPROVED", "同意派单", "TRC-D69-BOOT-04", "REQ-D69-BOOT-04"));
        assertEquals(ApprovalFlowEvent.DUPLICATE_REPLAYED, second.event(),
                "同一审批人的同一次裁决重投必须走 201 回显（DEC-12 甲）");
        assertEquals(0, second.stateAxisWrites(), "重复臂不得在状态轴计第二笔");
        assertEquals(0, stubContinuationCalls.get(), "统计口径：重复臂之后的续链调用数（应仍 0，不二次续跑）");
        assertEquals(ApprovalFlowEvent.DUPLICATE_REPLAYED, second.terminalEvent());
        assertEquals(1L, countOf("two_ticket_approval", "draft_id = '" + draftId + "'"),
                "统计口径：重复批准后本草稿的审批行数（uk_two_ticket_approval_key 生效）");
        WorkflowStatePO afterSecond = associationRow(draftId, first);
        assertEquals(afterFirst.getVersion(), afterSecond.getVersion(), "关联行版本必须保持");
        assertEquals(afterFirst.getState(), afterSecond.getState());
        assertEquals(1L, countOf("two_ticket_approval", "draft_id = '" + draftId + "' AND effective = 1"),
                "统计口径：生效裁决行数（终态唯一性，禁两笔 effective）");
        frame("E2E-03 重复：" + second.machineCode() + "；关联行版本保持 " + afterSecond.getVersion());
    }

    // ==================== E2E-04 无权限批准 ====================

    @Test
    @DisplayName("E2E-04 无权限批准：在册 AccessGuard 先拒，审批与恢复两侧均零行增（角色权威只有一个）")
    void unauthorizedApprovalHasNoTrace() throws Exception {
        String draftId = createDraft("SN-D69B-05");
        String pausedRun = seedPausedRow();
        // AccessPolicyService 仅在 app.access.enabled=true 时是 bean，本臂按在册夹具口径直接 new
        // （形制同 tool/ToolSurfaceFixture.java:73），保证权限闸仍走真实实现而非桩。
        AccessGuard guard = new AccessGuard(new AccessPolicyService());
        AuthContextHolder.restore(new AuthContext(REQUESTER, TENANT, "dept-d69", Set.of(),
                AuthContext.ROLE_USER));
        RetrievalException denied = assertThrows(RetrievalException.class, guard::requireAdmin);
        assertTrue(denied.getMessage().contains("管理员"), "实=" + denied.getMessage());
        // 被拒的动作不进入本代编排：库面必须一点痕迹都不留
        assertEquals("PENDING_APPROVAL", draftStatus(draftId));
        assertEquals(0L, countOf("two_ticket_approval", "draft_id = '" + draftId + "'"),
                "统计口径：越权臂后的审批行数（应为 0）");
        assertEquals(0L, countOf("two_workflow_state", "draft_id = '" + draftId + "'"),
                "统计口径：越权臂后按 draft_id 反查的状态行（应为 0，即无关联行）");
        assertEquals(WorkflowRunState.WAITING_APPROVAL.code(), stateOf(pausedRun));

        // 恢复管理员身份后再判一次本代闸：即便角色轴被误传 true，恢复臂也只对已生效裁决放行
        AuthContextHolder.restore(new AuthContext(APPROVER, TENANT, "dept-d69", Set.of(),
                AuthContext.ROLE_ADMIN));
        ApprovalResumeOutcome out = bootService(CONTINUATION_RUN_ID).applyApproval(
                new ApprovalSuspensionService.ResumeSpec(TENANT, APPROVER, true, draftId, pausedRun,
                        SESSION, "APPROVED", "同意派单", "TRC-D69-BOOT-05", "REQ-D69-BOOT-05"));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, out.event());
        assertEquals(1, stubContinuationCalls.get(),
                "统计口径：越权臂被拒后补做批准的续链调用数（前段 0，本段恰 1）");
        frame("E2E-04 越权：guard 拒后库面零增；补做批准后关联行 run="
                + ApprovalSuspensionService.associationRunIdOf(TENANT, draftId, out.approvalId()));
    }

    // ==================== E2E-05 审批过期 ====================

    @Test
    @DisplayName("E2E-05 审批过期：判 WINDOW_LAPSED，库内仍 PENDING_APPROVAL（禁写 EXPIRED），无关联行")
    void expiredApprovalStaysPending() throws Exception {
        String draftId = createDraft("SN-D69B-06");
        String pausedRun = seedPausedRow();
        // 换时钟而不改数据：TTL 取在册下限 1h，把 Clock 拨到 +12h。
        // 拨 12h 而非 2h 的依据（本轮 boot 实测）：`approve()` 用 `draft.getCreatedAt().toInstant(ZoneOffset.UTC)`
        // 把库里的本地朴素时间当 UTC 解，实机会再多出一层 +8h 偏移；拨 12h 在「偏移为 0」与
        // 「偏移 +8h」两种口径下都必然过期，避免本臂因时区口径得到假绿或假红。
        TicketApprovalService lapsed = new TicketApprovalService(draftRepository, approvalRepository,
                approvalWriter, 3_600_000L,
                Clock.fixed(Instant.now().plusSeconds(12 * 3600L), ZoneOffset.UTC));
        ApprovalSuspensionService lapsedService = new ApprovalSuspensionService(lapsed,
                stateRepository, new ApprovalFlowFixturesClockBridge(),
                (tenantId, userId, d, sessionId, associationRunId, traceId) -> "");
        ApprovalResumeOutcome out = lapsedService.applyApproval(
                new ApprovalSuspensionService.ResumeSpec(TENANT, APPROVER, true, draftId, pausedRun,
                        SESSION, "APPROVED", "同意派单", "TRC-D69-BOOT-06", "REQ-D69-BOOT-06"));
        assertEquals(ApprovalFlowEvent.WINDOW_LAPSED, out.event(), "实=" + out.machineCode());
        assertEquals(0, out.stateAxisWrites());
        assertEquals("PENDING_APPROVAL", draftStatus(draftId),
                "统计口径：过期臂后的库内草稿态（EXPIRED 是视图态，写库即缺陷）");
        // 在册 D-03：注定不生效的过期臂仍落一行 effective=0 供「谁试过」回溯，故不能断言 0 行
        assertEquals(1L, countOf("two_ticket_approval", "draft_id = '" + draftId + "'"),
                "统计口径：过期臂后的审批行数（应恰 1，且为未生效留痕行）");
        assertEquals(0L, countOf("two_ticket_approval",
                "draft_id = '" + draftId + "' AND effective = 1"),
                "统计口径：过期臂后的生效裁决行数（应为 0，这是「过期不等于批准」的库面证据）");
        assertEquals(0L, countOf("two_workflow_state", "draft_id = '" + draftId + "'"),
                "统计口径：过期臂产生的关联行数（应为 0）");
        frame("E2E-05 过期：" + out.machineCode() + "；视图态=" + out.decision().draftStatus().name());
    }

    // ==================== E2E-06 终态挂起行写前拒绝（R1 名为「恢复失败留真」） ====================

    @Test
    @DisplayName("E2E-06 挂起行已终态（R2 收紧）：写前即拒，审批行零增、草稿仍待审、终态行不被改写")
    void terminalPausedRowIsRejectedBeforeAnyApprovalWrite() throws Exception {
        String draftId = createDraft("SN-D69B-07");
        String terminalRun = seedTerminalRow();
        ApprovalResumeOutcome out = bootService("").applyApproval(
                new ApprovalSuspensionService.ResumeSpec(TENANT, APPROVER, true, draftId, terminalRun,
                        SESSION, "APPROVED", "同意派单", "TRC-D69-BOOT-07", "REQ-D69-BOOT-07"));
        assertEquals(ApprovalFlowEvent.RESUME_FAILED, out.event());
        assertEquals(0, stubContinuationCalls.get(), "统计口径：恢复失败臂的续链调用数（应为 0）");
        assertEquals(ApprovalFlowPolicy.REASON_STATE_NOT_PAUSED, out.decision().reasonCode());
        assertEquals(0, out.stateAxisWrites());
        // R1→R2 断言翻转（依任务书 P1-01 验收「Workflow 已经 SUCCEEDED ⇒ 审批写操作调用次数为 0」
        // 与 T02／T06）：R1 允许「批准先成立、恢复后失败」，真库里就会留下 APPROVED 但链未恢复的
        // 中间态——那正是本轮要修的缺陷。改后写前闸 4 直接拒绝，审批行与草稿态都不动。
        assertEquals("PENDING_APPROVAL", draftStatus(draftId),
                "统计口径：写前拒绝后的库内草稿态（R1 期望 APPROVED，R2 收紧为不动）");
        assertEquals(0L, countOf("two_ticket_approval", "draft_id = '" + draftId + "'"),
                "统计口径：终态挂起行的审批行数（R2 必须为 0；R1 为 1，属已登记的口径翻转）");
        assertEquals(WorkflowRunState.SUCCEEDED.code(), stateOf(terminalRun),
                "终态行不得被本代改写（在册终态闸是唯一依据）");
        frame("E2E-06 写前即拒（终态挂起行）：" + out.machineCode()
                + "；审批行增=0（R1→R2 翻转项）");
    }

    // ==================== 收尾 ====================

    @AfterAll
    void cleanFixtureAndProveNoCollateral() throws Exception {
        List<String> notes = new ArrayList<>();
        notes.add("本代写过的草稿 = " + WRITTEN_DRAFTS);
        notes.add("本代写过的状态行 run = " + WRITTEN_RUNS);
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            int a = s.executeUpdate("DELETE FROM two_ticket_approval WHERE tenant_id = '" + TENANT + "'");
            int d = s.executeUpdate("DELETE FROM two_ticket_draft WHERE tenant_id = '" + TENANT + "'");
            int w = s.executeUpdate("DELETE FROM two_workflow_state WHERE tenant_id = '" + TENANT + "'");
            notes.add("夹具清理 DELETE 影响行数：approval=" + a + "，draft=" + d + "，state=" + w
                    + "（口径：tenant_id = '" + TENANT + "'）");
        }
        notes.add("清理后本夹具租户三表行数 = " + countOf("two_ticket_approval",
                "tenant_id = '" + TENANT + "'") + "/" + countOf("two_ticket_draft",
                "tenant_id = '" + TENANT + "'") + "/" + countOf("two_workflow_state",
                "tenant_id = '" + TENANT + "'"));
        List<String> drifted = new ArrayList<>();
        for (Map.Entry<String, String> e : ROW_BASELINE.entrySet()) {
            String now = String.valueOf(countOf(e.getKey(), "1=1"));
            if (!now.equals(e.getValue())) {
                drifted.add(e.getKey() + ":" + e.getValue() + "->" + now);
            }
        }
        notes.add("其余 two_ 表行数漂移集 = " + drifted + "（必须空集；非空即本族串了别家的表）");
        notes.add("审批台账文件 = " + LEDGER.toAbsolutePath() + "，末态行数 = " + ledgerLines());
        notes.add("本代零建表零 ALTER：未执行任何 DDL，仅复用 D65／D67 在册行（DEC-07 甲）");
        writeEvidence(notes);
        AuthContextHolder.clear();
    }

    // ==================== 夹具与工具 ====================

    /** 经在册适配器建真草稿（建键、形态闸、落库全部走 D67 通路）。 */
    private String createDraft(String device) {
        CreateTicketDraftToolAdapter adapter =
                new CreateTicketDraftToolAdapter(draftRepository, toolProperties);
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("deviceIdentifier", device);
        args.put("faultCode", "E-412");
        args.put("symptomSummary", "主轴过热并触发停机，需生成工单");
        args.put("faultOccurredAt", Instant.now());
        List<CreateTicketDraftToolAdapter.DraftView> views = adapter.createDraft(args,
                new ToolCallContext("TRC-D69-BOOT", REQUESTER, TENANT, "USER", null,
                        "REQ-D69-BOOT", Instant.now()));
        assertEquals(1, views.size(), "统计口径：草稿视图枚数（幂等面单行）");
        String draftId = views.get(0).draftId();
        assertTrue(draftId.startsWith("DR-") && draftId.length() == 35,
                "统计口径：draftId 形态（DR- ＋ 32 hex，在册闸唯一来源）实=" + draftId);
        WRITTEN_DRAFTS.add(draftId);
        return draftId;
    }

    /** 真库挂起行：{@code CREATED@EMIT → RUNNING@EMIT → WAITING_APPROVAL@EMIT}，全部经在册闸。 */
    private String seedPausedRow() {
        return seedTo(WorkflowRunState.WAITING_APPROVAL);
    }

    /** 真库终态行（E2E-06 用）：同一条路再走到 SUCCEEDED@AUDIT。 */
    private String seedTerminalRow() {
        String runId = seedTo(WorkflowRunState.WAITING_APPROVAL);
        WorkflowStatePO current = stateRepository.findByRunId(runId).get(0);
        String key = WorkflowStateEventPolicy.keyOf(TENANT, runId, WorkflowRunState.WAITING_APPROVAL,
                WorkflowRunState.SUCCEEDED, WorkflowNode.AUDIT.code(), current.getStepSeq() + 1);
        WorkflowStatePO next = WorkflowStateMachine.apply(current, WorkflowRunState.SUCCEEDED,
                WorkflowNode.AUDIT, key, null, null, current.getVersion(), LocalDateTime.now(ZoneOffset.UTC))
                .row();
        assertTrue(stateRepository.advanceCas(next, current.getVersion()), "终态推进必须生效");
        return runId;
    }

    private String seedTo(WorkflowRunState target) {
        String runId = "WFS-" + String.format("%032x", RUN_SEQ.incrementAndGet()
                + System.identityHashCode(target) + 0x5f3759dfL);
        WorkflowStateEventPolicy.requireValidRunId(runId);
        WRITTEN_RUNS.add(runId);
        LocalDateTime start = LocalDateTime.now(ZoneOffset.UTC);
        WorkflowStatePO row = WorkflowStateMachine.open(runId, TENANT, REQUESTER, SESSION, "",
                WorkflowNode.EMIT, "TRC-D69-BOOT-SEED", WorkflowStateEventPolicy.keyOf(TENANT, runId,
                        WorkflowRunState.CREATED, WorkflowRunState.CREATED,
                        WorkflowNode.EMIT.code(), WorkflowStateRecorder.INITIAL_STEP), start).row();
        stateRepository.insert(row);
        WorkflowStatePO running = advance(row, WorkflowRunState.RUNNING, WorkflowNode.EMIT, start.plusSeconds(1));
        if (target == WorkflowRunState.RUNNING) {
            return runId;
        }
        advance(running, target, WorkflowNode.EMIT, start.plusSeconds(2));
        return runId;
    }

    private WorkflowStatePO advance(WorkflowStatePO current, WorkflowRunState to, WorkflowNode node,
                                    LocalDateTime now) {
        String key = WorkflowStateEventPolicy.keyOf(current.getTenantId(), current.getRunId(),
                WorkflowRunState.of(current.getState()), to, node.code(),
                current.getStepSeq() + 1);
        WorkflowStatePO next = WorkflowStateMachine.apply(current, to, node, key, null, null,
                current.getVersion(), now).row();
        assertTrue(stateRepository.advanceCas(next, current.getVersion()),
                "统计口径：夹具播种的 CAS 推进必须生效（实到态=" + next.getState() + "）");
        return next;
    }

    /** 按在册派生口径回读关联行（禁在测试里复制一份 id 算法）。 */
    private WorkflowStatePO associationRow(String draftId, ApprovalResumeOutcome out) {
        List<WorkflowStatePO> rows = stateRepository.findByRunId(
                ApprovalSuspensionService.associationRunIdOf(TENANT, draftId, out.approvalId()));
        assertEquals(1, rows.size(), "统计口径：关联状态行数（应恰 1）");
        WorkflowStatePO row = rows.get(0);
        assertNotNull(row.getDraftId());
        return row;
    }

    private static String stateOf(String runId) throws Exception {
        return queryOne("SELECT state FROM two_workflow_state WHERE run_id = '" + runId + "'", "state");
    }

    private static String draftStatus(String draftId) throws Exception {
        return queryOne("SELECT status FROM two_ticket_draft WHERE draft_id = '" + draftId + "'",
                "status");
    }

    private static String queryOne(String sql, String column) throws Exception {
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            return rs.next() ? rs.getString(column) : null;
        }
    }

    private static long countOf(String table, String predicate) throws Exception {
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM `" + table + "` WHERE " + predicate)) {
            return rs.next() ? rs.getLong(1) : -1L;
        }
    }

    private static List<String> twoTables() throws Exception {
        List<String> tables = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT TABLE_NAME FROM information_schema.TABLES"
                     + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME LIKE 'two\\_%'"
                     + " ORDER BY TABLE_NAME")) {
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
        }
        return tables;
    }

    private static long ledgerLines() throws Exception {
        return Files.exists(LEDGER) ? Files.readAllLines(LEDGER, StandardCharsets.UTF_8).size() : 0L;
    }

    private static String lastLedgerLine() throws Exception {
        List<String> lines = Files.readAllLines(LEDGER, StandardCharsets.UTF_8);
        assertFalse(lines.isEmpty(), "统计口径：台账行数（批准／驳回臂都应留一行）");
        return lines.get(lines.size() - 1);
    }

    private static void frame(String note) {
        FRAMES.add(note);
    }

    /** 批次标识：优先取环境变量 {@code D69_BATCH_ID}，未注入时如实写 UNKNOWN（禁默认成 true／当前批次）。 */
    private static String batchId() {
        String b = System.getenv("D69_BATCH_ID");
        return b == null || b.isBlank() ? "UNKNOWN（未注入 D69_BATCH_ID）" : b;
    }

    private static void writeEvidence(List<String> notes) {
        try {
            Files.createDirectories(EVIDENCE.getParent());
            StringBuilder sb = new StringBuilder();
            sb.append("# D69 E2E 族｜人工审批与暂停恢复真库端到端证据\n\n");
            // R2（P2-01）：证据件必须自带批次与环境，否则跨轮无法归属、null 会被读成 true。
            sb.append("- 批次 ID：`").append(batchId()).append("`\n");
            sb.append("- 门控：`D69_BOOT_RUN=").append(System.getenv("D69_BOOT_RUN"))
                    .append("`（本件仅在门为 true 时生成）\n");
            sb.append("- 生成方式：`ApprovalFlowBootTest`（门控 `D69_BOOT_RUN=true`）\n");
            sb.append("- 环境：OS Windows／JDK ").append(System.getProperty("java.version"))
                    .append("／MySQL 9.7.0（本机 127.0.0.1:3306，库 ai_db）\n");
            sb.append("- 夹具租户：`").append(TENANT).append("`；审批台账：`")
                    .append(LEDGER.toString().replace('\\', '/')).append("`\n");
            sb.append("- 覆盖表：`two_ticket_draft`／`two_ticket_approval`／`two_workflow_state`"
                    + "（本代零建表零 ALTER，DEC-07 甲）\n");
            sb.append("- 是否 Mock／是否真主链：三载体（库行／台账／日志）为<b>真库真写</b>；"
                    + "续链口为<b>计数桩</b>，真主链证据在 R2 族 E2E-12（本件不声称真主链）\n\n");
            sb.append("## 过程留痕\n\n");
            for (String f : FRAMES) {
                sb.append("- ").append(f).append("\n");
            }
            sb.append("\n## 收尾与清理\n\n");
            for (String n : notes) {
                sb.append("- ").append(n).append("\n");
            }
            sb.append("\n## 覆盖边界（避免被读成「全链路已验」）\n\n");
            sb.append("- 已验：草稿建键落库、挂起状态行、人工裁决与双载体审计、关联状态行的 "
                    + "draft_id 填充与收口、幂等重放、过期视图、恢复失败留真。\n");
            sb.append("- 未验（刻意）：批准后的续链主链真跑——boot 臂续链口为计数桩，"
                    + "真主链由 D66 的 boot 臂在册覆盖；本代只证「批准臂恰好调用一次、其余四臂 0 次」。\n");
            sb.append("- 未验（环境）：`AccessGuard` 的文档级范围校验与本主题无交叠，"
                    + "只在 E2E-04 作为角色权威出现。\n");
            Files.writeString(EVIDENCE, sb.toString().replace("\r\n", "\n"), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("E2E 证据件写入失败：" + ex, ex);
        }
    }

    /** 上下文撑位桩（形制与理由同 {@code RecoveryBootTest.RbfBootTestFixture}）。 */
    @org.springframework.boot.test.context.TestConfiguration
    static class E2eBootTestFixture {

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d69.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d69.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d69.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d69.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d69.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d69.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }
    }

    /** 时钟桥：把本代编排的 {@code now} 钉到与 {@link #Instant#now()} 同轴（过期臂需要真实时钟附近值）。 */
    private static final class ApprovalFlowFixturesClockBridge
            implements com.zl.d69.workflow.mainline.MainlineClock {

        @Override
        public LocalDateTime now() {
            return LocalDateTime.now(ZoneOffset.UTC);
        }

        @Override
        public long nanoTime() {
            return System.nanoTime();
        }
    }
}
