package com.zl.d73.equipment;

import com.zl.d73.common.ResultCode;
import com.zl.d73.dto.ChatRequest;
import com.zl.d73.equipment.dto.EquipmentChatResponse;
import com.zl.d73.equipment.model.EquipmentTicketCandidate;
import com.zl.d73.history.ChatHistoryService;
import com.zl.d73.history.model.ChatSession;
import com.zl.d73.history.model.HistoryMessage;
import com.zl.d73.knowledge.retrieval.RetrievalException;
import com.zl.d73.logging.TraceIdFilter;
import com.zl.d73.prompt.model.PromptTemplateEntity;
import com.zl.d73.workflow.failure.LoopGuard;
import com.zl.d73.workflow.failure.WorkflowRecoveryController;
import com.zl.d73.workflow.mainline.MainlineRequest;
import com.zl.d73.workflow.mainline.MainlineResult;
import com.zl.d73.workflow.mainline.MainlineState;
import com.zl.d73.workflow.mainline.WorkflowClarificationText;
import com.zl.d73.workflow.mainline.WorkflowMainline;
import com.zl.d73.workflow.route.RouteBranch;
import com.zl.d73.workflow.route.entry.RouteEntryDispatcher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 设备客服/技术工程师入口（D66 起：只负责入口约束与响应组装，链路推进交主链）。
 *
 * <p><b>本类在 D66 之前的形状</b>（{@code chatLocked:87-129} 实测）：它自己按
 * 历史读取 → 事实抽取 → 澄清判定 → 候选生成 → 模板解析 → {@code prepare} →
 * 澄清/编排分流 → 落轮 的顺序手写了一条固定链。那条链的<b>顺序与分岔没有任何守卫</b>：
 * 少调一次 {@code assess}、把 {@code completeTurn} 挪到 {@code prepare} 之前、
 * 或在澄清轨误调模型，都能编译通过并正常工作，只是行为静默漂移。</p>
 *
 * <p><b> 的改动（DEC-04 乙）</b>：上述推进整体迁入
 * {@link WorkflowMainline}——顺序由 {@code WorkflowDefinition} 的在册拓扑决定，
 * 阶段与失败码由 {@code WorkflowContracts} 的八行契约校验，每步结论同时落
 * {@code two_mainline_step} 与 {@code two_workflow_state}（DEC-06 乙／DEC-14 乙）。
 * 本类因此从 7 个协作者降到 2 个，只保留三件事：
 * 场景白名单前置（保护锁获取顺序）、历史消息窗口读取（主链的输入准备）、
 * 响应体 16 参组装（对外契约，逐字不变）。</p>
 *
 * <p><b>本类刻意保留的两处前代语义</b>：</p>
 * <ol>
 *   <li>分段锁与"同会话串行"不变——主链本身无并发假设，串行化是入口侧的既有保证，
 *       移进主链反而会让"一次 run"的边界与锁边界纠缠；</li>
 *   <li>澄清轮的 {@code mode=rules}／{@code model=deterministic-equipment-rules} 与
 *       无据直答的 {@code mode/model/mocked/citations} 全部取主链槽位原值
 *       （由 {@code WorkflowMainline} 的两轨分别保证，见其 {@code emit} 注释），
 *       本类不再自行决定任何一轴取值——这正是"零第二套产出路径"的可核对形态。</li>
 * </ol>
 *
 * ① 场景越白名单仍然抛 {@link IllegalArgumentException}（由本类前置，与主链 N1 同源集合）；
 * ② 新增：开启权限体系（{@code app.access.enabled=true}）但请求无可信身份时，
 * 主链 N1 fail-closed，本类把它转成 {@link RetrievalException} 走既有 4001 通道——
 * 前代该入口不校验身份，因此这是<b>收紧</b>而非放宽；
 * ③ 新增：开启 {@code retrieveEnabled=true} 而向量库无可用命中时，
 * 返回"未检索到可核验来源"的受控文本（HTTP 200），不再给无引用答案。</li>
 *
 * <p>会话主存储与上下文窗口全部复用 {@link ChatHistoryService}，本类不拥有独立会话状态。
 * 同会话请求通过固定数量分段锁串行执行，避免两轮同时读取同一事实快照后交错落库；
 * 当前适用于单实例部署，多实例时仍由数据库序号唯一约束保留最终一致性边界。</p>
 *
 * @author  项目迭代（确定性主流程实现，DEC-04 乙）
 */
