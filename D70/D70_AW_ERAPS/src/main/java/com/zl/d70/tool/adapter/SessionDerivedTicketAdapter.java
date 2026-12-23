package com.zl.d70.tool.adapter;

import com.zl.d70.access.AuthContext;
import com.zl.d70.access.AuthContextHolder;
import com.zl.d70.common.ResultCode;
import com.zl.d70.equipment.EquipmentClarificationPolicy;
import com.zl.d70.equipment.EquipmentFacts;
import com.zl.d70.equipment.EquipmentInformationExtractor;
import com.zl.d70.equipment.model.EquipmentTicketCandidate;
import com.zl.d70.history.ChatHistoryService;
import com.zl.d70.history.model.ChatSession;
import com.zl.d70.history.model.HistoryMessage;
import com.zl.d70.knowledge.retrieval.RetrievalException;
import com.zl.d70.rag.support.CitationText;
import com.zl.d70.tool.ToolCallContext;
import com.zl.d70.tool.audit.ToolCallLedger;
import com.zl.d70.tool.port.DataUnavailableException;
import com.zl.d70.tool.port.SessionEquipmentFactReader;
import com.zl.d70.tool.port.TicketDetailPort;
import com.zl.d70.tool.port.TicketQueryPort;
import com.zl.d70.tool.port.model.EquipmentFactSource;
import com.zl.d70.tool.port.model.TicketDetailArgs;
import com.zl.d70.tool.port.model.TicketDetailView;
import com.zl.d70.tool.port.model.TicketQueryArgs;
import com.zl.d70.tool.port.model.TicketView;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * 会话派生工单适配器（核心：query_ticket 由恒 UNAVAILABLE 升为 SESSION_DERIVED，
 * 兼实现净新增的 {@link TicketDetailPort}）。
 *
 * <p>数据流（任务书 §7.2）：ctx.actorUserId → {@link SessionEquipmentFactReader}
 * 只读回会话用户消息 → 复用 {@link EquipmentInformationExtractor} +
 * {@link EquipmentClarificationPolicy} + {@code EquipmentCandidateExtractor}
 * 三段真实派生链 → {@code EquipmentTicketCandidate}（candidateOnly 恒 true）→
 * 视图白名单映射。工单主数据在本仓不存在（F05/F06）——本类只出"对话候选"，
 * KP2 三处口径（catalog/schema/@Tool description）一致声明。</p>
 *
 * <p>ticketRef 派生结构（D-02/D-04，非业务工单号）：
 * {@code "CAND-" + sha256Hex(actorUserId)[0..4) + sha256Hex(actor|device|fault)[0..8)}。
 * 前 4 位 ownerTag 使详情回读可判"引用是否属于当前身份的派生 namespace"——
 * 非本人 → {@code IllegalArgumentException}（与 requireOwnedSession"不存在/无权
 * 同一异常"同型，F10）→ 桥 {@code RetrievalException(AUTH_FORBIDDEN)} →
 * service 映射 TOOL_DENIED_SCOPE（get_ticket_detail 非硬编码名单成员，天然落
 * default 分支，H3 未动）；ownerTag 属本人但内容无候选 → 空列表（TOOL_EMPTY）。
 * 两态数据面同型（items=[]/totalCount=0），KP3 不泄露存在性。</p>
 *
 * <p>权限纪律（KP1/H4）：本类零权限码、零角色判定——身份只来自服务端 ctx，
 * 拒绝语义全部经既有异常通道交 G3/service 映射。</p>
 */
public class SessionDerivedTicketAdapter implements TicketQueryPort, TicketDetailPort {

    public static final String REF_PREFIX = "CAND-";
    public static final int OWNER_TAG_LEN = 4;
    public static final int CONTENT_TAG_LEN = 8;
    /** KP5：详情面截断权威同 D47——CitationText.excerpt(…, 200)。 */
    static final int EXCERPT_MAX = 200;
    static final int SYMPTOM_LIST_MAX = 5;

    private final SessionEquipmentFactReader factReader;
    private final org.springframework.beans.factory.ObjectProvider<ChatHistoryService> historyProvider;
    private final EquipmentInformationExtractor informationExtractor;
    private final EquipmentClarificationPolicy clarificationPolicy;
    private final com.zl.d70.equipment.EquipmentCandidateExtractor candidateExtractor;

