package com.zl.d73.workflow.route;

import com.zl.d73.equipment.EquipmentFacts;
import com.zl.d73.workflow.route.RouteAnchors;
import com.zl.d73.workflow.route.RouteBranch;
import com.zl.d73.workflow.route.RouteConfidence;
import com.zl.d73.workflow.route.RouteSignals;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 确定性意图打分器（DEC-05 甲：<b>纯词面＋既有事实轴，零模型、零网络、零库</b>）。
 *
 * <p><b>可复现性是本件的第一要求</b>：同一个输入必须永远得到同一个 {@link RouteSignals}，
 * 否则 R2（同输入同决策）与交付物③误分类清单都不成立。为此本件遵守三条硬约束——
 * ①分值全为整数（{@link RouteConfidence} 的档位判据也是整数）；
 * ②并列时按 {@link RouteBranch#BUSINESS_BRANCHES} 的声明序取先者（不用哈希序，禁 {@code Map.of} 迭代序漂移）；
 * ③锚点集排序用 {@link TreeSet}（升序，与输入出现顺序无关）。</p>
 *
 * <p><b>事实轴来自提取器结论而非词表复制</b>（{@link EquipmentFacts}）：
 * 设备型号／编号、设备类型、故障码、现象集、状态串、高风险位六轴直接取现算值。
 * 现象与风险词表在全仓仍只有 {@code EquipmentInformationExtractor} 一份，本件零复制。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
public final class IntentScorer {

    /**
     * 对一句话打分。
     *
     * @param text           本轮用户文本（{@code null} 视作空串）
     * @param facts          既有提取器的现算结论，可为 {@code null}（表示无事实轴）
     * @param draftRequested 用户显式建单动作位
     * @return 打分快照（恒非 null）
     */
    public RouteSignals score(String text, EquipmentFacts facts, boolean draftRequested) {
        String safeText = text == null ? "" : text;
        Map<RouteBranch, Integer> scores = new EnumMap<>(RouteBranch.class);
        for (RouteBranch branch : RouteBranch.ALL_BRANCHES) {
            scores.put(branch, 0);
        }
        List<String> anchors = new ArrayList<>();
        List<RouteAnchors.FactAxis> axes = new ArrayList<>();

        // ① 意图动词锚（封闭词表；同枚锚同句只计一次，因词表内无重复枚）
        for (RouteBranch branch : RouteBranch.BUSINESS_BRANCHES) {
            for (String anchor : RouteAnchors.lexicalAnchors(branch)) {
                if (safeText.contains(anchor)) {
                    scores.merge(branch, RouteAnchors.WEIGHT_LEXICAL, Integer::sum);
                    anchors.add(anchor);
                }
            }
        }

        // ② 既有事实轴（提取器结论 → 在册换算表）
        if (facts != null) {
            for (RouteBranch branch : RouteBranch.BUSINESS_BRANCHES) {
                for (Map.Entry<RouteAnchors.FactAxis, Integer> entry
                        : RouteAnchors.factAxes(branch).entrySet()) {
                    if (axisHit(entry.getKey(), facts)) {
                        scores.merge(branch, entry.getValue(), Integer::sum);
                        if (!axes.contains(entry.getKey())) {
                            axes.add(entry.getKey());
                        }
                    }
                }
            }
        }

        // ③ 显式动作位：最强在册事实（用户已经明说要建单）
        if (draftRequested) {
            scores.merge(RouteBranch.TICKET_DRAFT, RouteAnchors.WEIGHT_ACTION, Integer::sum);
        }

        // ④ 主名／次名（并列取声明序先者；CLARIFY 不参与竞争，恒为兜底位）
        RouteBranch top = RouteBranch.CLARIFY;
        int topScore = 0;
        for (RouteBranch branch : RouteBranch.BUSINESS_BRANCHES) {
            int value = scores.get(branch);
            if (value > topScore) {
                topScore = value;
                top = branch;
            }
        }
        RouteBranch runnerUp = RouteBranch.CLARIFY;
        int runnerScore = 0;
        for (RouteBranch branch : RouteBranch.BUSINESS_BRANCHES) {
            int value = scores.get(branch);
            if (branch != top && value > runnerScore) {
                runnerScore = value;
                runnerUp = branch;
            }
        }

        return new RouteSignals(top, topScore, runnerUp, runnerScore,
                topScore - runnerScore, scores,
                new ArrayList<>(new TreeSet<>(anchors)), axes, safeText.length());
    }

    /** 事实轴是否命中——只读 {@link EquipmentFacts} 的现算结论，不在本件重算任何词表。 */
    private static boolean axisHit(RouteAnchors.FactAxis axis, EquipmentFacts facts) {
        return switch (axis) {
            case DEVICE_TYPE -> facts.deviceType() != null && !facts.deviceType().isEmpty();
            case DEVICE_IDENTITY -> facts.hasDeviceIdentity();
            case FAULT_CODE -> facts.faultCode() != null && !facts.faultCode().isEmpty();
            case SYMPTOM -> facts.hasSymptoms();
            case STATE -> facts.currentState() != null && !facts.currentState().isEmpty();
            case HIGH_RISK -> facts.highRiskMentioned();
            case ONSET -> facts.onset() != null && !facts.onset().isEmpty();
            case FREQUENCY -> facts.frequency() != null && !facts.frequency().isEmpty();
        };
    }
}
