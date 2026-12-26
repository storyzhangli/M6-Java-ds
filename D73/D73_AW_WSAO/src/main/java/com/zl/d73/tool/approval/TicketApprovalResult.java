package com.zl.d73.tool.approval;

import com.zl.d73.common.ResultCode;

/**
 * 一次审批调用的终判视图（任务书 §6.3 九行表的载体，§11 A9 附属件）。
 *
 * <p>纪律：{@code code} 必须来自 §6.3 映射表且在 {@code ResultCode} 审批号段内；
 * {@code storedStatus}（库内值）与 {@code viewStatus}（派生视图）<b>必须同时携带</b>
 * （§5.3：禁只返视图态——审计方要能看到「库里其实还是 PENDING」）。</p>
 *
 * @param code        业务码（HTTP 层恒 200 + Result.code，全仓统一契约）
 * @param approvalId  本次/既有审批记录标识（未落行路径为 {@code null}）
 * @param draftId     草稿标识
 * @param storedStatus 库内态（{@code two_ticket_draft.status} 实际值）
 * @param viewStatus   视图态（过期派生，可能为 EXPIRED 而库内仍 PENDING）
 * @param deadlineIso  TTL 截止（ISO-8601，UTC 轴，可重算）
 * @param effective    本次裁决是否生效（重放路径回显历史行的 effective）
 * @param traceId      观测轴（服务端生成，不入幂等键——§13 死路 15）
 * @param requestId    观测轴（同上）
 */
public record TicketApprovalResult(
        ResultCode code,
        String approvalId,
        String draftId,
        String storedStatus,
        String viewStatus,
        String deadlineIso,
        boolean effective,
        String traceId,
        String requestId
) {
}
