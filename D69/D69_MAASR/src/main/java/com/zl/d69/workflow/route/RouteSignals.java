package com.zl.d69.workflow.route;

import com.zl.d69.workflow.route.RouteAnchors;
import com.zl.d69.workflow.route.RouteBranch;

import java.util.List;
import java.util.Map;

/**
 * 一次路由打分的完整事实快照（路由与业务分支，交付物③误分类清单的原料）。
 *
 * <p><b>本 record 是"可解释性"的载体</b>：它同时携带主名分支、主名分、次名分支、次名分、
 * 领先幅度、逐分支分值、命中的锚点与命中的事实轴。误分类清单之所以能给出机制解释
 * （R6），全靠这里保留了<b>过程量</b>而不只是结论——只有结论的话，
 * "工单查询被判成设备状态"就只能写成"模型判错了"。</p>
 *
 * <p><b>零原文（敏感面 R6 的构造性满足）</b>：{@link #anchors()} 装的是
 * {@link RouteAnchors} 封闭词表里<b>命中的锚点字面量</b>（如「工单」「怎么修」），
 * 不是用户原话；输入侧只有 {@link #inputChars()} 一个长度事实。因此本对象可以整体进台账与证据件。</p>
 *
 * @param top        主名分支（分值并列时按 {@code RouteBranch} 声明序取先者，保证可重放）
 * @param topScore   主名分
 * @param runnerUp   次名分支（无竞争时为 {@link RouteBranch#CLARIFY}）
 * @param runnerScore 次名分
 * @param margin     领先幅度＝{@code topScore - runnerScore}
 * @param scoreByBranch 逐分支分值（不可变，键为全部 5 枚分支）
 * @param anchors    命中的意图动词锚（封闭词表子集，去重升序）
 * @param factAxes   命中的事实轴（声明序）
 * @param inputChars 本轮文本字符数
 * @author  项目迭代（路由与业务分支）
 */
public record RouteSignals(RouteBranch top,
                           int topScore,
                           RouteBranch runnerUp,
                           int runnerScore,
                           int margin,
                           Map<RouteBranch, Integer> scoreByBranch,
                           List<String> anchors,
                           List<RouteAnchors.FactAxis> factAxes,
                           int inputChars) {

    public RouteSignals {
        scoreByBranch = Map.copyOf(scoreByBranch);
        anchors = List.copyOf(anchors);
        factAxes = List.copyOf(factAxes);
    }

    /** 分值是否全零（"这句话没有任何在册锚"的显式形态，恒落澄清轨）。 */
    public boolean isSilent() {
        return topScore == 0;
    }

    /** 某分支的分值（无键视为 0，供交付物③列"竞争分支分"）。 */
    public int scoreOf(RouteBranch branch) {
        Integer value = scoreByBranch.get(branch);
        return value == null ? 0 : value;
    }
}
