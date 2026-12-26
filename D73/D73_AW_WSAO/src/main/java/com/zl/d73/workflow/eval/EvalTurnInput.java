package com.zl.d73.workflow.eval;

import com.zl.d73.equipment.EquipmentFacts;
import com.zl.d73.workflow.route.RoutePrincipal;
import com.zl.d73.workflow.route.RouteRequest;

import java.util.List;

/**
 * 路由轴的输入投影（样例里可序列化的一轮用户输入）。
 *
 * <p><b>本件只做"投影→在册入参"的桥接，不做任何判定</b>（{@link #toRequest()}）。
 * 判定权威始终是 {@code IntentScorer}／{@code IntentRouter}／{@code RouteAuthorization}。
 * 之所以要这么一层：JSONL 里存的是四个布尔轴与八条设备事实轴的字面值，
 * 而 {@link RoutePrincipal} 有"身份缺席却携带权限事实即抛"的自证闸——
 * 把桥接写在这里，可以让装载期就复现该闸的异常，而不是让回放阶段莫名崩。</p>
 *
 * @param message        本轮用户话术（可空串，空串恒落澄清轨）
 * @param draftRequested 显式建单动作位（在册事实位，非路由层推断）
 * @param principal      身份投影（恒非 null）
 * @param facts          设备事实轴，可为 {@code null}（表示本轮无既有事实）
 * @param history        同会话历史（用于设备号／故障码延迟补全，可空表）
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
public record EvalTurnInput(String message,
                            boolean draftRequested,
                            RoutePrincipal principal,
                            EquipmentFacts facts,
                            List<String> history) {

    /** 输入轴位数（结构测试与交付物同源引用）。 */
    public static final int AXIS_WIDTH = 5;

    public EvalTurnInput {
        message = message == null ? "" : message;
        principal = principal == null ? RoutePrincipal.anonymous() : principal;
        history = history == null ? List.of() : List.copyOf(history);
    }

    /** 桥接到在册路由入参（唯一出口，禁在别处再拼一份 {@link RouteRequest}）。 */
    public RouteRequest toRequest() {
        if (history.isEmpty()) {
            return draftRequested
                    ? RouteRequest.ofDraftIntent(message, principal)
                    : RouteRequest.ofTurn(message, principal);
        }
        return new RouteRequest(message, history, draftRequested, principal);
    }

    /** 是否携带事实轴（证据件分列"有事实/无事实"两种样例形态）。 */
    public boolean carriesFacts() {
        return facts != null;
    }
}
