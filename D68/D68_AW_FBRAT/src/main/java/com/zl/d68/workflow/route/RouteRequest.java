package com.zl.d68.workflow.route;

import com.zl.d68.workflow.route.RoutePrincipal;

import java.util.List;

/**
 * 路由入参（路由与业务分支，DEC-01 甲：<b>主链之前的一层，自带最小入参面</b>）。
 *
 * <p><b>与 {@code MainlineRequest} 的分工</b>：主链入参承载一条链的执行事实（runId／traceId／
 * retrieveEnabled／draftRequested 等 11 组件），本 record 只承载"判一句话需要什么"——
 * 文本、历史、用户显式动作位、身份投影。<b>本类没有 scene 组件</b>：场景合法性由主链 N1
 * 与 {@code EquipmentChatService#requireEquipmentScene} 判定（在册权威），路由层若再判一次
 * 就是第二套判定，跨代复核时两处会各自演化。若接管入口（DEC-02 甲 下仅登记差异，不实施），
 * 该顺序不变：先路由、再主链，主链的场景闸仍是终判。</p>
 *
 * <p><b>敏感面（R6 落地到类型上）</b>：本 record 无凭据组件、无 prompt 组件，
 * 文本字段只做长度统计（{@link #inputChars()}）——判定结果与台账都不携带原文。</p>
 *
 * @param message         本轮用户文本（可空串，空串恒落澄清轨）
 * @param previousMessages 同会话历史（用于设备号／故障码等延迟补全，可空表）
 * @param draftRequested  用户显式要求建工单的动作位（在册事实位，非路由层推断）
 * @param principal       服务端身份投影（{@link RoutePrincipal}，不可为 {@code null}）
 * @author  项目迭代（路由与业务分支）
 */
public record RouteRequest(String message,
                           List<String> previousMessages,
                           boolean draftRequested,
                           RoutePrincipal principal) {

    /** 无历史的单轮构造（在册样例集多数为此形制）。 */
    public static RouteRequest ofTurn(String message, RoutePrincipal principal) {
        return new RouteRequest(message, List.of(), false, principal);
    }

    /** 带显式建单动作位的构造（对应 {@code TICKET_DRAFT} 分支的高置信样例）。 */
    public static RouteRequest ofDraftIntent(String message, RoutePrincipal principal) {
        return new RouteRequest(message, List.of(), true, principal);
    }

    public RouteRequest {
        message = message == null ? "" : message;
        previousMessages = previousMessages == null ? List.of() : List.copyOf(previousMessages);
        if (principal == null) {
            throw new IllegalArgumentException("RT_REQUEST_PRINCIPAL_ABSENT: 身份投影不可为 null，"
                    + "无身份请显式传 RoutePrincipal.anonymous()");
        }
    }

    /** 本轮文本字符数（长度事实，供台账与证据件使用）。 */
    public int inputChars() {
        return message.length();
    }

    /** 本轮＋历史的总字符数（台账侧的"消费的过境文本"口径，与主链 {@code input_chars} 同义不同轴）。 */
    public int totalChars() {
        int sum = message.length();
        for (String history : previousMessages) {
            sum += history == null ? 0 : history.length();
        }
        return sum;
    }
}
