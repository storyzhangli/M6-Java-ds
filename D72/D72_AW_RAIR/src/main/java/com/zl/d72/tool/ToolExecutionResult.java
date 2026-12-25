package com.zl.d72.tool;

import com.zl.d72.tool.ToolReasonCode;
import com.zl.d72.tool.ToolStatus;
import com.zl.d72.tool.audit.ToolCallLedgerEntry;
import com.zl.d72.tool.config.ToolBudgetDecision;

import java.util.List;

/**
 * 工具执行结果（任务书 §6.1）。
 *
 * <p>items 为端口视图 record 的裁剪后列表（≤maxResultItems）；拒绝路径
 * items 恒为空列表（G-4"拒绝+零执行+台账"三条件之一，T-P02/03/04 断言面）。
 * totalCount 记录裁剪前命中数。</p>
 *
 * <p>（§7.2-④）：追加第 9 组件承载预算判定。<b>台账仍是 21 列</b>——
 * {@code finishSpecless} 里 entry 的构造逐列不变，本组件只进内存视图与
 * HTTP data 面（KP03：三轴只进响应视图，禁改台账列序）。</p>
 *
 * @param toolName      工具名
 * @param status        七态状态（传输层）
 * @param reasonCode    机器码（12 码，KP5 三分码）
 * @param items         结果视图（拒绝必空）
 * @param totalCount    裁剪前命中数
 * @param elapsedMillis 实际耗时
 * @param timeoutMillis 生效超时预算
 * @param auditEntry    本次调用台账行（内存镜像，与 JSONL 落盘一致）
 * @param budget        预算闸判定（放行/拒绝均非 null；NOT_EVALUATED 表示未参与判定）
 */
public record ToolExecutionResult(
        String toolName,
        ToolStatus status,
        ToolReasonCode reasonCode,
        List<?> items,
        int totalCount,
        long elapsedMillis,
        int timeoutMillis,
        ToolCallLedgerEntry auditEntry,
        ToolBudgetDecision budget
) {

    /** 拒绝/异常态统一空结果面（KP4 与不存在同型 + G-4 零数据出栈）。 */
    public static List<Object> emptyItems() {
        return List.of();
    }

    /** 预算组件兜底（禁 null 逃逸到 controller 造成 NPE 面）。 */
    public ToolBudgetDecision budgetOrNotEvaluated() {
        return budget == null ? ToolBudgetDecision.NOT_EVALUATED : budget;
    }
}
