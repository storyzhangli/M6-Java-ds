package com.zl.d69.tool.port.model;

import com.zl.d69.tool.port.model.MainlineStepView;

import java.util.List;

/**
 * 主链查询视图（DEC-13 乙；{@code query_workflow_mainline} 的唯一出参，恒单枚）。
 *
 * <p><b>本视图只回显账，不产生判定</b>：所有字段来自 {@code two_mainline_step} 的既有行
 * （经 {@code MainlineStepRepository#findByRunId} 单方法读取，零自定义 SQL），
 * 本代不新增任何"读到账之后再算一遍结论"的逻辑——那会造出第二套结果权威位，
 * 与主链自身的 {@code MainlineOutcome} 轴冲突。</p>
 *
 * <p>恒等式（由 {@code ToolSurfaceGovernanceTest} 与适配器自检共同钉住）：
 * {@code stepCount == rows.size()}（账上全量）；{@code returnedCount == steps.size()}
 * （截断后）；{@code truncated == (stepCount > returnedCount)}。
 * 三者互不遮蔽，调用方因此能区分"这条链只有 2 步"与"这条链有 8 步但被 limit 截到 2 步"。</p>
 *
 * @param runId         被查链标识（原样回显，便于调用方对齐）
 * @param stepCount     账上该链的总步数（未登记＝0）
 * @param returnedCount 本次返回的步数（≤ 在册上限 8）
 * @param truncated     是否因上限被截断
 * @param steps         步序升序的视图集（永不为 {@code null}）
 * @param sessionMatched 调用方所报 sessionId 与账上是否一致（未报＝{@code null}，禁伪造成 true）
 * @author  项目迭代（确定性主流程实现）
 */
public record MainlineQueryView(
        String runId,
        int stepCount,
        int returnedCount,
        boolean truncated,
        List<MainlineStepView> steps,
        Boolean sessionMatched) {

    public MainlineQueryView {
        steps = steps == null ? List.of() : List.copyOf(steps);
        if (returnedCount != steps.size()) {
            throw new IllegalStateException(
                    "ML_VIEW_RETURNED_COUNT_OFF: returnedCount=" + returnedCount
                            + " steps.size()=" + steps.size());
        }
        if (stepCount < returnedCount) {
            throw new IllegalStateException(
                    "ML_VIEW_COUNT_INVERSE: stepCount=" + stepCount + " < returnedCount="
                            + returnedCount);
        }
        if (truncated != (stepCount > returnedCount)) {
            throw new IllegalStateException(
                    "ML_VIEW_TRUNCATED_OFF_AXIS: truncated=" + truncated + " stepCount=" + stepCount
                            + " returnedCount=" + returnedCount);
        }
    }

    /** 空账视图（未登记 run、越租户丢弃、会话对账失败三处共用同一形状）。 */
    public static MainlineQueryView empty(String runId, Boolean sessionMatched) {
        return new MainlineQueryView(runId, 0, 0, false, List.of(), sessionMatched);
    }
}