    public SessionDerivedTicketAdapter(SessionEquipmentFactReader factReader,
                                       org.springframework.beans.factory.ObjectProvider<ChatHistoryService> historyProvider,
                                       EquipmentInformationExtractor informationExtractor,
                                       EquipmentClarificationPolicy clarificationPolicy,
                                       com.zl.d70.equipment.EquipmentCandidateExtractor candidateExtractor) {
        this.factReader = java.util.Objects.requireNonNull(factReader, "factReader 必需（fail-fast，R02/D-47R2-01 同纪律）");
        this.historyProvider = java.util.Objects.requireNonNull(historyProvider, "historyProvider 必需");
        this.informationExtractor = java.util.Objects.requireNonNull(informationExtractor, "informationExtractor 必需");
        this.clarificationPolicy = java.util.Objects.requireNonNull(clarificationPolicy, "clarificationPolicy 必需");
        this.candidateExtractor = java.util.Objects.requireNonNull(candidateExtractor, "candidateExtractor 必需");
    }

    // ==================== 搜索面（query_ticket = searchTickets 承载，D-01） ====================

    @Override
    public List<TicketView> queryTicket(TicketQueryArgs args) {
        return queryTicket(args, currentContext()); // D45 兼容面：ThreadLocal 现取
    }

    public List<TicketView> queryTicket(TicketQueryArgs args, ToolCallContext ctx) {
        requireCtx(ctx);
        List<TicketView> views = new ArrayList<>();
        for (EquipmentTicketCandidate candidate : deriveCandidates(ctx.actorUserId())) {
            if (!argMatches(args, candidate)) {
                continue;
            }
            views.add(new TicketView(
                    refOf(ctx.actorUserId(), candidate),
                    candidate.deviceIdentifier(),
                    candidate.faultCode(),
                    candidate.ticketCategory().name(),
                    statusNote(candidate.candidateStatus().name()),
                    lastUserMessageTimeIso(ctx.actorUserId())));
        }
        return List.copyOf(views);
    }

    /** 入参过滤（XOR 已在 G1 保证恰一）：给出侧精确等值；category 受控枚举匹配。 */
    private static boolean argMatches(TicketQueryArgs args, EquipmentTicketCandidate candidate) {
        if (args.deviceIdentifier() != null && !args.deviceIdentifier().isBlank()
                && !args.deviceIdentifier().equals(candidate.deviceIdentifier())) {
            return false;
        }
        if (args.faultCode() != null && !args.faultCode().isBlank()
                && !args.faultCode().equals(candidate.faultCode())) {
            return false;
        }
        return args.category() == null || args.category().isBlank()
                || args.category().equals(candidate.ticketCategory().name());
    }

    // ==================== 详情面（get_ticket_detail，D-04 归属轴） ====================

    @Override
    public List<TicketDetailView> getTicketDetail(TicketDetailArgs args, ToolCallContext ctx) {
        requireCtx(ctx);
        String ref = args.ticketRef() == null ? "" : args.ticketRef();
        // G1 schema pattern 已保证 ^CAND-[0-9a-f]{12}$；此处仅归属 namespace 比较——
        // 非本人派生形态：抛与 requireOwnedSession/requireDocumentVisible 同码同型异常
        // （AUTH_FORBIDDEN→service mapAuthDeniedCode default→TOOL_DENIED_SCOPE，D-04/H3；
        // 裸 IllegalArgumentException 会落 UPSTREAM_ERROR 错码，R01 自查修正）。
        if (ref.length() != REF_PREFIX.length() + OWNER_TAG_LEN + CONTENT_TAG_LEN
                || !ref.startsWith(REF_PREFIX)
                || !ref.substring(REF_PREFIX.length(), REF_PREFIX.length() + OWNER_TAG_LEN)
                        .equals(ownerTag(ctx.actorUserId()))) {
            throw new RetrievalException(ResultCode.PARAM_INVALID, "无权访问该资源",
                    "AUTH_FORBIDDEN");
        }
        for (EquipmentTicketCandidate candidate : deriveCandidates(ctx.actorUserId())) {
            if (ref.equals(refOf(ctx.actorUserId(), candidate))) {
                return List.of(toDetailView(ref, candidate, ctx.actorUserId()));
            }
        }
        return List.of(); // ownerTag 属本人而无候选=合法缺席（EMPTY，与 DENIED 数据面同型）
    }

    // ==================== 派生 seam（生产单条；测试子类覆写注入合成多候选，D-06） ====================

