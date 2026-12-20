package com.zl.d67.workflow.route.entry;

import com.zl.d67.access.AuthContextHolder;
import com.zl.d67.equipment.EquipmentFacts;
import com.zl.d67.workflow.route.IntentRouter;
import com.zl.d67.workflow.route.IntentScorer;
import com.zl.d67.workflow.route.RouteBranch;
import com.zl.d67.workflow.route.RouteDecision;
import com.zl.d67.workflow.route.RouteDecisionJournal;
import com.zl.d67.workflow.route.RoutePrincipal;
import com.zl.d67.workflow.route.RouteRequest;
import com.zl.d67.workflow.route.RouteSignals;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/**
 * 入口派发器（D67-R2 主件：<b>把 {@link IntentRouter} 的结论变成一次真实派发</b>）。
 *
 * <p><b>本件存在的原因</b>：{@code IntentRouter} 的边界是"零副作用"——它不注入任何执行体端口
 * （DEC-07 甲），因此"未授权不碰执行体"在判定层是结构性事实。但判定层不派发，
 * 就意味着 R1 交付后生产链路里没有任何一行代码读 {@link RouteDecision#dispatched()}
 * （{@code D67-迭代全量} §7 第 4 条已如实登记）。本件把缺失的那一层补上，且只做三件事：
 * ① 取可信身份并投影成 {@link RoutePrincipal}；② 调在册路由器；③ 按结论把请求交到达
 * <b>既有业务执行入口</b>。判定算法、锚表、档位阈值一律未改，本件也不得改。</p>
 *
 * <p><b>为什么新建子包 {@code workflow.route.entry} 而不进 {@code workflow.route} 包根</b>：
 * {@code RouteHygieneTest#rt7_01_file_count} 把路由包根的 {@code *.java} 文件集钉成
 * "与在册 17 类逐字相同"（多一件即红），那是 R1 的交付面守卫，不该由 R2 改写。
 * 本件放在子包，{@code Files.list} 非递归 ⇒ R1 断言原样成立，R2 的件数另立断言
 * （见 {@code RouteEntryStructureTest}）。</p>
 *
 * <p><b>身份纪律（R2 P0-2）</b>：{@link #trustedPrincipal()} 的身份轴唯一来源是
 * {@link AuthContextHolder}（Servlet 过滤器在请求线程写入的服务端结论）与
 * 写面位（在册单点 {@code ToolCatalog#isWriteAdmitted} 的投影，经构造参数注入）。
 * 本件<b>不接收</b>任何来自请求体、模型回复或工具入参的身份参数——
 * {@link RouteRequest} 也没有身份文本组件（只有 {@link RoutePrincipal} 类型位）。
 * 因此"用户自称管理员""模型在 JSON 里编一个 userId"两条形制在本件上都是<b>不可达路径</b>，
 * 不是"被检测到才拒绝"。伪造身份臂取证见 {@code RouteEntryIdentityTest}。</p>
 *
 * <p><b>双闸不被削弱（R2 P0-4）</b>：本件在派发前做预判（第一道闸），
 * 执行体内部原有的 {@code AccessGuard}／工具层 G1–G4 复判（第二道闸）一行未动——
 * 本件从不因为"路由已放行"而跳过工具层，也不因为"路由已拒绝"而替工具层写账。
 * 拒绝与不支持两类出口的 {@link #executorInvocationCount} 恒为 0，是断言对象而非约定。
 * 唯一降级面：平台未启身份体系（{@code app.access.enabled=false} ⇒ 无 {@code AccessGuard} bean）时
 * 预判拒绝转 {@link Outcome#ADVISORY_DENIED}（结论仍入台账，但不据此拦执行体），
 * 因为该形态下不存在可信身份源，路由层若仍硬拒就等于比平台授权基线更严。</p>
 *
 * <p><b>UNSUPPORTED 的判据为什么不算"新增路由规则"</b>：R1 把低置信三成因
 * （{@code NO_ANCHOR_HIT}／{@code ANCHOR_TIE}／{@code LOW_MARGIN}）统一送进澄清轨，
 * 于是"完全不在册能力面外的请求"与"在册面内但拿不准哪一支的请求"共用一条出口——
 * 这正是 R2 要修的语义缺陷。本件的区分只用<b>已在册的信号</b>：
 * 本轮零锚（{@link RouteSignals#isSilent()}）＋零事实轴＋非空文本＋同会话历史里也无在册锚。
 * 没有新增锚词、没有新阈值、没有新分支枚举值（{@code RouteBranch} 仍 5 枚、
 * {@code WorkflowVerdict} 仍 6 枚、{@code WorkflowFailureCode} 仍 18 枚，
 * 由 {@code RouteStructureTest} 原断言继续钉住）。历史轴延续在册语义：
 * 同一会话里先前说过设备话，本轮补一句"那现在呢"仍落澄清轨而非"不支持"。</p>
 *
 * <p><b>台账</b>：{@link RouteDecisionJournal} 在册时在每次判定后追加一行
 * （{@code trace_id} 由调用方给，本件不自造第二个追踪轴）；
 * 台账写失败按在册先例"尽力写入＋失败可见"处理，不改变判定结论、不阻断应答。
 * 台账端口缺席（无库形态）时本件照常工作，行数计数记 0 并留日志。</p>
 *
 * @author  项目迭代 R2（路由接管真实入口）
 */
