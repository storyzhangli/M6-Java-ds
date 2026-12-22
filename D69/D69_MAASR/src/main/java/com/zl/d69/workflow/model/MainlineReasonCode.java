package com.zl.d69.workflow.model;

import com.zl.d69.workflow.model.WorkflowFailureCode;

/**
 * 工作流主链失败原因码（ 净新增，DEC-05 乙 授权；封闭 2 值）。
 *
 * <p><b>本枚举的存在理由与边界</b>：{@link WorkflowFailureCode} 的在册纪律是「每枚都是既有对外码的
 * 受控别名，且码值与权威常量逐字相同」。本轮要显式表达的两枚失败语义（意图分类不可用、
 * 模型侧超时）在既有三源（{@code ToolReasonCode} 12／{@code RagReasonCode} 10／
 * {@code ResultCode} 23）内<b>没有同字常量</b>，因此只有两条合法路：
 * ①往对外码枚举里塞新常量——那会直接改写 HTTP／工具面契约与台账口径（比扩别名表大一个数量级，
 * 且 {@code ToolReasonCode} 类注释自述「12 码冻结」）；
 * ②为本主题立一枚<b>最小 authority</b>，由 {@link WorkflowFailureCode#AUTHORITY_TYPES}
 * 显式放行（该常量的类注释已预留此入口：「第四种权威必须先改本常量并由守卫测试放行」）。
 * 本件即路线 ②，且只放两枚——多一枚即越界。</p>
 *
 * <p><b>与相邻在册码的非重复声明</b>（守卫测试 S104 与本注释同口径，禁把此处当免责说明）：
 * <ul>
 *   <li>{@link #INTENT_CLASSIFY_FAILED} ≠ {@code TOOL_ARGS_INVALID}：后者是<b>工具调用面</b>的入参门
 *       （{@code ToolInvokeService} G1 拒绝自报字段／越界值），主体是"某次工具调用"；
 *       本枚主体是<b>分类节点自身</b>——入参合法、工具未拒，但确定性规则集无法从消息里产出
 *       可用意图（事实集空且候选不可构造）。二者可在同一次 run 内一真一假，故不构成互洗。</li>
 *   <li>{@link #MODEL_TIMEOUT} ≠ {@code TOOL_TIMEOUT}：后者主体是"一次工具调用超预算"
 *       （{@code ToolBudgetPolicy} 的链预算闸，零模型）；本枚主体是<b>生成阶段的模型侧截止</b>
 *       （权威派生自 {@code ModelFailureCategory#READ_TIMEOUT}／{@code DEADLINE_EXCEEDED}，
 *       见 {@link #derivedFrom()}）。工具超时不隐含模型超时，反之亦然。</li>
 * </ul>
 *
 * @param derivedFrom 该枚的内部派生源（单点声明，供审计与文档对账；禁再在别处写第二份映射）
 * @param description 中文语义（仅文档与日志使用，禁作机器码）
 */
public enum MainlineReasonCode {

    /** 分类节点无法产出可用意图（主体＝节点，非工具调用）。 */
    INTENT_CLASSIFY_FAILED("EquipmentCandidateExtractor#extract（确定性规则集，零模型）",
            "意图分类不可用：入参合法但事实集为空且工单候选不可构造"),

    /** 生成阶段模型侧超时／截止（主体＝模型调用，非工具预算）。 */
    MODEL_TIMEOUT("ModelFailureCategory#READ_TIMEOUT / DEADLINE_EXCEEDED",
            "模型侧超时：生成阶段在预算内未返回，按不重试口径受控收口");

    private final String derivedFrom;
    private final String description;

    MainlineReasonCode(String derivedFrom, String description) {
        this.derivedFrom = derivedFrom;
        this.description = description;
    }

    /** 机器码即枚举名（全仓同形，与三源同纪律）。 */
    public String code() {
        return name();
    }

    public String derivedFrom() {
        return derivedFrom;
    }

    public String description() {
        return description;
    }
}