    /**
     * 生产实现：聚合读最新会话 → 三段真实派生链 → 恒 ≤1 条候选（F07 每轮重算不累积）。
     * 异常桥接与 SessionDerivedEquipmentAdapter 完全同型（KP4 分码不混用）。
     */
    protected List<EquipmentTicketCandidate> deriveCandidates(String actorUserId) {
        EquipmentFactSource source;
        try {
            source = factReader.readFacts(actorUserId, null);
        } catch (DataUnavailableException e) {
            throw e; // KP4：历史层不可达 ≠ EMPTY → UNSUPPORTED 通道
        } catch (IllegalArgumentException e) {
            throw new RetrievalException(ResultCode.PARAM_INVALID, "无权访问该资源", "AUTH_FORBIDDEN");
        } catch (IOException e) {
            throw new IllegalStateException("会话事实读取 IO 失败", e); // service→UPSTREAM_ERROR
        }
        if (!source.hasMessages()) {
            return List.of(); // 无会话/无用户消息=无候选（EMPTY 诚实口径）
        }
        EquipmentFacts facts = informationExtractor.extract(source.userMessages());
        if (!facts.hasDeviceIdentity() && !facts.hasSymptoms()) {
            return List.of(); // 无任何可派生线索：诚实空，禁造零候选行
        }
        EquipmentClarificationPolicy.Assessment assessment = clarificationPolicy.assess(facts);
        return List.of(candidateExtractor.extract(facts, assessment, source.userMessages().size()));
    }

    // ==================== ticketRef 派生（D-02，禁业务工单号/禁 now 兜底） ====================

    public static String ownerTag(String actorUserId) {
        return ToolCallLedger.sha256Hex(actorUserId).substring(0, OWNER_TAG_LEN);
    }

    public static String refOf(String actorUserId, EquipmentTicketCandidate candidate) {
        String content = actorUserId + "|" + nz(candidate.deviceIdentifier())
                + "|" + nz(candidate.faultCode());
        return REF_PREFIX + ownerTag(actorUserId)
                + ToolCallLedger.sha256Hex(content).substring(0, CONTENT_TAG_LEN);
    }

    private static String nz(String v) {
        return v == null ? "" : v;
    }

    // ==================== 视图映射（KP5 白名单执行点） ====================

    private TicketDetailView toDetailView(String ref, EquipmentTicketCandidate candidate,
                                          String actorUserId) {
        List<String> symptoms = new ArrayList<>();
        List<String> raw = candidate.observedSymptoms() == null
                ? List.of() : candidate.observedSymptoms();
        for (int i = 0; i < Math.min(SYMPTOM_LIST_MAX, raw.size()); i++) {
            symptoms.add(CitationText.excerpt(raw.get(i), EXCERPT_MAX));
        }
        List<String> missing = candidate.missingInformation() == null
                ? List.of() : candidate.missingInformation();
        List<String> categories = new ArrayList<>();
        for (String m : missing) {
            String category = missingCategory(m);
            if (!categories.contains(category)) {
                categories.add(category);
            }
        }
        return new TicketDetailView(
                ref,
                CitationText.excerpt(candidate.symptomSummary(), EXCERPT_MAX),
                candidate.ticketCategory().name(),
                candidate.candidateStatus().name(),
                candidate.sourceType().name(),
                candidate.deviceModel(),
                candidate.deviceIdentifier(),
                candidate.faultCode(),
                candidate.candidateOnly(), // KP2 恒 true 诚实标记必出
                List.copyOf(symptoms),
                CitationText.excerpt(candidate.uncertaintyNote(), EXCERPT_MAX),
                missing.size(),
                List.copyOf(categories),
                lastUserMessageTimeIso(actorUserId));
    }

    /** missingInformation 模板话术 → 受控类别短标签（原话术不回显，KP5）。 */
    static String missingCategory(String phrase) {
        if (phrase.contains("设备型号") || phrase.contains("身份")) {
            return "DEVICE_IDENTITY";
        }
        if (phrase.contains("现象")) {
            return "SYMPTOM";
        }
        if (phrase.contains("安全状态")) {
            return "SAFETY_STATE";
        }
        if (phrase.contains("故障码")) {
            return "FAULT_CODE";
        }
        return "OTHER";
    }