@Slf4j
@Service
public class EquipmentChatService {

    private static final int LOCK_STRIPES = 64;

    private final ReentrantLock[] sessionLocks = createLocks();

    private final WorkflowMainline mainline;

    private final ChatHistoryService historyService;

    /**
     * 入口派发器（R2 接管位）。可为 {@code null}＝装配形态里没有入口派发件
     * （前代两参构造与无 R2 装配的本地形态），此时本轮行为与 R1 逐字一致。
     */
    private final RouteEntryDispatcher routeEntryDispatcher;

    /**
     * 恢复控制器（灰度位）。可为 {@code null}＝装配形态里没有恢复件
     * （{@code app.workflow.recovery.enabled=false}，或前代构造），
     * 此时本轮行为与 D67R2 <b>逐字一致</b>：一次请求恰好一次 run。
     */
    private final WorkflowRecoveryController recoveryController;

    /** 跨分支派发后响应的 {@code mode} 轴取值（与主链的 {@code rag}/{@code rules} 并列可辨）。 */
    private static final String MODE_ROUTED = "routed";

    public EquipmentChatService(WorkflowMainline mainline, ChatHistoryService historyService) {
        this(mainline, historyService, (RouteEntryDispatcher) null, (WorkflowRecoveryController) null);
    }

    /**
     * 生产装配形制：入口派发器与恢复控制器均经 {@link ObjectProvider} 取
     * （缺件即回落前代行为，不炸容器）。
     *
     * <p>身份轴不在本类参数里：派发器自行从服务端上下文投影（见
     * {@code RouteEntryDispatcher#trustedPrincipal()}），本类因此也无法把调用方自报的身份传给路由。</p>
     */
    @Autowired
    public EquipmentChatService(WorkflowMainline mainline, ChatHistoryService historyService,
                               ObjectProvider<RouteEntryDispatcher> dispatcherProvider,
                               ObjectProvider<WorkflowRecoveryController> recoveryProvider) {
        this(mainline, historyService, dispatcherProvider.getIfAvailable(),
                recoveryProvider.getIfAvailable());
    }

    /** 显式装配形制（测试与手工组装用；R2 三参形制保留，恢复位缺省为关）。 */
    public EquipmentChatService(WorkflowMainline mainline, ChatHistoryService historyService,
                               RouteEntryDispatcher routeEntryDispatcher) {
        this(mainline, historyService, routeEntryDispatcher, (WorkflowRecoveryController) null);
    }

    /** 显式装配形制（含恢复位；传 {@code null}＝关闭重驱，与不装配等价）。 */
    public EquipmentChatService(WorkflowMainline mainline, ChatHistoryService historyService,
                               RouteEntryDispatcher routeEntryDispatcher,
                               WorkflowRecoveryController recoveryController) {
        this.mainline = mainline;
        this.historyService = historyService;
        this.routeEntryDispatcher = routeEntryDispatcher;
        this.recoveryController = recoveryController;
    }

    /**
     * 执行一轮设备对话。默认关闭知识检索；显式开启时引用仍由既有检索器真实命中产生。
     *
     * <p>入参 {@code owner} 是历史归属位（由控制器解析），不是租户号——主链在 N1 取到
     * 可信身份后会以权威值覆盖落账用的身份列（见 {@code WorkflowMainline#tenantOf}）。</p>
     */
    public EquipmentChatResponse chat(ChatRequest request, String owner) {
        requireEquipmentScene(request.getScene());
        ReentrantLock lock = lockFor(request.getSessionId());
        lock.lock();
        try {
            return chatLocked(request, owner);
        } finally {
            lock.unlock();
        }
    }

    /**
     * 关联号取号（R1／DEC-R1-03）：入站可信 TraceId 优先，无过滤器上下文才回落 {@code fallback}。
     *
     * <p>{@link TraceIdFilter#currentTraceId()} 的值已由在册
     * {@code sanitizeInboundRequestId} 过形制闸（含空白与控制符剔除），故本处无需二次校验；
     * 取不到值只说明当前线程不在 HTTP 过滤器作用域内（如 MCP stdio 直调、单测直调服务），
     * 此时回落位仍给一枚合法形制的关联号，禁落空串——空串会让路由台账与主链步序断轴。</p>
     */
    private static String inboundTraceId(String fallback) {
        String inbound = TraceIdFilter.currentTraceId();
        return inbound == null || inbound.isBlank() ? fallback : inbound;
    }

