package com.zl.d74.workflow.acceptance;

/**
 * 阶段验收四态结论（D74 净新增，封闭枚举 4 值）。
 *
 * <p><b>形态沿袭、主体不同、禁互洗</b>：四态形制与本仓 {@code E2eVerdict}
 * （PASS／FAIL／BLOCKED／NOT_RUN）逐字同构，但<b>不引用该类</b>——
 * {@code E2eVerdict} 的判定主体是「RAG 链 S01–S18 场景」，本件主体是
 * 「Workflow 演示六步阶段验收」；两套主体混用同一枚举，会让一张结果表里
 * 出现无法归因的 PASS（哪个域判的？）。故本件独立登记，并在守卫测试
 * {@code StageAcceptanceContractTest} 钉死"枚名集合与 E2eVerdict 全等"这一
 * 有意同构声明，改名任一侧即红（提醒对账，而非静默分叉）。</p>
 *
 * <p>语义与全仓验证三态（PASS／FAIL／NOT RUN）对齐的口径：
 * PASS＝已执行且判据全中；FAIL＝已执行但任一判据落空；
 * BLOCKED＝前置步未达成导致本步不可执行（依赖缺席，非产品缺陷判定）；
 * NOT_RUN＝本代未授权执行（如 boot 臂未开闸），禁写成通过。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
public enum AcceptanceVerdict {

    /** 已执行且该域判据全部命中。 */
    PASS,
    /** 已执行但存在落空判据（附实际观测，不得改写成通过）。 */
    FAIL,
    /** 前置未达成，本步按在册依赖表 BLOCKED（对应原因写进 observations）。 */
    BLOCKED,
    /** 未执行（未授权／开关缺席），如实留痕。 */
    NOT_RUN;

    /** 机器码即枚举名。 */
    public String code() {
        return name();
    }
}