public final class RouteEntryDispatcher {

    private static final Logger LOG = LoggerFactory.getLogger(RouteEntryDispatcher.class);

    /** 受控出口：本轮请求不在册能力面内（零锚＋零事实轴＋历史无在册锚）。 */
    public static final String REASON_UNSUPPORTED = "RT_ENTRY_UNSUPPORTED_CAPABILITY";

    /** 该分支没有登记执行体（装配缺位，非业务拒绝）。 */
    public static final String REASON_EXECUTOR_ABSENT = "RT_ENTRY_EXECUTOR_ABSENT";

    /** 执行体抛出异常（受控收口，禁把异常原样抛给对外通道）。 */
    public static final String REASON_EXECUTOR_FAILED = "RT_ENTRY_EXECUTOR_FAILED";

    /** 命中入口自身分支，或派发开关关闭：本轮仍由调用方既有链路推进。 */
    public static final String REASON_OWN_BRANCH = "RT_ENTRY_OWN_BRANCH";

    /** 台账写入失败的原因码（结论不变，仅失败可见）。 */
    public static final String REASON_JOURNAL_FAILED = "RT_ENTRY_JOURNAL_FAILED";

    /**
     * UNSUPPORTED 出口的对外文案（受控、可自纠：明确列出在册能力面，
     * 用户改述后下一轮即有锚可命中）。禁在此拼第二套澄清逻辑。
     */
    public static final String UNSUPPORTED_GUIDANCE =
            "本轮请求不在本助手的在册能力面内。当前在册能力：故障知识问答、设备状态查询、"
                    + "工单查询、工单草稿创建。请改述为上述能力之一，或转人工处理。";

