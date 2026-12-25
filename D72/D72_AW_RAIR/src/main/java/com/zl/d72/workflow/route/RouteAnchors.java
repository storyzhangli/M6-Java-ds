package com.zl.d72.workflow.route;

import com.zl.d72.equipment.EquipmentFacts;
import com.zl.d72.workflow.route.RouteBranch;
import com.zl.d72.workflow.route.RouteCatalogBindings;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 路由锚点单源（DEC-06 乙：<b>复用既有提取器的判定输出，不另立一套设备词表</b>）。
 *
 * <h2>本件为什么长这样（这是 DEC-06 乙 的真实落点，必须读）</h2>
 * <p>裁决原文要"直接复用 {@code EquipmentInformationExtractor} 的词面（不新建）"。实测该类三张词表
 * （{@code DEVICE_TYPES} L51／{@code SYMPTOM_KEYWORDS} L56／{@code HIGH_RISK_KEYWORDS} L63）
 * 都是 {@code private static final}——外部不可见。要在<b>不破坏其封装、不把它改成公共可变态</b>
 * 的前提下复用，唯一干净的做法是<b>复用它的输出对象 {@link EquipmentFacts}</b>：
 * 设备号／机型／故障码／现象集／状态串／风险位六轴已经由那张词表算好，路由层直接取结论。
 * 于是设备与现象词面在全仓仍只有一份（在提取器里），本件<i>不复制任何设备名或故障现象词</i>——
 * 这正是 DEC-06 乙 想要的"禁双源"。风险等级也走同一原则：本件不判风险，风险闸在主链 N5
 * （{@code WorkflowContracts#RISK_GATE}）与 {@code assess_request_risk}。</p>
 *
 * <h2>本件唯一新增的词面</h2>
 * <p>四枚分支的<b>意图动词</b>（查工单／报修／看状态／怎么修）在既有代码里零命中
 * （扫描件 §5.5：{@code IntentType}／{@code RouteKey}／{@code Router} 全无，
 * {@code 报修} 在 main 树 java 内 0 命中）——这部分不可能复用，属本代净新增，
 * 且已按 {@link #titleAnchorsMatched(Map)} 与 {@code tool-catalog.json} 的在册中文锚做对账
 * （工单／状态／手册／草稿四枚 title 各至少命中一条本表锚，漂移即 RT-1 红）。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
public final class RouteAnchors {

    /** 词面锚命中权重（整数，DEC-04 甲：禁浮点）。 */
    public static final int WEIGHT_LEXICAL = 3;

    /** 事实锚命中权重：来自 {@link EquipmentFacts} 的形状事实。 */
    public static final int WEIGHT_FACT = 2;

    /** 显式动作位权重：用户已经明说"建单"，这是最强的一条在册事实。 */
    public static final int WEIGHT_ACTION = 4;

    /** {@link EquipmentFacts} 的可用形状轴（本枚举是路由层对提取器输出的<b>只读投影清单</b>）。 */
    public enum FactAxis {
        /** 设备类型命中（提取器 {@code DEVICE_TYPES} 词表的结论）。 */
        DEVICE_TYPE,
        /** 型号或编号命中（{@code MODEL_PATTERN}／{@code IDENTIFIER_PATTERN} 的结论）。 */
        DEVICE_IDENTITY,
        /** 故障码命中（{@code FAULT_CODE_PATTERN}／{@code STANDALONE_CODE_PATTERN} 的结论）。 */
        FAULT_CODE,
        /** 现象集非空（{@code SYMPTOM_KEYWORDS} 的结论）。 */
        SYMPTOM,
        /** 运行状态串命中（{@code STATE_PATTERN} 的结论）。 */
        STATE,
        /** 高风险词命中（{@code HIGH_RISK_KEYWORDS} 的结论）。 */
        HIGH_RISK,
        /** 发生时间串命中（{@code ONSET_PATTERN} 的结论）。 */
        ONSET,
        /** 频次串命中（{@code FREQUENCY_PATTERN} 的结论）。 */
        FREQUENCY
    }

    /** 分支 → 意图动词锚（净新增部分，全仓唯一一份；<b>不含任何设备名／现象词</b>）。 */
    private static final Map<RouteBranch, List<String>> LEXICAL = Map.of(
            RouteBranch.KNOWLEDGE_QA, List.of(
                    "怎么修", "如何修", "怎么处理", "怎么排查", "为什么", "原因", "手册", "资料",
                    "步骤", "方法", "标准", "工艺", "说明", "怎样"),
            RouteBranch.DEVICE_STATUS, List.of(
                    "状态", "在不在线", "是否在线", "现在怎么样", "运行参数", "读数", "几度",
                    "多少度", "温度是", "稼动", "负载率", "当前值", "还在跑"),
            RouteBranch.TICKET_QUERY, List.of(
                    "工单", "单号", "进度", "派单", "审批到", "谁在处理", "处理到哪", "查单",
                    "报修记录", "历史工单", "维修记录"),
            RouteBranch.TICKET_DRAFT, List.of(
                    "报修", "建单", "开单", "提单", "新建工单", "创建工单", "发起维修",
                    "录入故障", "生成工单", "帮我登记", "提交维修", "草稿"));

    /**
     * 分支 → 事实轴加权（本表是"提取器结论 → 路由分值"的在册换算关系，
     * 交付物①路由表的「事实轴」列由 {@link #factAxes(RouteBranch)} 现算，禁手填）。
     *
     * <p><b>为什么 {@code FactAxis.DEVICE_IDENTITY} 不给任何分支加分</b>（RT-3-07 逼出的设计修正）：
     * 同一台设备既可查运行状态、也可查历史工单——设备号本身不携带"要干什么"的信息。
     * 一旦把它算成加分轴，"只提到设备号"的句子就会被推进某一支（且因状态轨与查询轨同时得分而并列），
     * 使兜底轨的三种理由少一种可达、清单不可复核。真正有判别力的是状态词与工单词。</p>
     *
     * <p><b>为什么风险轴（{@code HIGH_RISK}）也不加分</b>：风险等级在本仓有两处权威判定点——
     * 主链 N5 的 {@code WorkflowContracts#RISK_GATE} 与 {@code assess_request_risk}。
     * 路由层再判一次就是第三处，且路由的"低风险"措辞会被当成放行依据误用（DEC-06 乙 同一原则）。</p>
     */
    private static final Map<RouteBranch, Map<FactAxis, Integer>> FACT_WEIGHTS = Map.of(
            RouteBranch.KNOWLEDGE_QA, Map.of(
                    FactAxis.FAULT_CODE, WEIGHT_FACT,
                    FactAxis.SYMPTOM, WEIGHT_FACT),
            RouteBranch.DEVICE_STATUS, Map.of(
                    FactAxis.STATE, WEIGHT_FACT),
            RouteBranch.TICKET_QUERY, Map.of(),
            RouteBranch.TICKET_DRAFT, Map.of(
                    FactAxis.FAULT_CODE, 1,
                    FactAxis.DEVICE_TYPE, 1),
            // 兜底轨不接任何锚：它的分值恒 0，靠档位规则落进来（防止"CLARIFY 自己刷分"这种自证）
            RouteBranch.CLARIFY, Map.of());

    private RouteAnchors() {
    }

    /** 某分支的意图动词锚（不可变视图；{@link RouteBranch#CLARIFY} 恒空表）。 */
    public static List<String> lexicalAnchors(RouteBranch branch) {
        return LEXICAL.getOrDefault(branch, List.of());
    }

    /** 某分支的事实轴加权（不可变视图）。 */
    public static Map<FactAxis, Integer> factAxes(RouteBranch branch) {
        return FACT_WEIGHTS.getOrDefault(branch, Map.of());
    }

    /** 全部分支的意图动词锚总数（交付物①与 RT-1 的口径数字：现算，非硬编码）。 */
    public static int totalLexicalAnchors() {
        int sum = 0;
        for (List<String> anchors : LEXICAL.values()) {
            sum += anchors.size();
        }
        return sum;
    }

    /** 意图动词锚的分支序快照（证据件导出用，序＝RouteBranch 声明序，稳定）。 */
    public static Map<RouteBranch, List<String>> lexicalView() {
        Map<RouteBranch, List<String>> view = new LinkedHashMap<>();
        for (RouteBranch branch : RouteBranch.ALL_BRANCHES) {
            view.put(branch, lexicalAnchors(branch));
        }
        return Map.copyOf(view);
    }

    /**
     * 与 catalog 在册中文锚的对账（DEC-06 乙 的防漂移闸）：
     * 每枚业务分支绑定工具名的 {@code title} 里，至少要有一枚本表锚作为子串。
     *
     * @param branchTitles 分支 → 绑定工具 title（由 {@link RouteCatalogBindings#titles(Map)} 现算）
     * @return 未命中的分支名列表；空表＝对账通过
     */
    public static List<String> titleAnchorsMatched(Map<RouteBranch, List<String>> branchTitles) {
        List<String> drifted = new java.util.ArrayList<>();
        for (RouteBranch branch : RouteBranch.BUSINESS_BRANCHES) {
            List<String> titles = branchTitles.getOrDefault(branch, List.of());
            List<String> anchors = lexicalAnchors(branch);
            boolean hit = false;
            for (String title : titles) {
                for (String anchor : anchors) {
                    if (title != null && title.contains(anchor)) {
                        hit = true;
                        break;
                    }
                }
                if (hit) {
                    break;
                }
            }
            if (!hit) {
                drifted.add(branch.name());
            }
        }
        return List.copyOf(drifted);
    }
}
