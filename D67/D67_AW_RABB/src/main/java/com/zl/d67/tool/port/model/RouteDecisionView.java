package com.zl.d67.tool.port.model;

import com.zl.d67.workflow.route.RouteBranch;
import com.zl.d67.workflow.route.RouteConfidence;
import com.zl.d67.workflow.model.WorkflowVerdict;

/**
 * 分支决策台账视图（D67 DEC-10 乙；{@code query_route_decision} 的唯一出参，恒单枚）。
 *
 * <p><b>只回显账，不产生判定</b>（沿用第 9 枚工具的在册纪律）：所有字段来自
 * {@code two_route_decision} 的既有行（经 {@code RouteDecisionRepository#findByTraceId}
 * 单方法读取，零自定义 SQL）。本代<b>不</b>在此重算分支或调档——一旦重算，
 * 交付物③的误分类清单就有了第二个结论权威位，与路由层自身的 {@code RouteDecision} 轴冲突。</p>
 *
 * <p><b>构造期四条不变量</b>（与仓储侧同律，构成"账面自证"）：
 * ①未命中行必须全空且零派发；②命中行的三轴码必须齐备；
 * ③{@code confidenceCode} 必须能由 {@code (topScore, margin)} 反推（档位不是被信任的声明，
 * 而是可重算的派生值）；④低置信命中行必须写 {@code CLARIFY} 且零派发（R3 的读侧复述）。
 * 任何绕过 {@code RouteDecisionJournal} 的手工构造都会在这里当场抛。</p>
 *
 * <p><b>零原文（R6）</b>：本视图没有文本字段，也没有"命中锚词"字段——
 * 锚点词一旦外显，出参就成了用户话语的间接副本。输入侧只回显 {@link #inputChars}。</p>
 *
 * @param traceId        被查追踪轴（原样回显）
 * @param found          账上是否有这一行（未登记／会话对账失败＝{@code false}）
 * @param branchCode     {@link RouteBranch} 枚举名；未命中为空串
 * @param confidenceCode {@link RouteConfidence} 枚举名；未命中为空串
 * @param verdictCode    {@link WorkflowVerdict} 枚举名；未命中为空串
 * @param failureCode    失败码枚举名；无失败为空串
 * @param topScore       主名分（未命中＝0）
 * @param margin         领先幅度（未命中＝0）
 * @param anchorCount    命中锚枚数（未命中＝0，<b>不落锚词</b>）
 * @param inputChars     本轮文本字符数（未命中＝0）
 * @param dispatched     是否派发执行体（未命中与拒绝均为 {@code false}）
 * @param sessionMatched 调用方所报 sessionId 与账上是否一致（未报＝{@code null}，禁伪造成 true）
 * @author  项目迭代（路由与业务分支）
 */
public record RouteDecisionView(
        String traceId,
        boolean found,
        String branchCode,
        String confidenceCode,
        String verdictCode,
        String failureCode,
        int topScore,
        int margin,
        int anchorCount,
        int inputChars,
        boolean dispatched,
        Boolean sessionMatched) {

    public RouteDecisionView {
        branchCode = branchCode == null ? "" : branchCode;
        confidenceCode = confidenceCode == null ? "" : confidenceCode;
        verdictCode = verdictCode == null ? "" : verdictCode;
        failureCode = failureCode == null ? "" : failureCode;
        if (!found) {
            if (!branchCode.isEmpty() || !confidenceCode.isEmpty() || !verdictCode.isEmpty()
                    || !failureCode.isEmpty() || topScore != 0 || margin != 0
                    || anchorCount != 0 || inputChars != 0 || dispatched) {
                throw new IllegalStateException("RT_VIEW_EMPTY_ROW_DIRTY: found=false 却携带结论或分值");
            }
        } else {
            if (branchCode.isEmpty() || confidenceCode.isEmpty() || verdictCode.isEmpty()) {
                throw new IllegalStateException("RT_VIEW_ROW_AXIS_MISSING: 命中行三轴码必须齐备，实="
                        + branchCode + "/" + confidenceCode + "/" + verdictCode);
            }
            RouteConfidence derived = RouteConfidence.of(topScore, margin);
            if (!derived.name().equals(confidenceCode)) {
                throw new IllegalStateException("RT_VIEW_TIER_NOT_DERIVABLE: topScore=" + topScore
                        + " margin=" + margin + " 应推得 " + derived.name() + "，账上写 " + confidenceCode);
            }
            if (derived == RouteConfidence.LOW
                    && (!RouteBranch.CLARIFY.name().equals(branchCode) || dispatched)) {
                throw new IllegalStateException("RT_VIEW_LOW_NOT_CLARIFY: 低置信命中行却写业务分支或已派发，实="
                        + branchCode);
            }
            if (dispatched && RouteBranch.of(branchCode) == RouteBranch.CLARIFY) {
                throw new IllegalStateException("RT_VIEW_CLARIFY_DISPATCHED: 兜底轨不得标记为已派发");
            }
            if (dispatched && WorkflowVerdict.DENIED.name().equals(verdictCode)) {
                throw new IllegalStateException("RT_VIEW_DENIED_DISPATCHED: 拒绝与派发不可并存");
            }
        }
    }

    /** 未命中视图（trace 未登记与会话对账失败共用同一形状）。 */
    public static RouteDecisionView empty(String traceId, Boolean sessionMatched) {
        return new RouteDecisionView(traceId, false, "", "", "", "", 0, 0, 0, 0, false, sessionMatched);
    }
}
