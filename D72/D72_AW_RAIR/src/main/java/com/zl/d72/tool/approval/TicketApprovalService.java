package com.zl.d72.tool.approval;

import com.zl.d72.common.ResultCode;
import com.zl.d72.tool.approval.ApprovalAuditUnavailableException;
import com.zl.d72.tool.approval.TicketApprovalResult;
import com.zl.d72.tool.approval.TicketApprovalWriter;
import com.zl.d72.tool.draft.TicketApprovalIdempotencyPolicy;
import com.zl.d72.tool.draft.TicketApprovalRepository;
import com.zl.d72.tool.draft.TicketDraftExpiryPolicy;
import com.zl.d72.tool.draft.TicketDraftRepository;
import com.zl.d72.tool.draft.TicketDraftStatus;
import com.zl.d72.tool.draft.TwoTicketApprovalPO;
import com.zl.d72.tool.draft.TwoTicketDraftPO;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 人工审批编排（任务书 §11 A9；「这条命令只有人能让它发生」的服务侧落点）。
 *
 * <p><b>身份边界（I2）</b>：{@code tenantId}/{@code approverUserId} 只能由
 * controller 从服务端 {@code AuthContext} 传入——本类没有任何从请求体取身份的通路，
 * 自报 {@code role/approverUserId/tenantId/actor} 在 controller 入参白名单即拒。</p>
 *
 * <p><b>时钟纪律（§5.3/死路 5）</b>：持 {@code Clock} 字段，默认
 * {@code Clock.systemUTC()}，测试经构造注入固定 Clock；方法体内零
 * {@code Instant.now()} 直调（一律 {@code clock.instant()}）。</p>
 *
 * <p><b>时间轴口径（死路 4 的显式裁决）</b>：{@code created_at DATETIME(6)} 无时区语义，
 * 统一按 <b>UTC</b> 解释（{@code toInstant(ZoneOffset.UTC)}）——与
 * {@code TicketDraftIdempotencyPolicy.parseInstantOrNull}「无偏移按 UTC 解析」的全仓
 * 权威同构，可重算；{@code decided_at} 写入同为 UTC 轴。服务器本地时区不参与任何判定。</p>
 *
 * <p><b>跨租户同型（D-05/I7）</b>：查回的行做 Java 层租户比对，不匹配与不存在走同一
 * 返回体（4042 同文案），泄露面为零；代价（运维定位变难）按任务书要求申报入文档 2。</p>
 */
@Service
public class TicketApprovalService {

    private static final Logger LOG = LoggerFactory.getLogger(TicketApprovalService.class);

    private final TicketDraftRepository draftRepository;
    private final TicketApprovalRepository approvalRepository;
    private final TicketApprovalWriter writer;
    private final long ttlMillis;
    private final Clock clock;

    public TicketApprovalService(TicketDraftRepository draftRepository,
                                 TicketApprovalRepository approvalRepository,
                                 TicketApprovalWriter writer,
                                 @Value("${app.tool.ticket-approval-ttl-millis:"
                                         + TicketDraftExpiryPolicy.TTL_DEFAULT_MILLIS + "}")
                                 long ttlMillis,
                                 Clock approvalClock) {
        this.draftRepository = draftRepository;
        this.approvalRepository = approvalRepository;
        this.writer = writer;
        this.ttlMillis = ttlMillis;
        this.clock = approvalClock;
    }

