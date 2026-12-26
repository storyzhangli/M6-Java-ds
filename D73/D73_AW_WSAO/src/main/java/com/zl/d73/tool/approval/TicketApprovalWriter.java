package com.zl.d73.tool.approval;

import com.zl.d73.tool.approval.ApprovalAuditUnavailableException;
import com.zl.d73.tool.approval.TicketApprovalService;
import com.zl.d73.tool.audit.TicketApprovalLedger;
import com.zl.d73.tool.audit.TicketApprovalLedgerEntry;
import com.zl.d73.tool.audit.ToolCallLedger;
import com.zl.d73.tool.draft.TicketApprovalIdempotencyPolicy;
import com.zl.d73.tool.draft.TicketApprovalRepository;
import com.zl.d73.tool.draft.TicketDraftRepository;
import com.zl.d73.tool.draft.TicketDraftStatus;
import com.zl.d73.tool.draft.TwoTicketApprovalPO;
import com.zl.d73.tool.draft.TwoTicketDraftPO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * 审批事务段（任务书 §5.2 写序的落地件，§11 A7 事务面拆分）。
 *
 * <p><b>必须同事务</b>（§13 死路 6）：CAS 与审批行 INSERT 与台账 append 原子提交，
 * 否则出现「审批记录说批准了、草稿还是待审」的双权威分裂。台账写失败 → 抛
 * {@link ApprovalAuditUnavailableException} → 整体回滚（§6.3 第 9 行 fail-closed）。</p>
 *
 * <p>拆独立 bean 的原因：Spring 事务经代理生效，service 自调用不走代理——
 * 「预判+重放读」留在 {@link TicketApprovalService}（无事务，只读），
 * 「写段」收口到本类的 {@link #persist}（单入口，参数即事实快照）。</p>
 */
@Service
public class TicketApprovalWriter {

    private final TicketDraftRepository draftRepository;
    private final TicketApprovalRepository approvalRepository;
    private final TicketApprovalLedger ledger;

    public TicketApprovalWriter(TicketDraftRepository draftRepository,
                                TicketApprovalRepository approvalRepository,
                                TicketApprovalLedger ledger) {
        this.draftRepository = draftRepository;
        this.approvalRepository = approvalRepository;
        this.ledger = ledger;
    }

    /**
     * 写段唯一入口（同事务）。
     *
     * @param doCas          true=执行 CAS 抢审（待审且未过期路径）；false=预判已注定不生效
     *                       （他人已决/过期路径，败方行直接落，D-03 已批）
     * @param expiredAtApply 发起时已超 TTL 位（§7.2 列）
     * @return effective 位（CAS 影响行数==1）
     * @throws ApprovalAuditUnavailableException 台账 append 失败（事务回滚，审批不生效）
     */
    @Transactional
    public boolean persist(TwoTicketDraftPO draft, String idempotencyKey, String approvalId,
                           String approverUserId, TicketDraftStatus decision, String comment,
                           long ttlMillis, Instant now, boolean doCas, boolean expiredAtApply,
                           String traceId, String requestId) {
        int affected = doCas
                ? draftRepository.updateStatusIfPending(draft.getDraftId(), draft.getTenantId(), decision)
                : 0;
        boolean effective = affected == 1;

        TwoTicketApprovalPO row = new TwoTicketApprovalPO();
        row.setApprovalId(approvalId);
        row.setIdempotencyKey(idempotencyKey);
        row.setDraftId(draft.getDraftId());
        row.setTenantId(draft.getTenantId());
        row.setApproverUserId(approverUserId);
        row.setApproverRole("ADMIN");
        row.setDecision(decision.name());
        row.setComment(comment == null ? "" : comment);
        row.setStatusBefore(draft.getStatus());
        row.setStatusAfter(decision.name());
        row.setEffective(effective);
        row.setExpiredAtApply(expiredAtApply);
        row.setTtlMillis(ttlMillis);
        row.setDraftCreatedAt(draft.getCreatedAt());
        row.setDecidedAt(LocalDateTime.ofInstant(now, ZoneOffset.UTC));
        row.setTraceId(traceId);
        row.setRequestId(requestId);
        approvalRepository.insert(row);

        boolean written = ledger.write(new TicketApprovalLedgerEntry(
                now.toEpochMilli(), approvalId, draft.getDraftId(), draft.getTenantId(),
                approverUserId, "ADMIN", TicketApprovalLedgerEntry.ACTION_TICKET_APPROVAL,
                decision.name(), effective, expiredAtApply, draft.getStatus(), decision.name(),
                ToolCallLedger.sha256Hex(row.getComment()), row.getComment().length(),
                traceId, requestId));
        if (!written) {
            // 抛出即回滚：DB 审批行与 CAS 变更一并撤销——「审计不可见则审批不生效」
            throw new ApprovalAuditUnavailableException(
                    "审批台账 append 失败（路径=" + ledger.file() + "），本次审批已按 fail-closed 回滚");
        }
        return effective;
    }
}