    /** 入口侧对一次判定的六类处置（这是<b>出口形制</b>，不是路由分支枚举）。 */
    public enum Outcome {
        /** 判定派发且已交到达该分支的既有执行入口。 */
        DISPATCHED,
        /** 判定派发到入口自身分支（或跨分支派发被关闭）：调用方按既有链路推进。 */
        OWN_BRANCH,
        /** 在册面内的低置信歧义（并列／领先不足／有历史锚）：交既有澄清轨。 */
        CLARIFY,
        /** 明确不在册能力面：受控出口，零执行体调用。 */
        UNSUPPORTED,
        /** 路由预判闸拒绝：受控出口，零执行体调用。 */
        DENIED,
        /** 分支已放行但该分支无登记执行体：交调用方回落，零执行体调用。 */
        EXECUTOR_ABSENT,
        /**
         * 预判为拒绝，但平台未启身份体系（{@code app.access.enabled=false} ⇒ 无
         * {@code AccessGuard}／无 {@code AuthContextFilter}，身份基线不存在）：
         * 路由结论降级为<b>建议</b>，仍入台账，但回落调用方既有链路。
         * 理由不是"放宽"，而是路由层不得比平台授权基线更严——
         * 否则本地形态会在"根本没有身份可信源"的情况下被自己的预判闸锁死
         * （同 {@code AccessGuard} 缺件时工具层的在册处置）。
         */
        ADVISORY_DENIED,
        /** 执行体已调用但抛错：受控收口，调用计数已计入。 */
        EXECUTOR_FAILED;

        /** 该出口是否要求入口以受控拒绝形制收口（禁伪装成正常答案）。 */
        public boolean mustRefuse() {
            return this == DENIED || this == UNSUPPORTED || this == EXECUTOR_FAILED;
        }
    }

    /** 单个分支的业务执行入口（形制：入参为路由请求与决策，出参为受控文本投影）。 */
    @FunctionalInterface
    public interface BranchExecutor {

        /**
         * @param request  路由入参（含原文与历史，供执行入口自行取所需字段）
         * @param decision 判定结论（执行入口可读 {@link RouteDecision#signals()} 取锚事实）
         * @return 对外文本投影（由装配方决定投影形制，本件不解释其内容）
         * @throws Exception 执行体任何异常都由本件收口成 {@link Outcome#EXECUTOR_FAILED}
         */
        String execute(RouteRequest request, RouteDecision decision) throws Exception;
    }

    /**
     * 既有提取器的事实投影位（DEC-06 乙 的复用形制：路由只吃 {@code EquipmentFacts} 输出，
     * 不自建第二份词表）。装配方可选注入；未注入时本件不判 UNSUPPORTED——
     * "没有事实轴结论"与"事实轴全空"是两件事，前者不得被当成后者。
     */
    @FunctionalInterface
    public interface FactsProbe {

        /** @return 提取结论；返回 {@code null}＝本件视为"事实轴未知"，UNSUPPORTED 判据不成立 */
        EquipmentFacts probe(String message, List<String> previousMessages);
    }

    /**
     * 一次入口判定的完整处置结果。
     *
     * @param outcome       出口形制
     * @param decision      路由结论（永不为 {@code null}）
     * @param payload       执行体返回的文本投影；仅 {@link Outcome#DISPATCHED} 与
     *                      {@link Outcome#UNSUPPORTED} 非空
     * @param reasonCode    成因码（在册三码／本类四码之一）
     * @param executorCalls 本次判定内执行体被调用次数（0 或 1；结构性不为大于 1）
     * @param traceId       与调用方同轴的追踪标识（台账对齐用，本件不生成）
     */
    public record EntryResult(Outcome outcome,
                              RouteDecision decision,
                              String payload,
                              String reasonCode,
                              int executorCalls,
                              String traceId) {

        public EntryResult {
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(decision, "decision");
            if (executorCalls < 0 || executorCalls > 1) {
                throw new IllegalStateException("RT_ENTRY_CALLS_ARITHMETIC: 单次判定执行体调用数必须为 0 或 1，实="
                        + executorCalls);
        }
        }

        /** 该出口下调用方是否应当回落既有链路（而非按受控出口收口）。 */
        public boolean fallsBackToCaller() {
            return outcome == Outcome.OWN_BRANCH || outcome == Outcome.CLARIFY
                    || outcome == Outcome.EXECUTOR_ABSENT || outcome == Outcome.ADVISORY_DENIED;
        }
    }

