package com.zl.d73.workflow.resume;

import com.zl.d73.tool.draft.TicketApprovalRepository;
import com.zl.d73.tool.draft.TicketDraftRepository;
import com.zl.d73.tool.draft.TwoTicketApprovalPO;
import com.zl.d73.tool.draft.TwoTicketDraftPO;
import com.zl.d73.workflow.resume.ApprovalPreflightReader;

import java.util.Objects;

/**
 * {@link ApprovalPreflightReader} 的在册实现（只读复用两张既有表，<b>零新介质、零手写 SQL</b>）。
 *
 * <p><b>复用的正是审批写路径自己用的那几个读方法</b>：草稿走
 * {@code TicketDraftRepository#findByKey}（{@code draftId} 与幂等键同值，D51 §7.4 注 2 口径），
 * 历史裁决走 {@code TicketApprovalRepository#findByKey}。因此前置探询与写路径看到的
 * 是<b>同一份事实</b>，不存在「前置说没有、写的时候又撞 uk」的两套读形制。</p>
 *
 * <p><b>本件不做任何决策</b>：跨租户一律返 {@code null}（与在册 {@code approve} 的
 * D-05「不存在与跨租户同型同码」口径一致），规则解释仍集中在 {@code ApprovalFlowPolicy}。</p>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
public final class TicketApprovalPreflightReader implements ApprovalPreflightReader {

    private final TicketDraftRepository draftRepository;
    private final TicketApprovalRepository approvalRepository;

    public TicketApprovalPreflightReader(TicketDraftRepository draftRepository,
                                         TicketApprovalRepository approvalRepository) {
        if (draftRepository == null || approvalRepository == null) {
            throw new IllegalArgumentException("RS_REJECT_NULL: 草稿仓储与审批仓储二者不可为 null"
                    + "（前置校验缺任一读口即退化为四闸深度，必须在装配期显形）");
        }
        this.draftRepository = draftRepository;
        this.approvalRepository = approvalRepository;
    }

    @Override
    public DraftAxis findVisibleDraft(String tenantId, String draftId) {
        TwoTicketDraftPO draft = draftRepository.findByKey(draftId);
        if (draft == null || !Objects.equals(draft.getTenantId(), tenantId)) {
            return null;
        }
        return new DraftAxis(draft.getTenantId(), draft.getActorUserId(), draft.getStatus(),
                draft.getCreatedAt());
    }

    @Override
    public ApprovalAxis findApprovalByKey(String tenantId, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return null;
        }
        TwoTicketApprovalPO prior = approvalRepository.findByKey(idempotencyKey);
        if (prior == null || !Objects.equals(prior.getTenantId(), tenantId)) {
            return null;
        }
        return new ApprovalAxis(prior.getApprovalId(), prior.getDecision(),
                Boolean.TRUE.equals(prior.getEffective()),
                Boolean.TRUE.equals(prior.getExpiredAtApply()));
    }
}