    /** TTL 越界即启动失败（fail-closed，对齐 §5.3「禁静默回落」——不依赖 app.tool.enabled）。 */
    @PostConstruct
    void validateTtl() {
        if (ttlMillis < TicketDraftExpiryPolicy.TTL_MIN_MILLIS
                || ttlMillis > TicketDraftExpiryPolicy.TTL_MAX_MILLIS) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: 审批 TTL 越界（实测=" + ttlMillis
                    + "，合法 3600000..604800000 ms）");
        }
    }

    public long ttlMillis() {
        return ttlMillis;
    }

    /**
     * 审批主流程（返回态映射 §6.3 九行表；业务码即 L0 判据，四码不互洗）。
     *
     * @param tenantId       AuthContext.tenantId（可信轴）
     * @param approverUserId AuthContext.userId（可信轴；本方法签名里没有 body 来源）
     * @param draftId        path 变量（形态已由 controller 校验，此处二次防御）
     * @param decisionRaw    body.decision 原文
     * @param comment        body.comment（可 null）
     */
    public TicketApprovalResult approve(String tenantId, String approverUserId, String draftId,
                                        String decisionRaw, String comment,
                                        String traceId, String requestId) {
        TicketDraftStatus decision;
        String key;
        String approvalId;
        try {
            decision = TicketApprovalIdempotencyPolicy.decisionOf(decisionRaw);
            TicketApprovalIdempotencyPolicy.validateComment(comment, decision);
            key = TicketApprovalIdempotencyPolicy.keyOf(tenantId, approverUserId, draftId, decision);
            approvalId = TicketApprovalIdempotencyPolicy.approvalIdOf(key);
        } catch (IllegalArgumentException e) {
            return result(ResultCode.APPROVAL_ARGS_INVALID, null, draftId, null, traceId, requestId,
                    false, e.getMessage());
        }

        // draftId 与幂等键同值（D51 §7.4 注 2 口径）→ 按草稿键列检索即精确定位
        TwoTicketDraftPO draft = draftRepository.findByKey(draftId);
        if (draft == null || !draft.getTenantId().equals(tenantId)) {
            // 不存在与跨租户同型同码（D-05）；日志只打观测轴，禁打他租户字段值
            LOG.info("ticket-approval 草稿不可见 draftId={} tenant轴匹配={} trace={}",
                    draftId, draft != null, traceId);
            return result(ResultCode.APPROVAL_DRAFT_NOT_FOUND, null, draftId, null, traceId,
                    requestId, false, null);
        }

        TicketDraftStatus stored = parseStored(draft.getStatus());
        Instant now = clock.instant();
        Instant createdAt = draft.getCreatedAt().toInstant(ZoneOffset.UTC);
        Instant deadline = TicketDraftExpiryPolicy.deadlineOf(createdAt, ttlMillis);
        String viewStatus = TicketDraftExpiryPolicy
                .viewStatusOf(stored, now, createdAt, ttlMillis).name();

        // 重放判定（先于一切写路径；§6.3 第 2 行 L0——命中即回显历史结论，绝不重执行 CAS）
        TwoTicketApprovalPO replay = approvalRepository.findByKey(key);
        if (replay != null) {
            ResultCode replayCode = Boolean.TRUE.equals(replay.getEffective())
                    ? ResultCode.APPROVAL_IDEMPOTENT_REPLAY
                    : (Boolean.TRUE.equals(replay.getExpiredAtApply())
                            ? ResultCode.APPROVAL_TICKET_EXPIRED
                            : ResultCode.APPROVAL_ALREADY_DECIDED);
            return new TicketApprovalResult(replayCode, replay.getApprovalId(), draftId,
                    draft.getStatus(), viewStatus, deadline.toString(),
                    Boolean.TRUE.equals(replay.getEffective()), traceId, requestId);
        }

        try {
            boolean expiredApply = stored == TicketDraftStatus.PENDING_APPROVAL
                    && !TicketDraftExpiryPolicy.approvable(stored, now, createdAt, ttlMillis);
            if (stored == TicketDraftStatus.PENDING_APPROVAL && !expiredApply) {
                boolean effective = writer.persist(draft, key, approvalId, approverUserId,
                        decision, comment, ttlMillis, now, true, false, traceId, requestId);
                return new TicketApprovalResult(
                        effective ? ResultCode.SUCCESS : ResultCode.APPROVAL_ALREADY_DECIDED,
                        approvalId, draftId,
                        effective ? decision.name() : draft.getStatus(),
                        effective ? decision.name() : viewStatus,
                        deadline.toString(), effective, traceId, requestId);
            }
            // 注定不生效的两条败方路径（D-03：仍落 effective=false 行供「谁试过」回溯）
            boolean isExpired = expiredApply;
            writer.persist(draft, key, approvalId, approverUserId, decision, comment, ttlMillis,
                    now, false, isExpired, traceId, requestId);
            return new TicketApprovalResult(
                    isExpired ? ResultCode.APPROVAL_TICKET_EXPIRED
                            : ResultCode.APPROVAL_ALREADY_DECIDED,
                    approvalId, draftId, draft.getStatus(), viewStatus, deadline.toString(),
                    false, traceId, requestId);
        } catch (ApprovalAuditUnavailableException e) {
            LOG.error("ticket-approval 审计 fail-closed trace={} request={}（审批已回滚）",
                    traceId, requestId, e);
            return result(ResultCode.APPROVAL_AUDIT_UNAVAILABLE, null, draftId, null, traceId,
                    requestId, false, null);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // 同键并发双双穿过 replay 检查 → uk 挡下第二条（预期保护路径）→ 回读回显重放
            TwoTicketApprovalPO back = approvalRepository.findByKey(key);
            LOG.info("ticket-approval 撞审批 uk（同键并发，属预期）draftId={} 回读命中={} trace={}",
                    draftId, back != null, traceId);
            if (back == null) {
                return result(ResultCode.APPROVAL_IDEMPOTENCY_CONFLICT, null, draftId, null,
                        traceId, requestId, false, null);
            }
            boolean eff = Boolean.TRUE.equals(back.getEffective());
            return new TicketApprovalResult(eff ? ResultCode.APPROVAL_IDEMPOTENT_REPLAY
                            : ResultCode.APPROVAL_ALREADY_DECIDED,
                    back.getApprovalId(), draftId, draft.getStatus(), viewStatus,
                    deadline.toString(), eff, traceId, requestId);
        }
    }

    /** GET approval：当前态视图 + 生效裁决摘要（只读面，无事务，四态字段齐）。 */
    public TicketApprovalResult view(String tenantId, String draftId,
                                     String traceId, String requestId) {
        TwoTicketDraftPO draft = draftRepository.findByKey(draftId);
        if (draft == null || !draft.getTenantId().equals(tenantId)) {
            return result(ResultCode.APPROVAL_DRAFT_NOT_FOUND, null, draftId, null, traceId,
                    requestId, false, null);
        }
        TicketDraftStatus stored = parseStored(draft.getStatus());
        Instant now = clock.instant();
        Instant createdAt = draft.getCreatedAt().toInstant(ZoneOffset.UTC);
        Instant deadline = TicketDraftExpiryPolicy.deadlineOf(createdAt, ttlMillis);
        TwoTicketApprovalPO effective = approvalRepository.findLatestEffectiveByDraft(
                tenantId, draftId);
        return new TicketApprovalResult(ResultCode.SUCCESS,
                effective == null ? null : effective.getApprovalId(), draftId,
                stored.name(),
                TicketDraftExpiryPolicy.viewStatusOf(stored, now, createdAt, ttlMillis).name(),
                deadline.toString(), effective != null, traceId, requestId);
    }

    /** GET audit-trail：租户内审批链（只追加全量；comment 原文仅 ADMIN 可见，JSONL 载体只存摘要）。 */
    public List<Map<String, Object>> auditTrail(String tenantId, String draftId) {
        return approvalRepository.findByDraftId(tenantId, draftId).stream()
                .map(TicketApprovalService::trailRow)
                .toList();
    }

    /** 审批链可审计字段视图（18 列全外显，时间 ISO 化；空值原样空串/ null 保持）。 */
    private static Map<String, Object> trailRow(TwoTicketApprovalPO po) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("approvalId", po.getApprovalId());
        m.put("draftId", po.getDraftId());
        m.put("decision", po.getDecision());
        m.put("comment", po.getComment());
        m.put("approverUserId", po.getApproverUserId());
        m.put("approverRole", po.getApproverRole());
        m.put("statusBefore", po.getStatusBefore());
        m.put("statusAfter", po.getStatusAfter());
        m.put("effective", po.getEffective());
        m.put("expiredAtApply", po.getExpiredAtApply());
        m.put("ttlMillis", po.getTtlMillis());
        m.put("draftCreatedAt", po.getDraftCreatedAt() == null ? null
                : po.getDraftCreatedAt().toInstant(ZoneOffset.UTC).toString());
        m.put("decidedAt", po.getDecidedAt() == null ? null
                : po.getDecidedAt().toInstant(ZoneOffset.UTC).toString());
        m.put("traceId", po.getTraceId());
        m.put("requestId", po.getRequestId());
        return m;
    }

    /** 库内态解析：脏值（历史行/人工改库）按不可判处理，禁猜测映射。 */
    private static TicketDraftStatus parseStored(String raw) {
        try {
            return TicketDraftStatus.valueOf(raw);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("TICKET_APPROVAL_STATE_UNKNOWN: 库内态越界: " + raw, e);
        }
    }

    private static TicketApprovalResult result(ResultCode code, String approvalId, String draftId,
                                               String storedStatus, String traceId, String requestId,
                                               boolean effective, String ignoredDetail) {
        return new TicketApprovalResult(code, approvalId, draftId,
                storedStatus, storedStatus == null ? null : storedStatus,
                null, effective, traceId, requestId);
    }
}