    /** D-02 中文口径（禁工单状态机）：两值受控映射，其余原样带 candidate 前缀防冒充。 */
    static String statusNote(String candidateStatus) {
        return switch (candidateStatus) {
            case "CANDIDATE" -> "候选可提交（非正式工单）";
            case "NEEDS_CLARIFICATION" -> "待澄清（非正式工单）";
            default -> "候选未知状态:" + candidateStatus;
        };
    }

    /**
     * updatedAt（D-02）：最近一条参与派生的用户消息真实时间（ISO-8601），不可得如实
     * null——禁 Instant.now() 兜底（H2）。时间面是增强字段：history 层任何故障都不
     * 影响候选主数据链（派生链与时间链解耦，防"取时间失败→整调用挂"的耦合缺陷）。
     */
    String lastUserMessageTimeIso(String actorUserId) {
        try {
            ChatHistoryService history = historyProvider.getIfAvailable();
            if (history == null) {
                return null;
            }
            List<ChatSession> sessions = history.pageSessions(actorUserId, 1, 1).records();
            if (sessions.isEmpty()) {
                return null;
            }
            return history.getContextWindow(sessions.get(0).getSessionId()).stream()
                    .filter(m -> ChatHistoryService.ROLE_USER.equals(m.getRole()))
                    .reduce((first, second) -> second) // 最后一条用户消息
                    .map(m -> m.getUpdatedAt() != null ? m.getUpdatedAt() : m.getCreatedAt())
                    .map(t -> t == null ? null
                            : t.atZone(ZoneId.systemDefault()).toInstant().toString())
                    .orElse(null);
        } catch (RuntimeException e) {
            return null; // 增强面降级（null 诚实），主链不连坐
        }
    }

    // ==================== ctx/身份 ====================

    private static void requireCtx(ToolCallContext ctx) {
        if (ctx == null || ctx.actorUserId() == null || ctx.actorUserId().isBlank()) {
            throw new RetrievalException(ResultCode.PARAM_INVALID, "缺少调用身份上下文",
                    "AUTH_CONTEXT_MISSING");
        }
    }

    /** 单参兼容面上下文（与 SessionDerivedEquipmentAdapter.currentContext 同型；public 供装配层复用）。 */
    public static ToolCallContext currentContext() {
        AuthContext auth = AuthContextHolder.get();
        if (auth == null) {
            return null;
        }
        return new ToolCallContext("NA", auth.userId(), auth.tenantId(),
                auth.isAdmin() ? "ADMIN" : "USER", null, "NA", Instant.now());
    }

    // ==================== @Tool 说明面（描述与 catalog v5/schema 四方逐字，CT 测试锁定） ====================

    @Tool(name = "query_ticket",
            description = "查询设备故障工单候选。本阶段无工单主数据：返回为服务端按当前身份会话历史重算的对话候选（SESSION_DERIVED，candidateOnly 恒 true），非正式工单、不可用于进度承诺。ticketId 为派生标识（CAND- 前缀），非业务工单号。何时用：用户询问某设备是否已整理出待提交工单候选。何时不该用：需要创建、关闭或催办正式工单（写面被结构性禁止）。")
    public List<TicketView> queryTicketTool(
            @ToolParam(required = false, description = "设备标识（与 faultCode 二选一）。安全字符集，最长 128。") String deviceIdentifier,
            @ToolParam(required = false, description = "故障码（与 deviceIdentifier 二选一）。大写字母数字与 . _ -，最长 32。") String faultCode,
            @ToolParam(required = false, description = "可选工单候选类别，取值域=TicketCategory 实测 6 值。") String category) {
        return queryTicket(new TicketQueryArgs(deviceIdentifier, faultCode, category));
    }

    @Tool(name = "get_ticket_detail",
            description = "按派生标识回读工单候选详情，与 query_ticket 返回的 CAND- 引用闭环。候选 11 字段白名单视图：症状逐条截断、缺项仅条数与类别、candidateOnly 恒 true；本阶段无工单主数据，详情来自当前身份会话重算，跨身份引用与不存在响应同型。何时用：查看候选完整症状与缺项。何时不该用：查他人会话派生的引用（必被拒）或期待工单流转信息。")
    public List<TicketDetailView> getTicketDetailTool(
            @ToolParam(description = "query_ticket 返回的派生引用，形如 CAND- 加 12 位小写十六进制。非业务工单号。") String ticketRef) {
        return getTicketDetail(new TicketDetailArgs(ticketRef), currentContext());
    }
}
