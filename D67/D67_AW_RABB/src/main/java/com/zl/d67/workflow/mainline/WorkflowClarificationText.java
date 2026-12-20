package com.zl.d67.workflow.mainline;

import com.zl.d67.equipment.EquipmentClarificationPolicy;
import com.zl.d67.equipment.EquipmentFacts;
import com.zl.d67.workflow.mainline.MainlineOutcome;

import java.util.ArrayList;
import java.util.List;

/**
 * 主链的确定性文本产出（澄清问句与已知事实投影）。
 *
 * <p><b>本件的职责是"搬移"，不是"新增"</b>：四段方法逐字来自
 * {@code EquipmentChatService} 的私有实现（{@code knownFacts:201}／
 * {@code addFact:216}／{@code knownInformation:222}／{@code buildClarificationAnswer:227}）。
 * DEC-04 乙 把 {@code chatLocked} 改接主链后，这些文本既是<b>主链澄清轨的产出</b>，
 * 又是<b>入口侧响应体的组装料</b>（{@code EquipmentChatResponse.knownFacts}／
 * 模板变量 {@code known_information}）。留在原位就会出现两种坏结果：
 * 要么主链复制一份（第二套逻辑，违反在册"零第二套"纪律），
 * 要么主链反向依赖入口类（编排件依赖控制器侧，方向错）。
 * 因此抽到主链侧并由两侧共同调用，改一处即两处生效。</p>
 *
 * <p><b>为什么是 {@code public static} 而非 Bean</b>：本件零状态、零依赖注入、零时钟读取，
 * 纯函数；做成 Bean 只会让 {@code MainlineDependencies} 多一个字段而没有任何收益。</p>
 *
 * <p><b>安全文案不变量</b>（前代在册，本代零改）：高风险提及时必须追加现场安全提示，
 * 且澄清问句里若已含"故障码"则不重复索取；结句固定声明"当前未检索到可核验的知识来源"——
 * 该声明与主链的证据轴一致（澄清轨在 {@code CONTEXT_LOAD} 即收口，从不进 {@code RETRIEVE}），
 * 不是套话。任何改写都必须同步 {@code D67-02} 文档的行为对照表。</p>
 *
 * @author  项目迭代（确定性主流程实现）
 */
public final class WorkflowClarificationText {

    /** 澄清轨的模型位标识（沿用前代字面量，禁改写响应面）。 */
    public static final String CLARIFY_MODEL_MARKER = "deterministic-equipment-rules";

    /** 前代在册的结句（与 {@code known_information} 一样属响应面文案，禁随手调整措辞）。 */
    static final String NO_SOURCE_NOTE = " 当前未检索到可核验的知识来源。";

    private WorkflowClarificationText() {
        throw new AssertionError("纯函数文本件禁实例化");
    }

    /** 已知事实清单（响应体 {@code knownFacts} 轴；顺序固定，禁排序漂移）。 */
    public static List<String> knownFacts(EquipmentFacts facts) {
        List<String> values = new ArrayList<>();
        addFact(values, "设备型号", facts.deviceModel());
        addFact(values, "设备编号", facts.deviceIdentifier());
        addFact(values, "设备类型", facts.deviceType());
        addFact(values, "故障码", facts.faultCode());
        if (facts.hasSymptoms()) {
            values.add("观察到的现象：" + String.join("；", facts.observedSymptoms()));
        }
        addFact(values, "发生时间", facts.onset());
        addFact(values, "发生频率", facts.frequency());
        addFact(values, "当前状态", facts.currentState());
        return List.copyOf(values);
    }

    /** 已知事实的模板变量投影（空集时给显式占位，禁空串让模板渲染出"："这种残句）。 */
    public static String knownInformation(EquipmentFacts facts) {
        List<String> known = knownFacts(facts);
        return known.isEmpty() ? "当前尚无已归纳的设备信息" : String.join("；", known);
    }

    /** 缺失项的模板变量投影。 */
    public static String missingInformation(EquipmentClarificationPolicy.Assessment assessment) {
        return assessment.missingInformation().isEmpty()
                ? "暂无阻断性缺失信息" : String.join("；", assessment.missingInformation());
    }

    /** 澄清轮回答（零模型调用：全部内容由事实与规则确定）。 */
    public static String buildClarificationAnswer(EquipmentFacts facts,
                                                  EquipmentClarificationPolicy.Assessment assessment) {
        StringBuilder answer = new StringBuilder("目前还不能确定具体故障原因。");
        if (facts.hasDeviceIdentity() || facts.hasSymptoms()) {
            answer.append("已知信息：")
                    .append(knownInformation(facts))
                    .append("。");
        }
        answer.append(assessment.question());
        if (facts.faultCode() == null && !assessment.question().contains("故障码")) {
            answer.append(" 如果设备有报警码，请原样提供；没有报警码也可以直接说明。");
        }
        if (facts.highRiskMentioned()) {
            answer.append(" 请先遵循现场安全规程，由具备资质的人员确认设备状态；"
                    + "不要进行带电、带压或接触高温/旋转部件的操作。");
        }
        answer.append(NO_SOURCE_NOTE);
        return answer.toString();
    }

    /**
     * 无证据时的受控返回（本代新增的唯一固定话术）。
     *
     * <p>为什么必须固定：空检索臂是"确定性"的验收对象之一——同输入必得同串文本，
     * 才能被 ML-4 逐字断言；若此处转调模型，"空检索"与"模型超时"两类负向就无法在测试里区分。</p>
     */
    public static String buildNoEvidenceAnswer(MainlineOutcome outcome) {
        if (outcome == MainlineOutcome.REFUSED_GENERATION_TIMEOUT) {
            return "本轮未在预算内取得模型结果，已按超时收口；请稍后重试或缩小问题范围。";
        }
        if (outcome == MainlineOutcome.UPSTREAM_UNAVAILABLE) {
            return "本轮上游能力不可用，已按受控方式收口，未给出未经核验的结论。";
        }
        return "本轮未检索到可核验的资料来源，因此不提供具体故障结论；"
                + "可先补充设备型号、故障码或可观察现象后再问一次。";
    }

    private static void addFact(List<String> values, String label, String value) {
        if (value != null && !value.isBlank()) {
            values.add(label + "：" + value);
        }
    }
}
