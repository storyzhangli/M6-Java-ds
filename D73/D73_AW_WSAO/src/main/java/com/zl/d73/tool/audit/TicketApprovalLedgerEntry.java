package com.zl.d73.tool.audit;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 审批审计 JSONL 台账行（任务书 §7.3，A11；范式对齐 {@code ToolCallLedgerEntry}，
 * 键序=列序，{@code toOrderedMap()} 单行序列化）。
 *
 * <p>列集：任务书 §7.3 建议 14 列 + 摘要 2 列（{@code commentSha256}/{@code commentLength}）
 * ＝16 列——「禁存原文 comment、存 sha256+长度」是 §7.3/D-06 的硬口径，14 列建议集不含
 * 该二列则摘要无处落地，故取并集实现（§11 回填申报）。T9b 双载体对账以本列集逐字段核。</p>
 */
public record TicketApprovalLedgerEntry(
        long ts,
        String approvalId,
        String draftId,
        String tenantId,
        String approverUserId,
        String approverRole,
        String action,
        String decision,
        boolean effective,
        boolean expiredAtApply,
        String statusBefore,
        String statusAfter,
        String commentSha256,
        int commentLength,
        String traceId,
        String requestId
) {

    /** 台账动作名（对齐 AdminAuditRow 的 action 域命名，审批链唯一值）。 */
    public static final String ACTION_TICKET_APPROVAL = "TICKET_APPROVAL";

    /** 有序 map（JSONL 单行序列化，键序=§7.3 列序+摘要列，对齐 toOrderedMap 范式 F13）。 */
    public Map<String, Object> toOrderedMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ts", ts);
        m.put("approvalId", approvalId);
        m.put("draftId", draftId);
        m.put("tenantId", tenantId);
        m.put("approverUserId", approverUserId);
        m.put("approverRole", approverRole);
        m.put("action", action);
        m.put("decision", decision);
        m.put("effective", effective);
        m.put("expiredAtApply", expiredAtApply);
        m.put("statusBefore", statusBefore);
        m.put("statusAfter", statusAfter);
        m.put("commentSha256", commentSha256);
        m.put("commentLength", commentLength);
        m.put("traceId", traceId);
        m.put("requestId", requestId);
        return m;
    }
}