    private final IntentRouter router;
    private final IntentScorer scorer;
    private final RouteDecisionJournal journal;
    private final BooleanSupplier writeAdmitted;
    private final BooleanSupplier identityRequired;
    private FactsProbe factsProbe;
    private final Map<RouteBranch, BranchExecutor> executors = new EnumMap<>(RouteBranch.class);
    private final Map<RouteBranch, AtomicLong> invocationCounters = new EnumMap<>(RouteBranch.class);
    private final AtomicLong journalAppends = new AtomicLong();
    private final AtomicLong journalFailures = new AtomicLong();

    /**
     * 严格形制（身份基线在册）：等价于 {@code identityRequired = () -> true}。
     */
    public RouteEntryDispatcher(IntentRouter router, IntentScorer scorer,
                               RouteDecisionJournal journal, BooleanSupplier writeAdmitted) {
        this(router, scorer, journal, writeAdmitted, () -> true);
    }

    /**
     * @param router           在册路由器（判定权威，本件不改其任何输入）
     * @param scorer           在册打分器（仅用于历史锚延续判据，不参与打分结论）
     * @param journal          判定台账，可为 {@code null}（无库形态，沿用 {@code RouteConfiguration} 的可空注入形制）
     * @param writeAdmitted    写面可信来源（在册单点 {@code ToolCatalog#isWriteAdmitted} 的投影），不可为 {@code null}
     * @param identityRequired 平台是否已启身份体系（在册判据＝{@code AccessGuard} bean 在否）；
     *                         为假时预判拒绝降级为 {@link Outcome#ADVISORY_DENIED}
     */
    public RouteEntryDispatcher(IntentRouter router, IntentScorer scorer,
                               RouteDecisionJournal journal, BooleanSupplier writeAdmitted,
                               BooleanSupplier identityRequired) {
        this.router = Objects.requireNonNull(router, "router");
        this.scorer = Objects.requireNonNull(scorer, "scorer");
        this.journal = journal;
        this.writeAdmitted = Objects.requireNonNull(writeAdmitted, "writeAdmitted");
        this.identityRequired = Objects.requireNonNull(identityRequired, "identityRequired");
        for (RouteBranch branch : RouteBranch.BUSINESS_BRANCHES) {
            invocationCounters.put(branch, new AtomicLong());
        }
    }

    /** 登记某分支的业务执行入口（装配期调用，运行期只读）。 */
    public RouteEntryDispatcher register(RouteBranch branch, BranchExecutor executor) {
        Objects.requireNonNull(branch, "branch");
        Objects.requireNonNull(executor, "executor");
        if (!branch.isExecutable()) {
            throw new IllegalArgumentException("RT_ENTRY_BRANCH_NOT_EXECUTABLE: 兜底轨无执行体可登记，实="
                    + branch.name());
        }
        if (executors.containsKey(branch)) {
            throw new IllegalStateException("RT_ENTRY_EXECUTOR_DUPLICATED: 分支执行体重复登记：" + branch.name());
        }
        executors.put(branch, executor);
        return this;
    }

    /** 已登记执行入口的分支（装配自检用）。 */
    public List<RouteBranch> registeredBranches() {
        return RouteBranch.BUSINESS_BRANCHES.stream().filter(executors::containsKey).toList();
    }

    /**
     * 登记事实投影位（装配期调用，运行期只读）。
     *
     * <p>不登记时本件仍可判定与派发，只是 {@link Outcome#UNSUPPORTED} 永不成立——
     * 这是有意的保守形制：缺事实结论不等于事实结论为"空"。</p>
     */
    public RouteEntryDispatcher withFactsProbe(FactsProbe factsProbe) {
        this.factsProbe = Objects.requireNonNull(factsProbe, "factsProbe");
        return this;
    }

    /** 事实投影位是否已登记（装配自检与 boot 臂断言用）。 */
    public boolean factsProbeRegistered() {
        return factsProbe != null;
    }

