package com.zl.d73.workflow.approval;

import com.zl.d73.common.ResultCode;
import com.zl.d73.tool.draft.TicketDraftStatus;
import com.zl.d73.workflow.approval.ApprovalFlowContext;
import com.zl.d73.workflow.approval.ApprovalFlowDecision;
import com.zl.d73.workflow.approval.ApprovalFlowEvent;
import com.zl.d73.workflow.model.WorkflowNode;
import com.zl.d73.workflow.state.WorkflowRunState;
import com.zl.d73.workflow.state.WorkflowStateEventPolicy;

/**
 * 审批判定纯函数（DEC-02 甲 主件；<b>零 Spring、零库访问、零时钟自取</b>）。
 *
 * <p><b>判定序固定四闸</b>（顺序即优先级，禁调换——调换会改变同一输入的输出）：</p>
 * <ol>
 *   <li><b>权限闸</b>：非管理员或审批入口已回 {@code APPROVAL_FORBIDDEN}/{@code _DRAFT_NOT_FOUND}
 *       → {@link ApprovalFlowEvent#DENIED_FORBIDDEN}（DEC-11 甲：零副作用，状态轴不动）；</li>
 *   <li><b>幂等闸</b>：{@code APPROVAL_IDEMPOTENT_REPLAY}／{@code APPROVAL_ALREADY_DECIDED}／
 *       {@code APPROVAL_IDEMPOTENCY_CONFLICT} → {@link ApprovalFlowEvent#DUPLICATE_REPLAYED}
 *       （DEC-12 甲：重复批准<b>不在状态轴计第二笔</b>）；</li>
 *   <li><b>时效闸</b>：视图态 {@code EXPIRED} 或 {@code APPROVAL_TICKET_EXPIRED}
 *       → {@link ApprovalFlowEvent#WINDOW_LAPSED}（时效权威委托
 *       {@code TicketDraftExpiryPolicy}，本件只读其派生结果，禁自算 deadline）；</li>
 *   <li><b>迁移闸</b>：仅当上述三闸放行，才按生效裁决给出目标执行态；迁移合法性一律由
 *       {@code WorkflowStateTransitions#assertLegal} 在 {@link ApprovalFlowDecision}
 *       构造期复核，<b>本代禁自建邻接表</b>。</li>
 * </ol>
 *
 * <p><b>为什么先权限后幂等</b>：越权者不应能通过「重放一个别人的键」探测该键是否存在——
 * 若幂等闸在前，非管理员会拿到 {@code DUPLICATE_REPLAYED} 而非 {@code FORBIDDEN}，
 * 等于把草稿存在性泄露给无权限方。在册 {@code TicketApprovalService} 亦按同一顺序判定，
 * 本件的目的是让「即使服务侧漏判，工作流侧也不会放行」。</p>
 *
 * <p><b>与 {@code WorkflowFailureCode} 的关系</b>（DEC-08 甲）：本件的 {@code reasonCode}
 * 是<b>判定轴的机读码</b>（{@code AP_FLOW_*}），不复用 18 枚 {@code WorkflowFailureCode}——
 * 那些码属于「节点失败」轴，而本代多数判定并不失败（重复批准是正常回显、驳回是业务终局）。
 * 需要落库的失败码仍由 {@code ApprovalSuspensionService} 映射到在册码（越权→
 * {@code TOOL_DENIED_ROLE}），零扩枚。</p>
 *
 * <p><b>R2 新增：{@link #decidePreflight}（八道写前闸）</b>。R1 只有 {@link #decide}——它按设计
 * 在「审批已经返回之后」判定，于是任何一次调用都会先落一行审批记录（在册 {@code approve}
 * 对注定不生效的败方路径也写 {@code effective=false} 行，D-03）。R2 任务书把验收口径改为
 * 「非法状态／越权／关联不匹配时，审批写操作调用次数必须为 0」，故本文件<b>同一权威</b>内
 * 增加写前判定：同一批 {@code AP_FLOW_*} 码、同一条闸序原则（权限先于幂等），
 * 不另立第二套判定件（§二.4）。两函数的关系是「先 {@code decidePreflight} 决定能不能写，
 * 通过后写入，再 {@code decide} 决定放行到哪个态」。</p>
 *
 * @author 项目迭代（人工审批与暂停恢复；R2 前置校验）
 */
public final class ApprovalFlowPolicy {

    /** 判定闸数（交付物「审批状态流」表的口径基线）。 */
    public static final int JUDGE_STAGES = 4;

    /** 判定码前缀（封闭命名空间，供结构测试扫描本代新增码是否越界）。 */
    public static final String REASON_PREFIX = "AP_FLOW_";

