package com.zl.d74.workflow.acceptance;

import com.zl.d74.access.AuthContext;
import com.zl.d74.tool.ToolCatalog;
import com.zl.d74.tool.ToolCatalogLoader;
import com.zl.d74.tool.ToolInvokeService;
import com.zl.d74.tool.ToolStatus;
import com.zl.d74.tool.adapter.CreateTicketDraftToolAdapter;
import com.zl.d74.tool.approval.TicketApprovalService;
import com.zl.d74.tool.approval.TicketApprovalWriter;
import com.zl.d74.tool.audit.TicketApprovalLedger;
import com.zl.d74.tool.config.ToolProperties;
import com.zl.d74.tool.draft.TicketApprovalIdempotencyPolicy;
import com.zl.d74.tool.draft.TicketApprovalRepository;
import com.zl.d74.tool.draft.TicketDraftDecision;
import com.zl.d74.tool.draft.TicketDraftIdempotencyPolicy;
import com.zl.d74.tool.draft.TicketDraftRepository;
import com.zl.d74.tool.draft.TicketDraftStatus;
import com.zl.d74.tool.draft.TwoTicketApprovalPO;
import com.zl.d74.tool.draft.TwoTicketDraftPO;
import com.zl.d74.workflow.mainline.MainlineFixture;
import com.zl.d74.workflow.mainline.MainlineRequest;
import com.zl.d74.workflow.state.WorkflowStatePO;
import com.zl.d74.workflow.state.WorkflowStateRepository;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 阶段验收测试工装（D74 新增；DEC-03 乙 同族纪律：<b>除端口外全部真件</b>）。
 *
 * <p><b>装配三路真件</b>：主链＝{@link MainlineFixture#mainline()}（19 真件图，直接复用
 * 前代工装，同仓同代非跨仓）；工具面＝{@code new ToolInvokeService(...)} 微型装配
 * （{@code ToolSurfaceFixture.serviceWith} 同形）；审批面＝真 {@link TicketApprovalService}
 * ＋真 {@link TicketApprovalWriter} ＋固定 {@link Clock}。</p>
 *
 * <p><b>桩位（唯一两类）</b>：① 端口——{@code get_device_status}/{@code query_ticket}
 * 用可编程 executor（外部世界），{@code create_ticket_draft} 用<b>真</b>
 * {@link CreateTicketDraftToolAdapter}＋内存草稿仓（幂等/状态单调语义是真件给的）；
 * ② 库面端口——{@link MemoryDraftRepository}/{@link MemoryApprovalRepository}
 * 实现既有接口（uk 与 CAS 语义按接口注释在册形制复刻，判据由真件驱动）。</p>
 *
 * <p><b>台账落点</b>：{@code target/d74-acceptance-*.jsonl}（surefire 工作目录＝模块根，
 * 测试源码零仓外绝对路径，L0 纪律）。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
public final class StageAcceptanceFixture {

    /** 合成键前缀（本仓纪律：可识别、可按谓词清理）。 */
    public static final String SYNTH = "two-fixture-";

    /** 在册 WFS- 形制 runId 前缀（DEC-14 乙：状态轴联动唯一形制）。 */
    public static final String RUN_PREFIX = "WFS-" + SYNTH;

    // ---- 可编程端口观测 ----
    public ToolStatus deviceStatus = ToolStatus.OK;
    public boolean deviceThrows;
    public boolean deviceSleepsForTimeout;
    public final AtomicInteger deviceCalls = new AtomicInteger();
    public final AtomicInteger ticketCalls = new AtomicInteger();
    public final AtomicInteger draftAdapterCalls = new AtomicInteger();

    public final MainlineFixture mainlineFixture;
    public final MemoryDraftRepository drafts = new MemoryDraftRepository();
    public final MemoryApprovalRepository approvals = new MemoryApprovalRepository();
    public final WorkflowStateRepository states;
    public final TicketApprovalService approvalService;
    public final ToolInvokeService tools;
    public final WorkflowStageAcceptanceService acceptance;
    public final Path approvalLedgerFile;

    public StageAcceptanceFixture() {
        this.mainlineFixture = new MainlineFixture();
        this.mainlineFixture.withDefaultHits();
        this.states = mainlineFixture.stateRepository;

        this.approvalLedgerFile = Paths.get("target", "d74-acceptance-approval.jsonl");
        TicketApprovalWriter writer = new TicketApprovalWriter(drafts, approvals,
                new TicketApprovalLedger(approvalLedgerFile));
        this.approvalService = new TicketApprovalService(drafts, approvals, writer,
                86_400_000L, Clock.fixed(Instant.parse("2026-12-27T08:00:00Z"),
                        ZoneOffset.UTC));

        // ---- 工具面：真 catalog（写面三闸全开）+ 全工具 executor 装配 ----
        ToolProperties properties = new ToolProperties();
        properties.setEnabled(true);
        properties.setAllowWrite(true);
        properties.setWriteAllowedTools(List.of(CreateTicketDraftToolAdapter.TOOL_NAME));
        ToolCatalog catalog = new ToolCatalog(new ToolCatalogLoader().load(), properties, false);

        CreateTicketDraftToolAdapter draftAdapter =
                new CreateTicketDraftToolAdapter(drafts, properties);
        Map<String, ToolInvokeService.ToolPortExecutor> executors = new LinkedHashMap<>();
        for (String name : catalog.names()) {
            switch (name) {
                case "get_device_status" -> executors.put(name, args -> {
                    deviceCalls.incrementAndGet();
                    if (deviceSleepsForTimeout) {
                        try {
                            Thread.sleep(3_200L);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    if (deviceThrows) {
                        throw new IllegalStateException("simulated device port failure");
                    }
                    if (deviceStatus == ToolStatus.EMPTY) {
                        return List.of();
                    }
                    return List.of(Map.of("deviceId", "DEV-D74-A", "status", "RUNNING"));
                });
                case "query_ticket" -> executors.put(name, args -> {
                    ticketCalls.incrementAndGet();
                    return List.of(Map.of("ticketRef", "CAND-0123456789ab", "state", "OPEN"));
                });
                case CreateTicketDraftToolAdapter.TOOL_NAME -> executors.put(name,
                        new ToolInvokeService.ToolPortExecutor() {
                            @Override
                            public List<?> execute(Map<String, Object> args) {
                                // 单参面不可达：ToolInvokeService 经带 ctx 的一等面调用（L69 注释在册）；
                                // 若被单参面触达即身份缺席路径，草稿适配器会以 IDENTITY 闸拒。
                                throw new IllegalStateException("D74ACC_FIXTURE_CTX_REQUIRED");
                            }

                            @Override
                            public List<?> execute(Map<String, Object> args,
                                                   com.zl.d74.tool.ToolCallContext ctx) {
                                draftAdapterCalls.incrementAndGet();
                                return draftAdapter.createDraft(args, ctx);
                            }
                        });
                default -> executors.put(name, args -> List.of());
            }
        }
        this.tools = ToolSurfaceAccess.serviceWith(catalog, executors,
                "d74-acceptance-tool-ledger.jsonl");

        this.acceptance = new WorkflowStageAcceptanceService(
                mainlineFixture.mainline(), tools, approvalService,
                drafts, approvals, states);
    }

    /** 正向入参（六步全链共用；faultOccurredAt 走 schema 在册键）。 */
    public WorkflowStageAcceptanceService.AcceptanceInputs inputs(String tag) {
        if (tag == null || tag.isBlank()) {
            throw new IllegalArgumentException("D74ACC_FIXTURE_TAG_REQUIRED");
        }
        return new WorkflowStageAcceptanceService.AcceptanceInputs(
                runIdOf(tag),
                SYNTH + "t1", SYNTH + "u1", SYNTH + "owner1",
                MainlineRequest.NO_SESSION, "trace-d74acc-" + tag,
                MainlineFixture.SCENE,
                MainlineFixture.MSG_FULL,
                "DEV-D74-A", "E-412", "2026-12-26T09:30:00Z",
                "主轴温度持续高于阈值，冷却回路疑似失效",
                SYNTH + "approver", "已复核证据链，同意派单");
    }

    /**
     * 合 {@code WorkflowStateEventPolicy.RUN_ID_PATTERN} 权威形制（{@code WFS-}＋32 位小写
     * hex）的确定性 runId——实测教训：{@code WFS-two-fixture-x} 尾巴含非 hex 字符即被
     * pattern 拒，状态轴静默不联动（stateRows=0）。tag→SHA-256 前 16 字节，可重算。
     */
    public static String runIdOf(String tag) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(("two-fixture-run:" + tag).getBytes(
                            java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("WFS-");
            for (int i = 0; i < 16; i++) {
                sb.append(Character.forDigit((d[i] >> 4) & 0xF, 16));
                sb.append(Character.forDigit(d[i] & 0xF, 16));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    /** 状态轴当前位（最新行）；空链返回 {@code null}。 */
    public WorkflowStatePO lastState(String runId) {
        List<WorkflowStatePO> rows = states.findByRunId(runId);
        return rows.isEmpty() ? null : rows.get(rows.size() - 1);
    }

    public static final class MemoryDraftRepository implements TicketDraftRepository {

        private final Map<String, TwoTicketDraftPO> rows = new LinkedHashMap<>();

        @Override
        public synchronized TwoTicketDraftPO findByKey(String idempotencyKey) {
            return idempotencyKey == null ? null : rows.get(idempotencyKey);
        }

        @Override
        public synchronized TicketDraftDecision insertReturningExisting(TwoTicketDraftPO po) {
            String key = po.getIdempotencyKey();
            TwoTicketDraftPO existing = rows.get(key);
            if (existing != null) {
                // uk 命中：回读同一 draftId 的 reused 判定（§6.3 在册：重复不是失败）
                return TicketDraftDecision.reused(existing.getDraftId(), "DR-");
            }
            po.setCreatedAt(LocalDateTime.ofInstant(
                    Instant.parse("2026-12-27T07:00:00Z"), ZoneOffset.UTC));
            rows.put(key, po);
            return TicketDraftDecision.created(po.getDraftId(), "DR-");
        }

        @Override
        public synchronized long countByKey(String idempotencyKey) {
            return rows.containsKey(idempotencyKey) ? 1 : 0;
        }

        @Override
        public synchronized int updateStatusIfPending(String draftId, String tenantId,
                                                       TicketDraftStatus target) {
            TwoTicketDraftPO row = rows.get(draftId);
            if (row == null || !row.getTenantId().equals(tenantId)
                    || !TicketDraftStatus.PENDING_APPROVAL.name().equals(row.getStatus())) {
                return 0;
            }
            row.setStatus(target.name());
            return 1;
        }

        public synchronized long totalRows() {
            return rows.size();
        }
    }

    public static final class MemoryApprovalRepository implements TicketApprovalRepository {

        private final Map<String, TwoTicketApprovalPO> byKey = new LinkedHashMap<>();
        private final List<TwoTicketApprovalPO> appended = new ArrayList<>();

        @Override
        public synchronized int insert(TwoTicketApprovalPO po) {
            if (po.getIdempotencyKey() != null && byKey.containsKey(po.getIdempotencyKey())) {
                throw new org.springframework.dao.DuplicateKeyException(
                        "duplicated approval key（内存 uk 复刻）");
            }
            byKey.put(po.getIdempotencyKey(), po);
            appended.add(po);
            return 1;
        }

        @Override
        public synchronized TwoTicketApprovalPO findByKey(String idempotencyKey) {
            return idempotencyKey == null ? null : byKey.get(idempotencyKey);
        }

        @Override
        public synchronized long countByKey(String idempotencyKey) {
            return byKey.containsKey(idempotencyKey) ? 1 : 0;
        }

        @Override
        public synchronized List<TwoTicketApprovalPO> findByDraftId(String tenantId,
                                                                    String draftId) {
            List<TwoTicketApprovalPO> out = new ArrayList<>();
            for (TwoTicketApprovalPO po : appended) {
                if (java.util.Objects.equals(po.getTenantId(), tenantId)
                        && java.util.Objects.equals(po.getDraftId(), draftId)) {
                    out.add(po);
                }
            }
            return out;
        }

        @Override
        public synchronized TwoTicketApprovalPO findLatestEffectiveByDraft(String tenantId,
                                                                           String draftId) {
            TwoTicketApprovalPO latest = null;
            for (TwoTicketApprovalPO po : findByDraftId(tenantId, draftId)) {
                if (Boolean.TRUE.equals(po.getEffective())) {
                    latest = po;
                }
            }
            return latest;
        }

        public synchronized long totalRows() {
            return appended.size();
        }
    }

    /**
     * {@code ToolSurfaceFixture#serviceWith} 的合法复用通道。
     *
     * <p>该夹具在 {@code com.zl.d74.tool} 包，其 {@code serviceWith} 为 public static，
     * 直接调用即可，无需反射；本方法只做一层转发以集中登记"验收工装依赖工具面夹具"
     * 这一事实（守卫扫描按本类名即可见）。</p>
     */
    private static final class ToolSurfaceAccess {
        static ToolInvokeService serviceWith(ToolCatalog catalog,
                                             Map<String, ToolInvokeService.ToolPortExecutor> executors,
                                             String ledgerName) {
            return com.zl.d74.tool.ToolSurfaceFixture.serviceWith(catalog, executors, true,
                    ledgerName);
        }
    }

    /** 便捷：可信 ADMIN 身份登录（审批链与写面的身份前提）。 */
    public static AuthContext adminContext() {
        return new AuthContext(SYNTH + "approver", SYNTH + "t1", SYNTH + "d1",
                java.util.Set.of("DEV-D74-A", "DEV-D74-B"), AuthContext.ROLE_ADMIN);
    }

    /** 便捷：普通 USER 身份（越权臂用）。 */
    public static AuthContext userContext() {
        return new AuthContext(SYNTH + "u1", SYNTH + "t1", SYNTH + "d1",
                java.util.Set.of("DEV-D74-A"), AuthContext.ROLE_USER);
    }

    /** 登录（测试侧唯一合法通道＝AuthContextHolder.restore，沿工具面夹具纪律）。 */
    public void signInAsAdmin() {
        com.zl.d74.tool.ToolSurfaceFixture.signIn(adminContext());
    }

    public void signInAsUser() {
        com.zl.d74.tool.ToolSurfaceFixture.signIn(userContext());
    }

    public void signOut() {
        com.zl.d74.tool.ToolSurfaceFixture.signOut();
    }

    /** 在册审批幂等键现算（步⑥对账 approvalRows 用；键派生单点在 Policy）。 */
    public static String approvalKey(String tenantId, String approverUserId,
                                     String draftId, String decision) {
        return TicketApprovalIdempotencyPolicy.keyOf(tenantId, approverUserId, draftId,
                TicketApprovalIdempotencyPolicy.decisionOf(decision));
    }
}