    /** 固定主链驱动的一次设备对话（本方法内零业务判定，除响应组装外无分支）。 */
    private EquipmentChatResponse chatLocked(ChatRequest request, String owner) {
        List<String> previous = loadPreviousUserMessages(request, owner);
        String runId = MainlineRequest.newRunId();
        /* R1（P1-1，DEC-R1-03）：关联号取号改为「入站可信 TraceId 优先、缺失才回落 runId」。
           基线口径是 traceId 直接复用 runId，导致 HTTP 侧 X-Request-Id 与库面 trace_id
           两轴不同名——跨请求（首问→审批→恢复）无法归同一桶。回落位保留 runId 形态
           是为了非 HTTP 入口（无过滤器上下文）仍持合法形制关联号，不产生空轴。
           traceId 与 runId 依旧是两枚互不替代的轴：重驱换新 runId、traceId 不变
           （同 WorkflowRecoveryController#deriveRedriveRequest 的在册纪律）。 */
        String traceId = inboundTraceId(runId);

        /* R2（DEC-02 甲 的接管位在本代实施）：先路由，再决定本轮由谁执行。
           返回 null＝仍走既有主链（派发到本入口自身分支，或在册面内低置信交既有澄清轨）；
           非 null＝结论已是受控出口（跨分支派发成功，或拒绝／不支持／执行体异常）。
           路由台账与主链步序共用同一 traceId：query_route_decision 按 trace_id 读、
           query_workflow_mainline 按 run_id 读，两轴在此处由同一关联号串起。 */
        EquipmentChatResponse dispatched = routeAtEntry(request, previous, traceId);
        if (dispatched != null) {
            return dispatched;
        }

        MainlineRequest mainlineRequest = new MainlineRequest(runId, "", "",
                owner == null ? "" : owner,
                request.getSessionId() == null ? MainlineRequest.NO_SESSION : request.getSessionId(),
                traceId, request.getScene(), request.getMessage(), previous,
                Boolean.TRUE.equals(request.getRetrieveEnabled()), false);

        /* （DEC-09 甲）：恢复件在位时以「链」的语义执行，缺席时逐字回落 D67R2 行为。
           重驱只发生在<b>链级</b>——每次重驱是一个新 runId、同 traceId 的新 run，
           单 run 内部仍由引擎 I1（禁节点重入）与 I3（步上限）保证无环，
           因此「重试」不会把一次 run 变成环（任务书 §4 F8 的接线边界）。
           业务结果恒取<b>最后一次</b> run 的投影：取首跑会造成「账上两次、响应一次」的错位。 */
        MainlineResult result = recoveryController == null
                ? mainline.run(mainlineRequest)
                : recoveryController.execute(LoopGuard.newChainId(), mainlineRequest).result();
        MainlineState state = result.state();
        if (state.answer() == null) {
            /* 链路在产出答案之前收口（N1 拒绝或 N2 判不可分类）：转既有 4001 通道，
               禁在此伪造一个"看起来正常"的空答案——那会把受控拒答伪装成成功。 */
            throw new RetrievalException(ResultCode.PARAM_INVALID,
                    "设备对话本轮未获放行，请检查场景与身份后重试",
                    result.finalFailureCode() == null ? "ML_ENTRY_REFUSED"
                            : result.finalFailureCode().code());
        }
        log.info("设备对话完成，runId={}，traceRunId={}，sessionId={}，scene={}，链长={}，轨道={}，"
                        + "outcome={}，mode={}，mocked={}，候选状态={}，模型调用={}，检索调用={}",
                result.runId(), runId, preparedSessionId(request, state), request.getScene(),
                result.chainLength(), result.phases(), result.outcome(), state.mode(), state.mocked(),
                candidateOf(state).candidateStatus(), state.modelCalls(), state.retrievalCalls());
        return response(request, state);
    }

