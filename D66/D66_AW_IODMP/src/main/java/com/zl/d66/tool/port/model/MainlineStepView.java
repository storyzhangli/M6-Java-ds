package com.zl.d66.tool.port.model;

/**
 * 主链单步视图（DEC-13 乙；{@code query_workflow_mainline} 的行侧出参）。
 *
 * <p><b>敏感面（R6）在本类被结构性满足</b>：字段集合＝{@code two_mainline_step} 的
 * 三轴名＋阶段轴名＋步序＋<b>入参字符数</b>＋耗时。没有输入正文列、没有提示词列、
 * 没有身份凭据列——库表本身就没有这些列（{@code ML-7-5} 列名白名单闸），
 * 因此本视图不可能泄漏它没有承载的东西。{@code elapsedMillis} 由行内
 * {@code startedAt}/{@code finishedAt} 现算，不落库、不自造第二套计时口径。</p>
 *
 * @param stepSeq      步序（1 起，与库列 {@code step_seq} 同值）
 * @param nodeCode     节点码（{@code WorkflowNode} 枚举名，8 值域）
 * @param phaseCode    阶段码（{@code MainlinePhase} 枚举名，5 值域）
 * @param stageCode    对外结论轴码（{@code WorkflowStage} 枚举名，18 值域；空＝该步未产生）
 * @param verdictCode  裁决轴码（{@code WorkflowVerdict} 枚举名，6 值域；空同上）
 * @param failureCode  失败码（{@code WorkflowFailureCode} 枚举名；空串＝该步无失败）
 * @param inputChars   该步入参字符数（长度，非原文）
 * @param elapsedMillis 该步耗时（毫秒；两侧时间戳任一缺失时为 {@code -1}，禁伪造成 0）
 * @author D66 项目迭代（确定性主流程实现）
 */
public record MainlineStepView(
        int stepSeq,
        String nodeCode,
        String phaseCode,
        String stageCode,
        String verdictCode,
        String failureCode,
        int inputChars,
        long elapsedMillis) {

    /** 耗时缺侧哨兵（{@code null} 时间戳不可换算，落成 0 会被读成"瞬时完成"）。 */
    public static final long ELAPSED_UNKNOWN = -1L;
}