    /**
     * 可信身份投影（R2 P0-2 的单点）。
     *
     * <p>身份事实只从两处取：服务端 {@link AuthContextHolder}（过滤器写入，可空＝无身份）
     * 与写面在册结论。本方法没有请求文本参数、没有 userId 参数，
     * 因此调用方无法用任何"自报"形式影响投影结果。</p>
     */
    public RoutePrincipal trustedPrincipal() {
        return RoutePrincipal.of(AuthContextHolder.get(), writeAdmitted.getAsBoolean());
    }

    /**
     * 入口判定（先用可信身份构造入参，再判定再派发）。
     *
     * @param message            本轮用户文本
     * @param previousMessages   同会话历史（可空表）
     * @param draftRequested     用户显式建单动作位（在册事实位，入口无此位时传 {@code false}）
     * @param facts              既有提取器结论，可为 {@code null}
     * @param ownBranch          调用入口自身所属分支（命中该分支时交回调用方既有链路）
     * @param dispatchForeign    是否把非自身分支的判定派发到对应执行入口
     * @param traceId            与调用方同轴的追踪标识
     * @param sessionId          会话标识（可 {@code null}，台账写空串）
     */
    public EntryResult routeAtEntry(String message, List<String> previousMessages, boolean draftRequested,
                                    EquipmentFacts facts, RouteBranch ownBranch, boolean dispatchForeign,
                                    String traceId, String sessionId) {
        RouteRequest request = new RouteRequest(message, previousMessages, draftRequested, trustedPrincipal());
        EquipmentFacts effective = facts;
        boolean factsKnown = facts != null;
        if (!factsKnown && factsProbe != null) {
            try {
                effective = factsProbe.probe(message, request.previousMessages());
                factsKnown = effective != null;
            } catch (RuntimeException ex) {
                LOG.error("入口事实投影失败，本轮按【事实轴未知】处置（UNSUPPORTED 判据不成立），traceId={}",
                        traceId, ex);
            }
        }
        return route(request, effective, factsKnown, ownBranch, dispatchForeign,
                traceId, tenantOfContext(), sessionId);
    }

    /**
     * 判定＋派发（身份已投影、事实轴已知与否由调用方声明的完整形制）。
     *
     * @param factsKnown 事实轴是否已有结论：为假时即使零锚也不判 UNSUPPORTED
     */
    public EntryResult route(RouteRequest request, EquipmentFacts facts, boolean factsKnown,
                             RouteBranch ownBranch, boolean dispatchForeign,
                             String traceId, String tenantId, String sessionId) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(ownBranch, "ownBranch");
        RouteDecision decision = router.route(request, facts);
        appendJournal(decision, traceId, tenantId, sessionId);