    /**
     * 入口先路由（R2 P0-1／P0-2／P0-3／P0-4 的落点）。
     *
     * <p><b>四条出口的处置</b>：</p>
     * <ol>
     *   <li>{@code DENIED}／{@code UNSUPPORTED}／{@code EXECUTOR_FAILED}＝受控出口，
     *       一律走既有 4001 通道（{@link RetrievalException}），
     *       <b>{@code mainline.run} 一行都不执行</b>——这是"路由预判拒绝时执行体调用次数为 0"
     *       在入口侧的落地形态，与工具层原有权限闸互不替代（双闸模型不变）；</li>
     *   <li>{@code DISPATCHED}＝判定跨到了别的在册分支，执行体已由派发器调用一次，
     *       本轮以受控投影成响应；</li>
     *   <li>{@code OWN_BRANCH}＝判定落在本入口自身分支（设备状态），主链仍是终判者；</li>
     *   <li>{@code CLARIFY}／{@code EXECUTOR_ABSENT}＝交回既有主链，行为与 R1 逐字一致。</li>
     * </ol>
     *
     * <p>本方法不判场景、不判身份、不拼工具入参——判据全部在册件里，
     * 入口若再判一次就是第二套逻辑（{@code WorkflowMainlineEntryTest} ML-10-09 同源纪律）。</p>
     *
     * @return {@code null}＝本轮仍由既有主链推进
     */
    private EquipmentChatResponse routeAtEntry(ChatRequest request, List<String> previous, String traceId) {
        if (routeEntryDispatcher == null) {
            return null;
        }
        RouteEntryDispatcher.EntryResult entry = routeEntryDispatcher.routeAtEntry(
                request.getMessage(), previous, false, null,
                RouteBranch.DEVICE_STATUS, true, traceId, request.getSessionId());
        switch (entry.outcome()) {
            case DENIED -> throw new RetrievalException(ResultCode.PARAM_INVALID,
                    "本轮请求未获放行（路由预判闸拒绝），请确认登录身份与授权范围后重试",
                    entry.reasonCode());
            case UNSUPPORTED -> throw new RetrievalException(ResultCode.PARAM_INVALID,
                    entry.payload(), entry.reasonCode());
            case EXECUTOR_FAILED -> throw new RetrievalException(ResultCode.PARAM_INVALID,
                    "本轮请求的分支执行入口未能完成，已按受控出口收口", entry.reasonCode());
            case DISPATCHED -> {
                log.info("设备入口按路由结论派发，traceId={}，sessionId={}，branch={}，confidence={}，"
                                + "执行体调用次数={}，投影字符数={}",
                        entry.traceId(), request.getSessionId(), entry.decision().branch().name(),
                        entry.decision().confidence().name(), entry.executorCalls(),
                        entry.payload() == null ? 0 : entry.payload().length());
                return routedResponse(request, entry);
            }
            default -> {
                return null;
            }
        }
    }

    /**
     * 跨分支派发的响应组装（16 参对外契约逐字不变，只换 {@code mode}/{@code answer} 两轴来源）。
     *
     * <p>{@code mode=routed} 是给排障留的辨位轴：它既非主链的 {@code rag} 也非 {@code rules}，
     * 看到该值即可确定本轮答案由在册工具执行入口的投影给出、未经主链八节点。
     * 澄清轴、引用轴、候选轴一律留空表——派发路径上没有这些结论，
     * 禁为了"看起来完整"而伪造（与 {@code chatLocked} 里"未放行不得伪造空答案"同一纪律）。</p>
     */
    private EquipmentChatResponse routedResponse(ChatRequest request, RouteEntryDispatcher.EntryResult entry) {
        String sessionId = request.getSessionId() == null ? "" : request.getSessionId();
        return new EquipmentChatResponse(sessionId, request.getScene(), null, null, null,
                MODE_ROUTED, "", Boolean.FALSE, entry.payload(), false,
                List.of(), List.of(), List.of(), "", null, List.of());
    }

    /** 会话主键投影（N3 未执行时退回入参位，仅为日志可读，不进响应体）。 */
    private String preparedSessionId(ChatRequest request, MainlineState state) {
        return state.prepared() != null ? state.prepared().session().getSessionId()
                : request.getSessionId();
    }

    private EquipmentTicketCandidate candidateOf(MainlineState state) {
        return state.candidate();
    }

