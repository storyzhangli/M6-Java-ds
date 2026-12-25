package com.zl.d72.tool.config;

import com.zl.d72.tool.config.ToolBudgetPolicy;

/**
 * 一次工具调用的预算判定结果（任务书 §7.1 新增件、§7.2-①/④ 响应三字段的承载体）。
 *
 * <p>设计约束：</p>
 * <ul>
 * <li><b>不外泄内部计数细节</b>：只出"命中哪道闸 + 该轴用量/阈值 + 本身份第几次"，
 * 不含其他身份的并发观测（KP4 存在性最小化的同源纪律）。</li>
 * <li><b>不可变 record</b>：判定即快照，后续释放不回改已出栈的视图。</li>
 * <li><b>零新码</b>：拒绝语义一律映射到既有 {@code TOOL_TIMEOUT}（12 码封闭集，KP01），
 * 由 {@code ToolStatus.DENIED} 承载"被闸拒"而非"超时"——四元组的区分点是
 * {@code budgetGate} 字段与台账 {@code reasonCode} 组合，不是新码。</li>
 * </ul>
 *
 * <p>三字段语义（响应体口径，禁与全局并发数混用——②B-6）：</p>
 * <ul>
 * <li>{@code budgetUsed}＝<b>触发判定的那一轴</b>的用量：并发轴=在途数、
 *     次数轴=本窗口累计调用数（含本次）、链时轴=本窗口已累计毫秒。</li>
 * <li>{@code budgetLimit}＝同一轴的阈值（与 {@code budgetUsed} 永远同量纲）。</li>
 * <li>{@code perTurn}＝本身份在本窗口内的第几次调用（1 起；未登录恒 0，②B-4）。</li>
 * </ul>
 *
 * @param admitted            是否放行
 * @param gate                命中闸名（{@link ToolBudgetPolicy}#GATE_*；放行时为 NONE）
 * @param budgetUsed          触发轴的用量（未放行＝越界值；放行＝在途并发数）
 * @param budgetLimit         触发轴的阈值
 * @param perTurn             本身份本窗口第几次调用（未登录=0）
 * @param activeInvocations   全局在途并发数（诊断用，与 perTurn 不同轴）
 * @param maxConcurrent       并发轴阈值快照
 * @param chainUsedMillis     本窗口已累计执行毫秒（链时轴用量）
 * @param chainBudgetMillis   链时轴阈值快照
 * @param identityScoped      判定是否按身份轴计数（false＝无可信身份，次数/链时轴不参与）
 */
public record ToolBudgetDecision(
        boolean admitted,
        String gate,
        int budgetUsed,
        int budgetLimit,
        int perTurn,
        int activeInvocations,
        int maxConcurrent,
        long chainUsedMillis,
        long chainBudgetMillis,
        boolean identityScoped
) {

    /** 未参与预算判定的兜底值（如 dry-run 早退分支前的空位；禁用它伪造"已放行"）。 */
    public static final ToolBudgetDecision NOT_EVALUATED =
            new ToolBudgetDecision(true, ToolBudgetPolicy.GATE_NONE, 0, 0, 0, 0, 0, 0L, 0L, false);

    public static ToolBudgetDecision admitted(int budgetUsed, int budgetLimit, int perTurn,
                                              int activeInvocations, int maxConcurrent,
                                              long chainUsedMillis, long chainBudgetMillis,
                                              boolean identityScoped) {
        return new ToolBudgetDecision(true, ToolBudgetPolicy.GATE_NONE, budgetUsed, budgetLimit,
                perTurn, activeInvocations, maxConcurrent, chainUsedMillis, chainBudgetMillis,
                identityScoped);
    }

    public static ToolBudgetDecision rejected(String gate, int budgetUsed, int budgetLimit,
                                              int perTurn, int activeInvocations, int maxConcurrent,
                                              long chainUsedMillis, long chainBudgetMillis,
                                              boolean identityScoped) {
        if (ToolBudgetPolicy.GATE_NONE.equals(gate)) {
            throw new IllegalArgumentException("拒绝判定必须指明命中的闸（禁 gate=NONE 的拒绝态）");
        }
        return new ToolBudgetDecision(false, gate, budgetUsed, budgetLimit, perTurn,
                activeInvocations, maxConcurrent, chainUsedMillis, chainBudgetMillis, identityScoped);
    }

    /** 台账/响应共用的拒绝描述（既有码表语义，不新增码、不泄露他身份用量）。 */
    public String denyMessage() {
        return switch (gate) {
            case ToolBudgetPolicy.GATE_CONCURRENCY -> "在途调用数已达并发上限 " + budgetLimit
                    + "（acquire-wait 内未取到许可，不排队）";
            case ToolBudgetPolicy.GATE_INVOCATION_WINDOW -> "本身份窗口内调用次数已达上限 "
                    + budgetLimit + "（第 " + perTurn + " 次被拒）";
            case ToolBudgetPolicy.GATE_CHAIN_BUDGET -> "本身份窗口内链预算已用尽 "
                    + chainUsedMillis + "/" + chainBudgetMillis + " ms";
            default -> "预算判定异常";
        };
    }
}
