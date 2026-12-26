package com.zl.d73.workflow.resume;

import com.zl.d73.workflow.resume.ResumeTaskPolicy;

/**
 * 续链失败的分类轴（R2／P1-03 第 1、2 条：先分类，再决定收口）。
 *
 * <p><b>为什么不能一律「catch 住就算失败可重试」</b>：R1 只处理了「续链返回空标识」一种形态
 * （WARN 后沉默返回 {@code resumed=false}），运行时异常直接冲出编排方法、连判定都不留。
 * 而四类失败的<b>正确处置彼此相反</b>——把「业务拒绝／状态冲突」也拿去重试，
 * 等于用重试绕过状态机与审批权威（R2 任务书 §三 P1-01 禁止事项同族）；
 * 把「瞬时运行时异常」直接判终止，则一次网络抖动就永久丢恢复。</p>
 *
 * <p>本枚举只是<b>分类轴</b>，不含状态语义：{@code ResumeTaskStatus} 才是任务生命周期，
 * 由 {@link ResumeTaskPolicy#dispositionOf(ResumeFailureKind)} 做「重试还是转人工」的映射。</p>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
public enum ResumeFailureKind {

    /** 续链被调用但<b>没产出执行标识</b>（返回 {@code null}／空串）：装配降级或续链内部吞错。 */
    BLANK_CONTINUATION,

    /** 续链抛<b>未分类运行时异常</b>：超时、依赖不可用等瞬时故障，允许按阶梯重试。 */
    RUNTIME_FAILURE,

    /** 续链抛<b>业务拒绝</b>：入参／权限／闸内不变量不满足（{@code IllegalArgumentException} 族），
     * 重试必然同果，直接转人工。 */
    BUSINESS_REJECT,

    /** <b>状态冲突</b>：CAS 判负、唯一键意外冲突、并发抢先（{@code IllegalStateException} 的
     * {@code AP_FLOW_RESUME_CAS_LOST} 等在册码），重试等于绕过状态机，直接转人工。 */
    STATE_CONFLICT,

    /** 收口时已无失败事实（成功臂占位，禁与 {@code null} 混用）。 */
    NONE;

    /** 封闭集宽度（结构测试现算对账）。 */
    public static final int WIDTH = 5;

    /** 逐字解析，非法即拒。 */
    public static ResumeFailureKind of(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("RS_REJECT_KIND_NULL: 失败分类不可为空");
        }
        for (ResumeFailureKind value : values()) {
            if (value.name().equals(raw)) {
                return value;
            }
        }
        throw new IllegalArgumentException("RS_REJECT_KIND_ILLEGAL: 失败分类不在封闭集内（实测长度="
                + raw.length() + "）");
    }

    /** 是否「有失败」（{@link #NONE} 之外的四枚）。 */
    public boolean failed() {
        return this != NONE;
    }
}