    /** 响应体 16 参（顺序与语义逐字对齐前代 {@code response:181}，全部取自主链槽位）。 */
    private EquipmentChatResponse response(ChatRequest request, MainlineState state) {
        PromptTemplateEntity template = state.template();
        String sessionId = state.prepared() != null ? state.prepared().session().getSessionId()
                : (request.getSessionId() == null ? "" : request.getSessionId());
        String scene = state.prepared() != null ? state.prepared().session().getScene()
                : request.getScene();
        String templateId = state.prepared() != null ? state.prepared().session().getTemplateId() : null;
        String templateUpdatedAt = template == null || template.getUpdatedAt() == null
                ? null : template.getUpdatedAt().toString();
        boolean clarificationRequired = state.clarification() != null && state.clarification().required();
        return new EquipmentChatResponse(
                sessionId,
                scene,
                templateId,
                state.prepared() == null ? null : state.prepared().session().getTemplateVersion(),
                templateUpdatedAt,
                state.mode(),
                state.model(),
                state.mocked(),
                state.answer(),
                clarificationRequired,
                state.facts() == null ? List.of()
                        : WorkflowClarificationText.knownFacts(state.facts()),
                state.clarification() == null ? List.of() : state.clarification().missingInformation(),
                state.possibleDirections(),
                state.clarification() == null ? "" : state.clarification().uncertaintyNote(),
                state.candidate(),
                List.copyOf(state.citations())
        );
    }

    /**
     * 主链 N2 的输入准备：读取同会话的历史用户消息（前代 L88 同位，职责未变）。
     *
     * <p>为什么留在入口而不是搬进主链：这一步需要 {@code owner} 与"场景一致性"校验
     * （跨设备角色禁止续用同一会话），属会话归属域而非流程推进域；且主链入参
     * {@code previousMessages} 的定义就是"已备好的消息窗口"——把它做成主链内部的一次
     * 库读，会让 N2 的输入不再是固定输入，反而破坏本代主题（可重放的确定性）。</p>
     */
    private List<String> loadPreviousUserMessages(ChatRequest request, String owner) {
        if (!StringUtils.hasText(request.getSessionId())) {
            return List.of();
        }
        ChatSession existing = historyService.requireOwnedSession(owner, request.getSessionId());
        if (!request.getScene().equals(existing.getScene())) {
            throw new IllegalArgumentException("会话场景与当前请求不匹配，不同设备角色请新建会话");
        }
        return historyService.getContextWindow(existing.getSessionId()).stream()
                .filter(message -> ChatHistoryService.ROLE_USER.equals(message.getRole()))
                .map(HistoryMessage::getContent)
                .toList();
    }

    /**
     * 场景白名单前置。
     *
     * <p>判据集合取 {@link WorkflowMainline#SUPPORTED_SCENES}（单源），本类只保留
     * 抛错动作与文案——前代此处的两个字面量若在主链另写一份，就会出现
     * "入口放行而主链拒绝"或反之的错位（D64 的 {@code McpSurfaceNoSecondLogicTest}
     * 同一条纪律）。保留前置的原因见类注释①。</p>
     */
    /**
     * 场景白名单门（保留在入口的原因见类注释：对外语义要与前代一致——越界场景是
     * {@code 400} 层的参数错误，不是链路内的受控拒答）。
     *
     * <p>判据集合取 {@code WorkflowMainline.SUPPORTED_SCENES} 单源，文案也由该集合拼出：
     * 前代在此写死两个场景名，改名时必然出现"门放开、文案还说旧名"的错配。
     * {@code null} 显式收口成参数错误而不是 NPE——{@code Set.of#contains(null)} 本身抛
     * NPE（ML-10-04 实测逼出），让缺字段的请求以未捕获异常出栈等于把 400 变成 500。</p>
     */
    private void requireEquipmentScene(String scene) {
        if (scene == null || !WorkflowMainline.SUPPORTED_SCENES.contains(scene)) {
            throw new IllegalArgumentException("scene 必须是 "
                    + WorkflowMainline.SUPPORTED_SCENES + " 之一");
        }
    }

    private ReentrantLock lockFor(String sessionId) {
        int hash = sessionId == null ? 0 : sessionId.hashCode();
        return sessionLocks[Math.floorMod(hash, sessionLocks.length)];
    }

    private static ReentrantLock[] createLocks() {
        ReentrantLock[] locks = new ReentrantLock[LOCK_STRIPES];
        for (int i = 0; i < locks.length; i++) {
            locks[i] = new ReentrantLock();
        }
        return locks;
    }
}