        if (decision.isDenied()) {
            if (!identityRequired.getAsBoolean()) {
                /* 平台未启身份体系：结论仍入台账，但不据此拦执行——
                   路由层不得比平台授权基线更严（详见 Outcome#ADVISORY_DENIED）。 */
                return new EntryResult(Outcome.ADVISORY_DENIED, decision, null,
                        decision.failureCodeOrBlank(), 0, traceId);
            }
            return new EntryResult(Outcome.DENIED, decision, null,
                    decision.failureCodeOrBlank(), 0, traceId);
        }
        if (decision.isClarify()) {
            if (factsKnown && outOfCapabilitySurface(request, decision.signals())) {
                return new EntryResult(Outcome.UNSUPPORTED, decision, UNSUPPORTED_GUIDANCE,
                        REASON_UNSUPPORTED, 0, traceId);
            }
            return new EntryResult(Outcome.CLARIFY, decision, null,
                    firstRationale(decision), 0, traceId);
        }
        RouteBranch branch = decision.branch();
        if (branch == ownBranch || !dispatchForeign) {
            return new EntryResult(Outcome.OWN_BRANCH, decision, null, REASON_OWN_BRANCH, 0, traceId);
        }
        BranchExecutor executor = executors.get(branch);
        if (executor == null) {
            LOG.warn("路由已放行但分支无登记执行入口，回落调用方链路，branch={}，traceId={}", branch.name(), traceId);
            return new EntryResult(Outcome.EXECUTOR_ABSENT, decision, null,
                    REASON_EXECUTOR_ABSENT, 0, traceId);
        }
        invocationCounters.get(branch).incrementAndGet();
        try {
            String payload = executor.execute(request, decision);
            return new EntryResult(Outcome.DISPATCHED, decision, payload, "DISPATCHED", 1, traceId);
        } catch (Exception ex) {
            LOG.error("分支执行入口异常，按受控出口收口，branch={}，traceId={}，异常类型={}",
                    branch.name(), traceId, ex.getClass().getName());
            return new EntryResult(Outcome.EXECUTOR_FAILED, decision, null,
                    REASON_EXECUTOR_FAILED + ":" + ex.getClass().getSimpleName(), 1, traceId);
        }
    }

    /** 某分支执行入口的累计调用次数（拒绝与不支持两类出口对它的贡献恒为 0）。 */
    public long executorInvocationCount(RouteBranch branch) {
        AtomicLong counter = invocationCounters.get(branch);
        return counter == null ? 0L : counter.get();
    }

    /** 全分支调用计数快照（证据件现算口径，禁手填）。 */
    public Map<RouteBranch, Long> executorInvocationTotals() {
        Map<RouteBranch, Long> view = new LinkedHashMap<>();
        for (Map.Entry<RouteBranch, AtomicLong> entry : invocationCounters.entrySet()) {
            view.put(entry.getKey(), Long.valueOf(entry.getValue().get()));
        }
        return Map.copyOf(view);
    }

    /** 台账成功追加行数（写失败不计，另由 {@link #journalFailureCount()} 外显）。 */
    public long journalAppendCount() {
        return journalAppends.get();
    }

    /** 台账写失败次数（"尽力写入＋失败可见"的可见位）。 */
    public long journalFailureCount() {
        return journalFailures.get();
    }

    /** 服务端租户（无身份时返回空串，台账列非空约束由在册 {@code toRow} 处理）。 */
    public String tenantOfContext() {
        String tenant = AuthContextHolder.get() == null ? null : AuthContextHolder.get().tenantId();
        return tenant == null ? "" : tenant;
    }

    /**
     * UNSUPPORTED 判据（只用已在册的信号，零新锚零新阈值）。
     *
     * <p>四个条件同时成立才判"不在册能力面内"：本轮零词面锚、零事实轴、文本非空白、
     * 同会话历史里也没有任何一条能命中在册锚。任一不成立即回落既有澄清轨——
     * 宁可少判一条不支持，也不把在册歧义（并列／领先不足）误判成不支持。</p>
     */
    boolean outOfCapabilitySurface(RouteRequest request, RouteSignals signals) {
        if (!signals.isSilent() || !signals.factAxes().isEmpty()) {
            return false;
        }
        if (request.message().isBlank()) {
            return false;
        }
        for (String history : request.previousMessages()) {
            if (history == null || history.isBlank()) {
                continue;
            }
            if (!scorer.score(history, null, false).isSilent()) {
                return false;
            }
        }
        return true;
    }

    private static String firstRationale(RouteDecision decision) {
        List<String> rationale = decision.rationale();
        return rationale.isEmpty() ? "" : rationale.get(0);
    }

    private void appendJournal(RouteDecision decision, String traceId, String tenantId, String sessionId) {
        if (journal == null) {
            return;
        }
        try {
            journal.record(decision, traceId, tenantId, sessionId);
            journalAppends.incrementAndGet();
        } catch (RuntimeException ex) {
            journalFailures.incrementAndGet();
            LOG.error("路由判定台账写入失败（结论不变、不阻断应答），traceId={}，异常类型={}",
                    traceId, ex.getClass().getName());
        }
    }
}
