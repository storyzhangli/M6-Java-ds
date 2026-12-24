package com.zl.d71.tool.approval;

/**
 * 审计载体不可用（任务书 §6.1 M3 偏离专用异常；fail-closed 语义载体）。
 *
 * <p>两种触发：① 台账 Path 写失败；②（预留）审批台账 Bean 缺失——后者在装配期由
 * controller 的「审计缺件=直接拒绝」拦截，不到运行期。抛出即回滚事务
 * （{@code TicketApprovalWriter#persist} 内抛出，{@code @Transactional} 对
 * RuntimeException 默认回滚），本次审批在 DB 与 JSONL 双载体均零行。</p>
 */
public class ApprovalAuditUnavailableException extends RuntimeException {

    public ApprovalAuditUnavailableException(String message) {
        super(message);
    }
}