    /** 无权限批准（服务端角色闸或身份不可见）。 */
    public static final String REASON_ROLE_DENIED = REASON_PREFIX + "ROLE_DENIED";

    /** 草稿对当前身份不可见（在册 4042 文案即「不存在或不可见」，归权限轴）。 */
    public static final String REASON_DRAFT_INVISIBLE = REASON_PREFIX + "DRAFT_INVISIBLE";

    /** 审批参数非法（在册 4003），未产生任何裁决。 */
    public static final String REASON_ARGS_INVALID = REASON_PREFIX + "ARGS_INVALID";

    /** 审批审计写入不可用（在册 5003）：裁决已回滚，故不得放行续跑。 */
    public static final String REASON_AUDIT_UNAVAILABLE = REASON_PREFIX + "AUDIT_UNAVAILABLE";

    /** 重复批准／已裁决／键冲突：回显历史，不改轴。 */
    public static final String REASON_IDEMPOTENT_REPLAY = REASON_PREFIX + "IDEMPOTENT_REPLAY";

    /** 审批窗口失效（视图态），库内草稿态仍为待审。 */
    public static final String REASON_WINDOW_LAPSED = REASON_PREFIX + "WINDOW_LAPSED";

    /** 裁决未生效且不属上述任一族（防御位，正常路径不可达）。 */
    public static final String REASON_NOT_EFFECTIVE = REASON_PREFIX + "NOT_EFFECTIVE";

    /** 挂起行不在可推进位置（非 {@code WAITING_APPROVAL}，含已终态）。 */
    public static final String REASON_STATE_NOT_PAUSED = REASON_PREFIX + "STATE_NOT_PAUSED";

    /** 批准放行。 */
    public static final String REASON_APPROVED = REASON_PREFIX + "APPROVED";

    /** 驳回结束且理由已由权威载体留存。 */
    public static final String REASON_REJECTED_REASON_KEPT = REASON_PREFIX + "REJECTED_REASON_KEPT";

    /** 裁决态不可识别（库内值被代际外写入时显形，禁静默当作批准）。 */
    public static final String REASON_DECISION_UNKNOWN = REASON_PREFIX + "DECISION_UNKNOWN";

    private ApprovalFlowPolicy() {
        throw new AssertionError("纯函数判定件禁实例化");
    }

