package com.zl.d72.workflow.route;

import com.zl.d72.equipment.EquipmentFacts;
import com.zl.d72.workflow.route.RouteAuthorization;
import com.zl.d72.workflow.route.RouteConfidence;
import com.zl.d72.workflow.route.RouteDecision;
import com.zl.d72.workflow.route.RouteRequest;

import java.util.Objects;

/**
 * 意图路由器（主件：<b>把一句话判到唯一在册分支，或落澄清／拒绝</b>）。
 *
 * <p><b>三段固定顺序，无旁路</b>：打分（{@link IntentScorer}）→ 档位（{@link RouteConfidence#of}）
 * → 准入（{@link RouteAuthorization}）。顺序写死在一处：
 * <b>先判置信再判权限</b>。这个次序是有意的——低置信时连分支都不确定，
 * 谈不上"哪个分支需要什么权限"；若先判权限，用户会得到一条"你没权限查工单"的拒绝，
 * 而真实情况是系统压根没读懂他问的是工单。两条出口的语义不同，不可互换（{@code RT-3}／{@code RT-4} 分族各测）。</p>
 *
 * <p><b>零副作用是本件的边界</b>：本类<b>不注入</b>任何工具端口、仓储、模型客户端或容器上下文，
 * 因此"未授权分支不触碰执行体"（R4）与"低置信不派发"（R3）是结构性事实而非约定——
 * 想调用也没有可调的东西。入口若接管（DEC-02 甲 下仅登记），由调用方拿 {@link RouteDecision#dispatched()}
 * 决定是否转交既有执行体，判定层与派发层分离。</p>
 *
 * <p><b>与主链零耦合</b>：不引用 {@code WorkflowMainline}，不改链长常量，
 * 八节点拓扑与 15 条边仍是 D64 的单源（{@code RT-7} 有源码面闸，
 * 一旦本包出现自建拓扑即红）。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
public final class IntentRouter {

    /** 零锚依据码。 */
    public static final String REASON_NO_ANCHOR = "NO_ANCHOR_HIT";

    /** 领先不足依据码。 */
    public static final String REASON_LOW_MARGIN = "LOW_MARGIN";

    /** 主名与次名同分（并列）依据码——独立于"分数太低"，排障时要能分辨。 */
    public static final String REASON_TIE = "ANCHOR_TIE";

    private final IntentScorer scorer;
    private final RouteAuthorization authorization;

    public IntentRouter() {
        this(new IntentScorer(), new RouteAuthorization());
    }

    public IntentRouter(IntentScorer scorer, RouteAuthorization authorization) {
        this.scorer = Objects.requireNonNull(scorer, "scorer");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
    }

    /** 无既有事实轴的判定（单句、零上下文的在册样例形态）。 */
    public RouteDecision route(RouteRequest request) {
        return route(request, null);
    }

    /**
     * 完整判定。
     *
     * @param request 路由入参（含文本、显式动作位、身份投影）
     * @param facts   {@code EquipmentInformationExtractor} 的现算结论，可为 {@code null}
     */
    public RouteDecision route(RouteRequest request, EquipmentFacts facts) {
        Objects.requireNonNull(request, "request");
        RouteSignals signals = scorer.score(request.message(), facts, request.draftRequested());
        RouteConfidence confidence = RouteConfidence.of(signals.topScore(), signals.margin());

        if (confidence.mustClarify()) {
            return RouteDecision.clarify(confidence, signals, clarifyReason(signals));
        }
        RouteAuthorization.Verdict gate = authorization.authorize(signals.top(), request.principal());
        if (!gate.allowed()) {
            return RouteDecision.denied(signals.top(), confidence, signals, gate.failureCode());
        }
        return RouteDecision.dispatched(signals.top(), confidence, signals);
    }

    /** 澄清成因（三码封闭：无锚／并列／领先不足，交付物③按此分桶统计）。 */
    private static String clarifyReason(RouteSignals signals) {
        if (signals.isSilent()) {
            return REASON_NO_ANCHOR;
        }
        if (signals.margin() == 0) {
            return REASON_TIE;
        }
        return REASON_LOW_MARGIN;
    }
}
