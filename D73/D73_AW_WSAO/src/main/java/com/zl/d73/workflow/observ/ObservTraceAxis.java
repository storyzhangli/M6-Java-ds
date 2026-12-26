package com.zl.d73.workflow.observ;

/**
 * 关联轴形态（D73 DEC-02：TraceId 为主轴，{@code run_id}／{@code draft_id} 为二跳桥接）。
 *
 * <p><b>为什么需要三态而不是「有／无」两态</b>：本仓库面 {@code trace_id} 列只覆盖
 * 10 张 {@code two_} 工作流表中的 6 张（现扫见
 * {@code docs/temp_docs/D73/D73-scan-01-骨架基线与既有面.md} §5.4）。若只用两态，
 * 无 {@code trace_id} 的轨要么被误判为「断链缺陷」，要么被静默排除；三态把
 * 「可逐字对齐」「须经桥接键反查」「按设计不纳入跨轨判定」分开表达，
 * 使跨轨关联的结论可判定、可追溯，且不需要任何 DDL（DEC-03）。</p>
 *
 * <p>本枚举是封闭集：枚数与语义由 {@code ObservTrack} 逐轨声明，禁调用方自造轴名。</p>
 */
public enum ObservTraceAxis {

    /** 直轴：该轨库面自带 {@code trace_id} 列，可与流程实例 TraceId 逐字对齐。 */
    DIRECT("直轴"),

    /** 二跳轴：该轨无 {@code trace_id}，须经桥接键（{@code run_id} 或 {@code draft_id}）反查他轨取回。 */
    BRIDGE("二跳轴"),

    /** 无轴：该轨既无 {@code trace_id} 也无可用桥接键，本代只登记事实、不参与跨轨判红。 */
    UNTRACKED("无轴");

    private final String cnLabel;

    ObservTraceAxis(String cnLabel) {
        this.cnLabel = cnLabel;
    }

    /** 中文名，仅用于交付物渲染，不参与判定。 */
    public String cnLabel() {
        return cnLabel;
    }

    /** 该轴是否要求记录自带非空 TraceId（仅直轴强制）。 */
    public boolean requiresTraceId() {
        return this == DIRECT;
    }
}
