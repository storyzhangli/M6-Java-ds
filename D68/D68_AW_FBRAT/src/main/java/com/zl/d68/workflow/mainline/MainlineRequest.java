package com.zl.d68.workflow.mainline;

import com.zl.d68.workflow.mainline.MainlineStepRecord;

import java.util.List;
import java.util.Objects;

/**
 * 主链入参（显式字段白名单；任务书 §2.4＋§2.5，DEC-11 甲）。
 *
 * <p><b>为什么没有 {@code Map<String,Object>} 位</b>：既有 {@code ChatRequest.variables}
 * 是无约束 Map，主链若照抄，等于把"节点输入字段白名单"从契约表降级为运行时约定
 * （项目规范 §3.3／DEC-11 甲：核心契约用封闭类型与显式字段）。因此本 record 只收
 * 主链八节点确实消费的字段，其余一律不进——需要模板变量时由
 * {@code EquipmentChatService} 在<b>入口侧</b>组装 {@code ChatRequest} 后再派生本入参。</p>
 *
 * <p><b>零凭据字段</b>（R6 实质读法）：没有 token、口令、口令摘要、Authorization 原文；
 * 身份三轴（{@code tenantId}/{@code userId}/{@code owner}）只能由服务端解析后注入，
 * 请求体自报值不参与构造——这与 {@code AuthContext} 的 T2 断言面同一条纪律。</p>
 *
 * <p><b>prompt 原文只在本对象内存中过境，绝不落盘</b>：{@code latestMessage} 与
 * {@code previousMessages} 是执行必需（分类与检索的输入），但主链留痕
 * （{@link MainlineStepRecord}／{@code two_mainline_step}）只记
 * {@link #inputChars()} 这一长度事实，禁把原文写进任何列或证据件。</p>
 *
 * @param runId           链路标识，非空；与 {@code two_workflow_run.run_id}／
 *                        {@code two_workflow_state.run_id} 同轴（DEC-14 乙 联动键）
 * @param tenantId        租户，服务端可信身份，非空
 * @param userId          用户，同上，非空
 * @param owner           历史归属标识（{@code ChatHistoryService} 的 owner 轴），非空
 * @param sessionId       会话标识，允许空串（新会话），禁 {@code null}
 * @param traceId         追踪标识，非空；与工具台账 21 列 {@code trace_id} 同轴
 * @param scene           场景白名单值，非空（越界在 AUTHZ 段即拒）
 * @param latestMessage   本轮用户原文，非空（只过境，不落痕）
 * @param previousMessages 既有用户消息（时间升序），只读快照，允许空表
 * @param retrieveEnabled 是否启用引用检索（沿用 {@code ChatRequest.retrieveEnabled} 语义）
 * @param draftRequested  是否请求工单草稿轨（true 时 EMIT 走 {@code PENDING_APPROVAL}）
 * @author  项目迭代（确定性主流程实现）
 */
public record MainlineRequest(String runId,
                              String tenantId,
                              String userId,
                              String owner,
                              String sessionId,
                              String traceId,
                              String scene,
                              String latestMessage,
                              List<String> previousMessages,
                              boolean retrieveEnabled,
                              boolean draftRequested) {

    /** 会话轴缺省表示（无会话写空串，与 {@code WorkflowStatePO.sessionId} 同纪律，禁「无」/NA）。 */
    public static final String NO_SESSION = "";

    public MainlineRequest {
        requireText(runId, "ML_DEF_REQUEST_BLANK: runId");
        /* tenantId／userId 允许空串（禁 null）：生产入口在鉴权之前拿不到租户号，
           身份权威由 N1 提供。若在构造期拒空，主链在默认入口形状上直接抛异常
           （ML-10 首跑实测逼出的口径修正）；"身份列不可为空"真正生效的位置是落账侧
           ——{@code WorkflowMainline.identityOrEmpty} 把空值归一成 UNATTRIBUTED 哨兵。 */
        tenantId = requirePresent(tenantId, "ML_DEF_REQUEST_NULL: tenantId");
        userId = requirePresent(userId, "ML_DEF_REQUEST_NULL: userId");
        requireText(owner, "ML_DEF_REQUEST_BLANK: owner");
        requireText(traceId, "ML_DEF_REQUEST_BLANK: traceId");
        requireText(scene, "ML_DEF_REQUEST_BLANK: scene");
        /* latestMessage 允许空串但禁 null：空输入是 N1 的显式判定对象
           （{@code inputChars() == 0 → ARGS_INVALID}）。构造期就拒掉会让那条留痕臂
           永远不发生，"越界输入可核对"退化为口号。 */
        latestMessage = requirePresent(latestMessage, "ML_DEF_REQUEST_NULL: latestMessage");
        sessionId = sessionId == null ? NO_SESSION : sessionId;
        previousMessages = previousMessages == null
                ? List.of() : List.copyOf(previousMessages);
    }

    /** 构造一条"无草稿轨、不开引用检索"的最小入参（单测与入口侧通用）。 */
    public static MainlineRequest of(String runId, String tenantId, String userId, String owner,
                                     String sessionId, String traceId, String scene,
                                     String latestMessage, List<String> previousMessages) {
        return new MainlineRequest(runId, tenantId, userId, owner, sessionId, traceId, scene,
                latestMessage, previousMessages, false, false);
    }

    /**
     * 生成一枚合状态轴形态的 runId（前代 {@code EquipmentChatService} 无此概念，属本代新增位点）。
     *
     * <p>为什么由本 record 提供而不是入口自己拼：{@code WFS-} ＋ 32 位小写十六进制的形状
     * 权威在 {@code WorkflowStateEventPolicy.RUN_ID_PATTERN}，若入口另写一份生成器，
     * 两处规则就会漂移（D65 已为"事件键两式"专门立测）。本方法只做一次拼接，
     * 不引入新依赖，也不做"业务号段"之类的额外语义。</p>
     */
    public static String newRunId() {
        return "WFS-" + java.util.UUID.randomUUID().toString().replace("-", "");
    }

    /**
     * 分类节点的全量输入（既有消息＋本轮消息），序固定——
     * 这是「用固定输入验证各步骤顺序」里"固定输入"的唯一定义点，禁在别处再拼一次。
     */
    public List<String> messagesForClassification() {
        java.util.ArrayList<String> all = new java.util.ArrayList<>(previousMessages.size() + 1);
        all.addAll(previousMessages);
        all.add(latestMessage);
        return List.copyOf(all);
    }

    /** 过境文本总字符数（留痕列唯一可落盘的输入事实，零原文）。 */
    public int inputChars() {
        int n = latestMessage.length();
        for (String m : previousMessages) {
            n += m == null ? 0 : m.length();
        }
        return n;
    }

    /** 本入参的可日志投影：只有轴值与长度，绝不含消息原文（ML-7 敏感面闸自证）。 */
    @Override
    public String toString() {
        return "MainlineRequest{run=" + runId + ", tenant=" + tenantId + ", scene=" + scene
                + ", sessionChars=" + sessionId.length() + ", inputChars=" + inputChars()
                + ", retrieveEnabled=" + retrieveEnabled + ", draftRequested=" + draftRequested
                + ", trace=" + traceId + "}";
    }

    private static void requireText(String value, String message) {
        Objects.requireNonNull(value, message);
        if (value.trim().isEmpty()) {
            throw new IllegalArgumentException(message);
        }
    }

    /** 只禁 null、允许空串的必填位（与 {@link #requireText} 的"禁空白"分工不同，见构造器注释）。 */
    private static String requirePresent(String value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }
}