    /**
     * 按四闸序判定一次审批动作。
     *
     * @param ctx 判定上下文（只带轴值）
     * @return 判定输出（三轴互检在构造期完成）
     */
    public static ApprovalFlowDecision decide(ApprovalFlowContext ctx) {
        if (ctx == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 判定上下文不可为 null");
        }
        // 闸 1 权限
        if (!ctx.roleAdmin() || ctx.approvalCode() == ResultCode.APPROVAL_FORBIDDEN) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.DENIED_FORBIDDEN, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_ROLE_DENIED, false);
        }
        if (ctx.approvalCode() == ResultCode.APPROVAL_DRAFT_NOT_FOUND) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.DENIED_FORBIDDEN, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_DRAFT_INVISIBLE, false);
        }
        // 闸 2 幂等（先于时效：重放者不应因窗口已过而被改判为「过期」，那会让同一键两次调用得到不同结论）
        // 注意：**新鲜度只由业务码判定，不由库内态判定**。一次成功批准的直接后果就是
        // storedStatus 变成 APPROVED／REJECTED，若以「库内已终态」当重复依据，主轨会被自己判成重放。
        if (ctx.replayed()) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.DUPLICATE_REPLAYED, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_IDEMPOTENT_REPLAY, ctx.alreadyDecided());
        }
        // 闸 3 时效
        if (ctx.windowLapsed() || ctx.approvalCode() == ResultCode.APPROVAL_TICKET_EXPIRED) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.WINDOW_LAPSED, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_WINDOW_LAPSED, false);
        }
        if (ctx.approvalCode() == ResultCode.APPROVAL_ARGS_INVALID) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_ARGS_INVALID, false);
        }
        if (ctx.approvalCode() == ResultCode.APPROVAL_AUDIT_UNAVAILABLE) {
            // I2 同族：审计没落账＝这次审批不存在，绝不能据此推进执行轴。
            return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_AUDIT_UNAVAILABLE, false);
        }
        if (!ctx.effective()) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_NOT_EFFECTIVE, false);
        }
        // 闸 4 迁移
        if (!ctx.pausedAtApproval()) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_STATE_NOT_PAUSED, ctx.reasonRecorded());
        }
        TicketDraftStatus stored = ctx.storedStatus();
        if (stored == TicketDraftStatus.APPROVED) {
            // 在册边原话（WorkflowStateTransitions 的 WAITING_APPROVAL 组注释）＝「批→SUCCEEDED」：
            // 批准让<b>这次等待</b>以成功收口，而「继续做下去」是 DEC-04 甲 的另一次 run，
            // 不把两者压成一笔迁移，才不会与前代 I2／闸 1 打架。
            return ApprovalFlowDecision.advance(ApprovalFlowEvent.APPROVE_RELEASED,
                    WorkflowRunState.WAITING_APPROVAL, WorkflowRunState.SUCCEEDED,
                    WorkflowNode.AUDIT, ctx.viewStatus(), REASON_APPROVED, true);
        }
        if (stored == TicketDraftStatus.REJECTED) {
            return ApprovalFlowDecision.advance(ApprovalFlowEvent.REJECT_CLOSED,
                    WorkflowRunState.WAITING_APPROVAL, WorkflowRunState.CANCELLED,
                    WorkflowNode.APPROVAL, ctx.viewStatus(), REASON_REJECTED_REASON_KEPT, true);
        }
        return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, ctx.stateFrom(),
                ctx.viewStatus(), REASON_DECISION_UNKNOWN, false);
    }

    /** 挂起核验通过：草稿待审且挂起行确在 {@code WAITING_APPROVAL}（本臂零库面写）。 */
    public static final String REASON_SUSPENDED = REASON_PREFIX + "SUSPENDED";

    /** 挂起行缺失：读不到该 runId 的状态行，禁把「没查到」当「已挂起」。 */
    public static final String REASON_NO_PAUSED_ROW = REASON_PREFIX + "NO_PAUSED_ROW";

    /** 租户轴不符：挂起行的租户与请求租户不同（R2 新增；在册 {@code findByRunId} 无租户谓词）。 */
    public static final String REASON_TENANT_MISMATCH = REASON_PREFIX + "TENANT_MISMATCH";

    /** 草稿轴不符：挂起行已带 {@code draft_id} 却与本次审批的草稿不同（R2 新增，防跨草稿恢复）。 */
    public static final String REASON_DRAFT_MISMATCH = REASON_PREFIX + "DRAFT_MISMATCH";

    /** 审批入参在册闸预判失败（R2 新增：裁决字面／备注／幂等键在<b>写之前</b>即不合法）。 */
    public static final String REASON_PREFLIGHT_ARGS = REASON_PREFIX + "PREFLIGHT_ARGS";

    /**
     * 前置校验闸数（R2 新增；与 {@link #decidePreflight} 的判据分支数逐字对账）。
     *
     * <p>枚数为 <b>8</b> 而非 9：时效（过期）刻意留在写后判定——在册 D-03 要求过期尝试仍落
     * 一行 {@code effective=0} 供审计回溯，前移等于销毁那类证据（R2 boot 实测纠偏，
     * 依据 {@code ApprovalFlowBootTest#expiredApprovalStaysPending}）。</p>
     */
    public static final int PREFLIGHT_STAGES = 8;

    /** 判定码全集（供结构测试现算枚数与 {@code AP_FLOW_} 前缀一致性对账）。 */
    public static String[] reasonCodes() {
        return new String[] {
            REASON_ROLE_DENIED, REASON_DRAFT_INVISIBLE, REASON_ARGS_INVALID,
            REASON_AUDIT_UNAVAILABLE, REASON_IDEMPOTENT_REPLAY, REASON_WINDOW_LAPSED,
            REASON_NOT_EFFECTIVE, REASON_STATE_NOT_PAUSED, REASON_APPROVED,
            REASON_REJECTED_REASON_KEPT, REASON_DECISION_UNKNOWN, REASON_SUSPENDED,
            REASON_NO_PAUSED_ROW, REASON_TENANT_MISMATCH, REASON_DRAFT_MISMATCH,
            REASON_PREFLIGHT_ARGS,
        };
    }

    /**
     * 审批<b>写入之前</b>的前置校验上下文（R2／P1-01）。
     *
     * <p>与 {@link ApprovalFlowContext} 的分工：后者是「审批已经返回之后」的判定轴，
     * 前者是「一次写都不许发生」的判定轴。二者共用本文件与同一批 {@code AP_FLOW_*} 码，
     * 故判定权威仍然只有一处（§二.4 禁复制第二套状态机／判定序）。</p>
     *
     * <p><b>为什么把「无挂起行」建模为 {@code pausedState=null} 而非 {@code CREATED}</b>：
     * 在册 {@code readPausedRow} 缺行时若回退成某个真实态，判定轴就会把「查不到」当成
     * 「查到一个非挂起态」，两类事实在审计上会混成一码（R1 的 {@code RowAxis.missing} 同源口径）。</p>
     *
     * @param requestTenantId      可信租户
     * @param requestDraftId       本次审批的草稿标识
     * @param pausedRowPresent     是否读到挂起状态行
     * @param pausedTenantId       挂起行租户（缺行时空串）
     * @param pausedState          挂起行执行态（缺行时 {@code null}）
     * @param pausedDraftId        挂起行在册 {@code draft_id}（本仓主链当前写空串，故可空）
     * @param roleAdmin            角色轴（由调用方从 {@code AuthContext#isAdmin()} 投影，本件不判角色）
     * @param viewCode             在册只读视图的业务码
     * @param viewStatus           只读视图的视图态（可空：4042 不回填）
     * @param draftVisible         草稿行在该可信租户下确实存在（来自前置只读口）。无读口时调用方传
     *                             {@code true}＝<b>不额外主张</b>：本闸不因「没查」而误拒，
     *                             也不因「查过且没有」而放行。
     * @param priorApprovalPresent 该幂等键上是否已有历史裁决行
     * @param argsValid            裁决字面／备注／幂等键是否过在册闸
     * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
     */
    public record Preflight(String requestTenantId, String requestDraftId, boolean pausedRowPresent,
                            String pausedTenantId, WorkflowRunState pausedState, String pausedDraftId,
                            boolean roleAdmin, ResultCode viewCode, TicketDraftStatus viewStatus,
                            boolean draftVisible, boolean priorApprovalPresent, boolean argsValid) {

        /** 轴位数（结构测试现算对账）。 */
        public static final int AXIS_WIDTH = 12;

        public Preflight {
            if (requestTenantId == null || requestTenantId.isBlank()) {
                throw new IllegalArgumentException("AP_FLOW_REJECT_IDENTITY_BLANK: 前置校验必须有可信租户轴");
            }
            WorkflowStateEventPolicy.requireValidDraftId(requestDraftId);
            pausedTenantId = pausedTenantId == null ? "" : pausedTenantId;
            pausedDraftId = pausedDraftId == null ? "" : pausedDraftId;
            if (!pausedRowPresent && (pausedState != WorkflowRunState.CREATED
                    || !pausedTenantId.isEmpty() || !pausedDraftId.isEmpty())) {
                throw new IllegalArgumentException("AP_FLOW_REJECT_PREFLIGHT_FORM: 声明缺行却携带非占位的"
                        + "挂起轴值（缺行一律以 CREATED 占位，与 R1 的 RowAxis.missing 同形制）");
            }
            if (pausedState == null) {
                throw new IllegalArgumentException("AP_FLOW_REJECT_PREFLIGHT_FORM: 起始态不可为 null"
                        + "（判定轴要求 fromState 必填，缺行请填 CREATED 占位）");
            }
            if (viewCode == null) {
                throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 只读视图业务码不可为 null");
            }
        }

        /** 挂起行的 {@code draft_id} 轴是否真的可用于一致性对账（本仓主链当前写空串⇒{@code false}）。 */
        public boolean draftAxiallyBound() {
            return !pausedDraftId.isEmpty();
        }
    }

    /**
     * 前置校验判定：任一硬条件不满足即返回<b>不放行</b>判定，全部通过返回 {@code null}
     * （{@code null}＝「可以往下走」，由 {@link #preflightPassed} 提供布尔读法，禁调用方自判空）。
     *
     * <p><b>闸序（8 道，与 {@link #PREFLIGHT_STAGES} 对账）及其不可交换的理由</b>：</p>
     * <ol>
     *   <li>入参闸——在册闸自己都拒的输入，不必去读库（省一次无谓 SELECT，也不给探测留时序差）；</li>
     *   <li>挂起行存在；</li>
     *   <li><b>租户一致</b>（先于状态闸：跨租户时连「它处于什么态」都不该被判定，否则泄露他链进度）；</li>
     *   <li>状态必须 {@code WAITING_APPROVAL}；</li>
     *   <li>草稿轴一致（挂起行带 {@code DR-} 时必须全等）；</li>
     *   <li>权限闸（与 {@link #decide} 同序：权限先于幂等，防键存在性探测）；</li>
     *   <li>可见性闸（在册 4042）；</li>
     *   <li>历史裁决闸（该幂等键已有行⇒重复，<b>写之前</b>即拒，这是 R2 相对 R1 的实质改动）。</li>
     * </ol>
     *
     * <p><b>时效闸为何缺席</b>：过期是「裁决不生效」而不是「不许裁决」。在册 D-03 要求过期尝试
     * 仍写一行 {@code effective=0} 供回溯，任务书 P1-01 的零写清单（不存在／终态／状态不匹配／
     * draft 不匹配／无权限）也不含过期，故本方法对过期放行、由 {@link #decide} 在写后判
     * {@code WINDOW_LAPSED}（状态轴与恢复任务仍为零写）。</p>
     */
    public static ApprovalFlowDecision decidePreflight(Preflight pre) {
        if (pre == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 前置校验上下文不可为 null");
        }
        // 闸 1 入参（在册 decisionOf／validateComment／keyOf 的预演结论）
        if (!pre.argsValid()) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, pre.pausedState(),
                    draftAxis(pre), REASON_PREFLIGHT_ARGS, false);
        }
        // 闸 2 挂起行存在（缺行以 CREATED 占位，判定轴要求 fromState 必填）
        if (!pre.pausedRowPresent()) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, pre.pausedState(),
                    draftAxis(pre), REASON_NO_PAUSED_ROW, false);
        }
        // 闸 3 租户一致
        if (!pre.requestTenantId().equals(pre.pausedTenantId())) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.DENIED_FORBIDDEN, pre.pausedState(),
                    draftAxis(pre), REASON_TENANT_MISMATCH, false);
        }
        // 闸 4 必须停在人工审批位（含「已 SUCCEEDED／CANCELLED」两形，R2 验收 T02／T03）
        if (pre.pausedState() != WorkflowRunState.WAITING_APPROVAL) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, pre.pausedState(),
                    draftAxis(pre), REASON_STATE_NOT_PAUSED, false);
        }
        // 闸 5 草稿轴一致
        if (pre.draftAxiallyBound() && !pre.pausedDraftId().equals(pre.requestDraftId())) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, pre.pausedState(),
                    draftAxis(pre), REASON_DRAFT_MISMATCH, false);
        }
        // 闸 6 权限
        if (!pre.roleAdmin() || pre.viewCode() == ResultCode.APPROVAL_FORBIDDEN) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.DENIED_FORBIDDEN, pre.pausedState(),
                    draftAxis(pre), REASON_ROLE_DENIED, false);
        }
        // 闸 7 可见性（在册 4042 与「草稿行在该租户下确实不存在」两形同码：对请求方是同一件事）
        if (pre.viewCode() == ResultCode.APPROVAL_DRAFT_NOT_FOUND || !pre.draftVisible()) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.DENIED_FORBIDDEN, pre.pausedState(),
                    draftAxis(pre), REASON_DRAFT_INVISIBLE, false);
        }
        // 闸 8 历史裁决（写前重复探测；在册 uk 仍是并发兜底，本闸只负责「不必先写再补」）
        if (pre.priorApprovalPresent()) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.DUPLICATE_REPLAYED, pre.pausedState(),
                    draftAxis(pre), REASON_IDEMPOTENT_REPLAY, true);
        }
        // 时效<b>不进写前闸</b>（R2 实测纠偏，任务书 P1-01 第 8 轮修订）：在册 D-03 要求
        // 「注定不生效的过期尝试仍落一行 effective=0」用于回溯谁试过（R1 的 E2E-05 真库留痕）。
        // 把它前移成写前拒绝会直接删掉那行审计证据，且任务书的零写清单里没有过期项，
        // 故过期沿用 R1 的写后判定通路（decide 判 WINDOW_LAPSED，状态轴与恢复任务均为零写）。
        return null;
    }

    /** 前置校验是否全部通过（{@code null} 判定即「放行去写」的显式读法）。 */
    public static boolean preflightPassed(Preflight pre) {
        return decidePreflight(pre) == null;
    }

    /**
     * 判定轴的草稿态取值（{@code null} 视图态退到「待审」保守位）。
     *
     * <p>在册 {@code TicketApprovalService} 对 4042／4003／5003 三类返回<b>不回填</b>草稿态，
     * 而 {@link ApprovalFlowDecision} 要求 {@code draftStatus} 必填。R1 在服务侧用
     * {@code PENDING_APPROVAL} 兜同一件事（见 {@code ApprovalSuspensionService#decideAfter}），
     * 本代沿用同一保守形制：写前被拒的动作本来就不改草稿态，填「待审」是与库面一致的陈述。</p>
     */
    private static TicketDraftStatus draftAxis(Preflight pre) {
        return pre.viewStatus() == null ? TicketDraftStatus.PENDING_APPROVAL : pre.viewStatus();
    }
}
