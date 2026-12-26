package com.zl.d73.workflow.regress;

import com.zl.d73.tool.ToolFailureKind;
import com.zl.d73.tool.audit.ToolCallLedger;
import com.zl.d73.tool.draft.TicketApprovalIdempotencyPolicy;
import com.zl.d73.tool.draft.TicketDraftIdempotencyPolicy;
import com.zl.d73.tool.draft.TicketDraftStatus;
import com.zl.d73.workflow.contract.WorkflowContracts;
import com.zl.d73.workflow.failure.ChainAttemptLedger;
import com.zl.d73.workflow.failure.ChainAttemptRecord;
import com.zl.d73.workflow.failure.LoopGuard;
import com.zl.d73.workflow.failure.RecoveryContext;
import com.zl.d73.workflow.failure.RecoveryDecision;
import com.zl.d73.workflow.failure.RecoveryDisposition;
import com.zl.d73.workflow.failure.RecoveryPolicy;
import com.zl.d73.workflow.failure.RecoveryReason;
import com.zl.d73.workflow.model.WorkflowFailureCode;
import com.zl.d73.workflow.model.WorkflowNode;
import com.zl.d73.workflow.regress.IdempotencyKeyLedger;
import com.zl.d73.workflow.regress.RegressResult;
import com.zl.d73.workflow.resume.ResumeFailureKind;
import com.zl.d73.workflow.resume.ResumeTaskPolicy;
import com.zl.d73.workflow.resume.ResumeTaskStatus;
import com.zl.d73.workflow.state.WorkflowRunState;
import com.zl.d73.workflow.state.WorkflowStateEventPolicy;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.QueryTimeoutException;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * 五类故障的回归回放器（交付物①②③的执行引擎）。
 *
 * <p><b>回放的是判定面，不是业务链路</b>：本件不调模型、不发外呼、不开线程、不连库，
 * 只把已在册的<b>确定性判定件</b>（{@code RecoveryPolicy} 五闸／{@code LoopGuard} 上限／
 * {@code ChainAttemptLedger.InMemory} 幂等入账／{@code ResumeTaskPolicy} 退避与处置／
 * {@code ResumeTaskStatus} 迁移表／四枚键策略）在固定夹具下跑一遍，
 * 并把三类回归命题写成断言：① 两次独立装配是否同值（重启等价）；
 * ② 同输入是否同键（幂等成立）；③ 越上限是否被硬拦（禁无限循环）。</p>
 *
 * <p><b>为什么可以不调链路就跑故障回归</b>：链路的分支判定权威本就在这些件里
 * （{@code WorkflowContracts} 的 {@code Repeatability}、库面 {@code uk_*}、恢复入口），
 * 链路上层只是它们的调用方。真库面上的唯一键命中与 CAS 判负由门控臂
 * {@code RegressBootTest} 另证，本件不冒充它（DEC-05 甲／DEC-07 甲）。</p>
 *
 * <p><b>夹具全部确定性</b>：链标识与运行标识由 {@link ToolCallLedger#sha256Hex} 从固定种子派生，
 * 时刻由入参注入，故同一份源码在两次进程启动中必须产出逐字相同的回放结论——
 * 这本身就是「重启后同输入同结论」的一部分证据。</p>
 */
public final class RegressReplayRunner {

    /** 固定种子派生的链标识（过 {@code LoopGuard.CHAIN_ID_PATTERN}）。 */
    public static final String FIXTURE_CHAIN_ID =
            LoopGuard.CHAIN_ID_PREFIX + ToolCallLedger.sha256Hex("d73-regress-chain")
                    .substring(0, WorkflowStateEventPolicy.KEY_BODY_LENGTH);

    /** 固定种子派生的运行标识（过 {@code WorkflowStateEventPolicy.RUN_ID_PATTERN}）。 */
    public static final String FIXTURE_RUN_ID = IdempotencyKeyLedger.fixtureRunId();

    /** 固定时刻（退避排程的可复现锚；在册纪律＝时刻只由调用方注入）。 */
    public static final LocalDateTime FIXTURE_NOW = LocalDateTime.of(2026, 12, 25, 12, 0, 0);

    /** 仿真循环的保险上限（本代「禁无限循环」的自我防线，任何循环不得越过它）。 */
    public static final int SIMULATION_STEP_GUARD = 64;

    private RegressReplayRunner() {
    }

    /** 跑完全 24 枚用例（在册序）。 */
    public static List<RegressResult> replayAll() {
        List<RegressResult> out = new ArrayList<>(RegressScenario.all().size());
        for (RegressScenario s : RegressScenario.all()) {
            out.add(replayOne(s));
        }
        return List.copyOf(out);
    }

    /** 单枚用例回放（未知用例号即抛，禁静默跳过造成「全绿假象」）。 */
    public static RegressResult replayOne(RegressScenario scenario) {
        Objects.requireNonNull(scenario, "scenario 不可为 null");
        List<RegressAssertion> a = new ArrayList<>();
        switch (scenario.caseId()) {
            case "R01" -> restartCatalogEqual(a);
            case "R02" -> restartPolicyEqual(a);
            case "R03" -> restartLedgerEqual(a);
            case "R04" -> restartBackoffEqual(a);
            case "R05" -> noSilentScheduler(a);
            case "R06" -> noFailureClosesDirectly(a);
            case "R07" -> eventKeyDeterministic(a);
            case "R08" -> eventKeyStepDistinguishable(a);
            case "R09" -> draftKeyDeterministic(a);
            case "R10" -> attemptAppendIdempotent(a);
            case "R11" -> attemptGapRejected(a);
            case "R12" -> stateRunGuardRegistered(a);
            case "R13" -> dbAccessIsTransient(a);
            case "R14" -> transientRetryLadder(a);
            case "R15" -> retryStopsAtCap(a);
            case "R16" -> loopGuardTripsAboveCap(a);
            case "R17" -> unmappedCodeNeverRedrives(a);
            case "R18" -> resumeTaskKeyDeterministic(a);
            case "R19" -> terminalHasNoSuccessor(a);
            case "R20" -> illegalTransitionRejected(a);
            case "R21" -> duplicateKeyIsStateConflict(a);
            case "R22" -> approvalKeyReplayEquals(a);
            case "R23" -> approvalDecisionDistinguishable(a);
            case "R24" -> duplicateOnlyOnApproval(a);
            default -> throw new IllegalStateException("RG_RUNNER_UNKNOWN_CASE: " + scenario.caseId());
        }
        return new RegressResult(scenario, a);
    }

    // ==================== 轴一：进程重启 ====================

    /** R01：目录两次装配逐行同码（新进程看到的必须是同一张恢复面）。 */
    private static void restartCatalogEqual(List<RegressAssertion> a) {
        String first = String.join(";", RecoverableNodeCatalog.machineCodes());
        String second = String.join(";", RecoverableNodeCatalog.machineCodes());
        a.add(RegressAssertion.of("R01-装配两次同码", first, second,
                "RecoverableNodeCatalog#machineCodes"));
        a.add(RegressAssertion.of("R01-行数与契约同值",
                String.valueOf(RecoverableNodeCatalog.contractSize()),
                String.valueOf(RecoverableNodeCatalog.size()), "WorkflowContracts#size"));
        a.add(RegressAssertion.of("R01-一致性自证轴数", "6",
                safe(() -> String.valueOf(RecoverableNodeCatalog.assertConsistent().size())),
                "RecoverableNodeCatalog#assertConsistent"));
    }

    /** R02：判定件双实例同判；写前缀闸必须把含不可重放节点的链判成终止。 */
    private static void restartPolicyEqual(List<RegressAssertion> a) {
        RecoveryContext clean = context(LoopGuard.FIRST_ATTEMPT, WorkflowFailureCode.TOOL_TIMEOUT,
                WorkflowNode.RETRIEVE, List.of(WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY,
                        WorkflowNode.RETRIEVE));
        RecoveryDecision d1 = RecoveryPolicy.standard().decide(clean);
        RecoveryDecision d2 = new RecoveryPolicy(WorkflowContracts::of, LoopGuard.CHAIN_REDRIVE_CAP)
                .decide(clean);
        a.add(RegressAssertion.of("R02-双实例判定同码", d1.machineCode(), d2.machineCode(),
                "RecoveryPolicy#decide"));
        a.add(RegressAssertion.of("R02-瞬态码在可重放节点上放行重驱", d1.permitsRedrive(),
                "RETRY_REDRIVE", d1.machineCode(), "RecoveryDecision#permitsRedrive"));

        RecoveryContext dirty = context(LoopGuard.FIRST_ATTEMPT, WorkflowFailureCode.TOOL_TIMEOUT,
                WorkflowNode.RETRIEVE, List.of(WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY,
                        WorkflowNode.CONTEXT_LOAD, WorkflowNode.RETRIEVE));
        RecoveryDecision d3 = RecoveryPolicy.standard().decide(dirty);
        a.add(RegressAssertion.of("R02-含不可重放前缀即判写前缀闸",
                RecoveryReason.BLOCKED_BY_WRITE_PREFIX.name(), d3.reason().name(),
                "RecoveryPolicy#decide"));
    }

    /** R03：账册两次读取同序同行（重启后从账册重读不会看到另一份真相）。 */
    private static void restartLedgerEqual(List<RegressAssertion> a) {
        ChainAttemptLedger.InMemory ledger = new ChainAttemptLedger.InMemory();
        int written = appendAttempt(ledger, LoopGuard.FIRST_ATTEMPT, WorkflowFailureCode.TOOL_TIMEOUT,
                WorkflowNode.RETRIEVE);
        int writtenSecond = appendAttempt(ledger, LoopGuard.FIRST_ATTEMPT + 1,
                WorkflowFailureCode.TOOL_UPSTREAM_ERROR, WorkflowNode.RETRIEVE);
        List<ChainAttemptRecord> read1 = ledger.findByChainId(FIXTURE_CHAIN_ID);
        List<ChainAttemptRecord> read2 = ledger.findByChainId(FIXTURE_CHAIN_ID);
        a.add(RegressAssertion.of("R03-两次读取同序同行", render(read1), render(read2),
                "ChainAttemptLedger#findByChainId"));
        a.add(RegressAssertion.of("R03-两行各自入账", "1+1", written + "+" + writtenSecond,
                "ChainAttemptLedger#append"));
        a.add(RegressAssertion.of("R03-尝试计数与行数一致", String.valueOf(read1.size()),
                String.valueOf(ledger.attemptsOf(FIXTURE_CHAIN_ID)), "ChainAttemptLedger#attemptsOf"));
    }

    /** R04：退避排程只由注入时钟与尝试号决定。 */
    private static void restartBackoffEqual(List<RegressAssertion> a) {
        String one = String.valueOf(ResumeTaskPolicy.nextAttemptAt(FIXTURE_NOW, 2));
        String two = String.valueOf(ResumeTaskPolicy.nextAttemptAt(FIXTURE_NOW, 2));
        a.add(RegressAssertion.of("R04-同入参同排程", one, two, "ResumeTaskPolicy#nextAttemptAt"));
        a.add(RegressAssertion.of("R04-第二档等于在册阶梯",
                String.valueOf(ResumeTaskPolicy.BACKOFF_LADDER_MILLIS[1]),
                String.valueOf(ResumeTaskPolicy.backoffMillis(2)), "ResumeTaskPolicy#backoffMillis"));
        a.add(RegressAssertion.of("R04-越界取末档不抛",
                String.valueOf(ResumeTaskPolicy.BACKOFF_LADDER_MILLIS[
                        ResumeTaskPolicy.BACKOFF_LADDER_MILLIS.length - 1]),
                String.valueOf(ResumeTaskPolicy.backoffMillis(SIMULATION_STEP_GUARD)),
                "ResumeTaskPolicy#backoffMillis"));
        a.add(RegressAssertion.of("R04-租约回收排程不叠加阶梯",
                String.valueOf(ResumeTaskPolicy.BACKOFF_LADDER_MILLIS[0]),
                String.valueOf(java.time.Duration.between(FIXTURE_NOW,
                        ResumeTaskPolicy.reclaimNextAttemptAt(FIXTURE_NOW)).toMillis()),
                "ResumeTaskPolicy#reclaimNextAttemptAt"));
    }

    /** R05：恢复面不得存在静默调度（本仓相关键实测 false，静默即假绿）。 */
    private static void noSilentScheduler(List<RegressAssertion> a) {
        List<String> hits = new ArrayList<>();
        for (Class<?> type : List.of(RecoverableNodeCatalog.class, IdempotencyKeyLedger.class,
                RegressReplayRunner.class, RegressScenario.class, RegressRound.class)) {
            scanSchedulingAnnotations(type, hits);
        }
        a.add(RegressAssertion.of("R05-本包零调度注解", "NONE",
                hits.isEmpty() ? "NONE" : String.join(",", hits), "RegressReplayRunner#scanScheduling"));
        /* R1 在册刷新（DEC-R1-15）：恢复入口由「dispatchDue＋reclaimStale」两法扩为三法——
           新增租户收敛重载 dispatchDue(limit, operator, trustedTenantId)。计数口径同步 2→3，
           并把重载名逐枚写进标签，避免"数目对但面不对"：本探针只证显式入口存在且无静默调度，
           不证重载语义（语义由 ObservRuntimeBootTest／RecoveryRegressionR1Test 的 RR-06 承载）。 */
        a.add(RegressAssertion.of("R05-在册恢复入口可反射定位"
                + "（dispatchDue 两重载＋reclaimStale＝3 法）", "3",
                String.valueOf(countNamedMethods("com.zl.d73.workflow.resume.ResumeDispatcher",
                        "dispatchDue", "reclaimStale")), "ResumeDispatcher#dispatchDue"));
        a.add(RegressAssertion.of("R05-状态轨收口入口可反射定位", "2",
                String.valueOf(countNamedMethods("com.zl.d73.workflow.execution.ExecutionRecoveryService",
                        "scanOnly", "recoverStale")), "ExecutionRecoveryService#recoverStale"));
    }

    /** R06：无失败快照只能直接收口，不得被写成重驱。 */
    private static void noFailureClosesDirectly(List<RegressAssertion> a) {
        RecoveryContext ctx = RecoveryContext.noFailure(FIXTURE_CHAIN_ID, FIXTURE_RUN_ID,
                LoopGuard.FIRST_ATTEMPT, List.of(WorkflowNode.values()), 60_000L);
        RecoveryDecision d = RecoveryPolicy.standard().decide(ctx);
        a.add(RegressAssertion.of("R06-理由为 NO_FAILURE", RecoveryReason.NO_FAILURE.name(),
                d.reason().name(), "RecoveryPolicy#decide"));
        a.add(RegressAssertion.of("R06-处置为以既有产出收口",
                RecoveryDisposition.CLOSE_WITH_ANSWER.name(), d.disposition().name(),
                "RecoveryDisposition#name"));
        a.add(RegressAssertion.of("R06-不放行重驱", "false", String.valueOf(d.permitsRedrive()),
                "RecoveryDecision#permitsRedrive"));
    }

    // ==================== 轴二：重复事件 ====================

    /** R07：事件键同轴重放同值，且合在册形态。 */
    private static void eventKeyDeterministic(List<RegressAssertion> a) {
        String k1 = eventKey(7);
        String k2 = eventKey(7);
        a.add(RegressAssertion.of("R07-同六轴同键", k1, k2, "WorkflowStateEventPolicy#keyOf"));
        a.add(RegressAssertion.of("R07-合在册形态", "true",
                String.valueOf(WorkflowStateEventPolicy.isValidKey(k1)),
                "WorkflowStateEventPolicy#isValidKey"));
        a.add(RegressAssertion.of("R07-与键轴册样本同值", IdempotencyKeyLedger.stableSamples()
                .get(IdempotencyKeyAxis.KeyAxis.STATE_EVENT), k1, "IdempotencyKeyLedger#stableSamples"));
    }

    /** R08：只有步序不同必须产出不同键。 */
    private static void eventKeyStepDistinguishable(List<RegressAssertion> a) {
        String k7 = eventKey(7);
        String k8 = eventKey(8);
        a.add(RegressAssertion.of("R08-步序异则键异", "distinct",
                k7.equals(k8) ? "same" : "distinct", "WorkflowStateEventPolicy#keyOf"));
        a.add(RegressAssertion.of("R08-两键均合形态", "true",
                String.valueOf(WorkflowStateEventPolicy.isValidKey(k7)
                        && WorkflowStateEventPolicy.isValidKey(k8)),
                "WorkflowStateEventPolicy#isValidKey"));
        a.add(RegressAssertion.gate("R08-裸散列运行标识被在册闸拒", "WF_STATE_REJECT_ILLEGAL_TRANSITION",
                probeGate(() -> WorkflowStateEventPolicy.requireValidRunId(
                        ToolCallLedger.sha256Hex("bare"))), "WorkflowStateEventPolicy#requireValidRunId"));
    }

    /** R09：草稿键同窗口重放同值，且 draftId 与键同值。 */
    private static void draftKeyDeterministic(List<RegressAssertion> a) {
        String k1 = draftKey();
        String k2 = draftKey();
        a.add(RegressAssertion.of("R09-同五轴同键", k1, k2, "TicketDraftIdempotencyPolicy#keyOf"));
        a.add(RegressAssertion.of("R09-draftId 与键同值", k1,
                TicketDraftIdempotencyPolicy.draftIdOf(k1), "TicketDraftIdempotencyPolicy#draftIdOf"));
        a.add(RegressAssertion.of("R09-窗口滑动则键变", "distinct",
                TicketDraftIdempotencyPolicy.bucketOf(Instant.EPOCH, 3_600_000L)
                        == TicketDraftIdempotencyPolicy.bucketOf(Instant.ofEpochMilli(7_200_000L),
                        3_600_000L) ? "same" : "distinct",
                "TicketDraftIdempotencyPolicy#bucketOf"));
        a.add(RegressAssertion.gate("R09-越字符集设备标识被拒", "轴字段非法",
                probeGate(() -> TicketDraftIdempotencyPolicy.keyOf(
                        IdempotencyKeyLedger.FIXTURE_TENANT, IdempotencyKeyLedger.FIXTURE_ACTOR,
                        "bad device id", IdempotencyKeyLedger.FIXTURE_FAULT,
                        IdempotencyKeyLedger.FIXTURE_BUCKET)), "TicketDraftIdempotencyPolicy#keyOf"));
    }

    /** R10：同尝试号同结论重放返 0；同尝试号异结论必须抛 REROLL。 */
    private static void attemptAppendIdempotent(List<RegressAssertion> a) {
        ChainAttemptLedger.InMemory ledger = new ChainAttemptLedger.InMemory();
        int first = appendAttempt(ledger, LoopGuard.FIRST_ATTEMPT, WorkflowFailureCode.TOOL_TIMEOUT,
                WorkflowNode.RETRIEVE);
        int replay = appendAttempt(ledger, LoopGuard.FIRST_ATTEMPT, WorkflowFailureCode.TOOL_TIMEOUT,
                WorkflowNode.RETRIEVE);
        a.add(RegressAssertion.of("R10-首写一行重放零行", "1+0", first + "+" + replay,
                "ChainAttemptLedger#append"));
        a.add(RegressAssertion.of("R10-重放后行数不变", "1",
                String.valueOf(ledger.attemptsOf(FIXTURE_CHAIN_ID)), "ChainAttemptLedger#attemptsOf"));
        a.add(RegressAssertion.gate("R10-同尝试号异结论被拒", "WF_ATTEMPT_REJECT_REROLL",
                probeGate(() -> {
                    List<ChainAttemptRecord> held = ledger.findByChainId(FIXTURE_CHAIN_ID);
                    ChainAttemptRecord base = held.get(0);
                    ledger.append(new ChainAttemptRecord(base.chainId(), base.runId(), base.tenantId(),
                            base.attemptNo(), base.source(), base.failureCode(), base.failedNode(),
                            RecoveryDisposition.DEFER_TO_HUMAN.name(), base.reason(),
                            base.closingState(), base.executedNodes(), base.budgetRemainedMs(),
                            base.decidedAt()));
                }), "ChainAttemptLedger#append"));
    }

    /** R11：跳号入账即拒（有人想在链外伪造进度）。 */
    private static void attemptGapRejected(List<RegressAssertion> a) {
        ChainAttemptLedger.InMemory ledger = new ChainAttemptLedger.InMemory();
        appendAttempt(ledger, LoopGuard.FIRST_ATTEMPT, WorkflowFailureCode.TOOL_TIMEOUT,
                WorkflowNode.RETRIEVE);
        a.add(RegressAssertion.gate("R11-跳号即拒", "WF_ATTEMPT_REJECT_GAP",
                probeGate(() -> appendAttempt(ledger, LoopGuard.FIRST_ATTEMPT + 5,
                        WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE)),
                "ChainAttemptLedger#append"));
        a.add(RegressAssertion.of("R11-越上限 run 数被在册判据认定超限", "true",
                String.valueOf(LoopGuard.runCountExceeded(LoopGuard.CHAIN_REDRIVE_CAP + 2,
                        LoopGuard.CHAIN_REDRIVE_CAP)), "LoopGuard#runCountExceeded"));
        a.add(RegressAssertion.of("R11-首跑不判超限", "false",
                String.valueOf(LoopGuard.runCountExceeded(LoopGuard.FIRST_ATTEMPT,
                        LoopGuard.CHAIN_REDRIVE_CAP)), "LoopGuard#runCountExceeded"));
    }

    /**
     * R12：目录兜底与键轴册兜底的对账（两处口径不得各说各话）。
     *
     * <p>判据不是「目录必须是轴册子集」——那样会把真实情况说反：目录里
     * {@code uk_session_sequence} 守的是<b>会话轮次序号</b>（重复落 PENDING 消息的兜底），
     * 它不是幂等键轴，本就不该出现在键轴册里。故本例钉住两件事：
     * ① 轴册登记的状态轨兜底确实在册（防有人把 CAS 表名改了目录还在引旧名）；
     * ② 两集<b>同名</b>的兜底枚数现算为 3（草稿键／审批键／运行标识三枚共用），
     * 目录兜底去重枚数现算为 4（多出的那枚即会话轮次序）。枚数一变即判红，逼着改的人回来看这条口径。</p>
     */
    private static void stateRunGuardRegistered(List<RegressAssertion> a) {
                boolean stateGuard = IdempotencyKeyLedger.dbUkNames().contains("uk_two_workflow_state_run");
        a.add(RegressAssertion.of("R12-状态轨兜底在轴册内", stateGuard, "在册含唯一键",
                "uk_two_workflow_state_run∈轴册=" + stateGuard, "IdempotencyKeyLedger#dbUkNames"));
        Set<String> shared = new java.util.LinkedHashSet<>(IdempotencyKeyLedger.dbUkNames());
        shared.retainAll(RecoverableNodeCatalog.dbGuards());
        a.add(RegressAssertion.of("R12-两集同名兜底枚数", "3", String.valueOf(shared.size()),
                "IdempotencyKeyLedger#dbUkNames∩RecoverableNodeCatalog#dbGuards"));
        a.add(RegressAssertion.of("R12-目录兜底去重枚数", "4",
                String.valueOf(RecoverableNodeCatalog.dbGuards().size()),
                "RecoverableNodeCatalog#dbGuards"));
        a.add(RegressAssertion.of("R12-非键轴兜底恰为会话轮次序", "[uk_session_sequence]",
                RecoverableNodeCatalog.dbGuards().stream()
                        .filter(g -> !IdempotencyKeyLedger.dbUkNames().contains(g)).sorted().toList()
                        .toString(), "RecoverableNodeCatalog#anchor"));
    }

    // ==================== 轴三：数据库超时 ====================

    /** R13：库访问异常归瞬时（审批事实已提交，重试恢复而非终止）。 */
    private static void dbAccessIsTransient(List<RegressAssertion> a) {
        a.add(RegressAssertion.of("R13-查询超时归瞬时", ResumeFailureKind.RUNTIME_FAILURE.name(),
                ResumeTaskPolicy.kindOf(new QueryTimeoutException("d73 regress: query timeout")).name(),
                "ResumeTaskPolicy#kindOf"));
        a.add(RegressAssertion.of("R13-库访问基类同样归瞬时", ResumeFailureKind.RUNTIME_FAILURE.name(),
                ResumeTaskPolicy.kindOf(new DataAccessException("d73 regress: pool exhausted") {
                }).name(), "ResumeTaskPolicy#kindOf"));
        a.add(RegressAssertion.of("R13-空失败保守判业务拒绝", ResumeFailureKind.BUSINESS_REJECT.name(),
                ResumeTaskPolicy.kindOf(null).name(), "ResumeTaskPolicy#kindOf"));
    }

    /** R14：瞬时族处置为 RETRY，且阶梯严格递增并覆盖默认上限。 */
    private static void transientRetryLadder(List<RegressAssertion> a) {
        a.add(RegressAssertion.of("R14-瞬时族处置 RETRY", ResumeTaskPolicy.Action.RETRY.name(),
                ResumeTaskPolicy.dispositionOf(ResumeFailureKind.RUNTIME_FAILURE).name(),
                "ResumeTaskPolicy#dispositionOf"));
        long[] ladder = ResumeTaskPolicy.BACKOFF_LADDER_MILLIS;
        boolean ascending = true;
        for (int i = 1; i < ladder.length; i++) {
            ascending &= ladder[i] > ladder[i - 1];
        }
        a.add(RegressAssertion.of("R14-阶梯严格递增", "true", String.valueOf(ascending),
                "ResumeTaskPolicy#BACKOFF_LADDER_MILLIS"));
        a.add(RegressAssertion.of("R14-阶梯档数覆盖默认上限", "true",
                String.valueOf(ladder.length >= ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS),
                "ResumeTaskPolicy#DEFAULT_MAX_ATTEMPTS"));
        a.add(RegressAssertion.of("R14-封闭集自证不抛", "OK", safe(() -> {
            ResumeTaskPolicy.assertClosedSet();
            return "OK";
        }), "ResumeTaskPolicy#assertClosedSet"));
    }

    /** R15：有界循环实跑——达到上限即终止，循环本身受保险上限约束。 */
    private static void retryStopsAtCap(List<RegressAssertion> a) {
        int attempts = 0;
        String action = ResumeTaskPolicy.Action.RETRY.name();
        while (attempts < SIMULATION_STEP_GUARD) {
            attempts++;
            if (ResumeTaskPolicy.exhausted(attempts, ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS)) {
                action = ResumeTaskPolicy.Action.TERMINATE.name();
                break;
            }
        }
        a.add(RegressAssertion.of("R15-达上限即终止", ResumeTaskPolicy.Action.TERMINATE.name(), action,
                "ResumeTaskPolicy#exhausted"));
        a.add(RegressAssertion.of("R15-循环次数等于默认上限",
                String.valueOf(ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS), String.valueOf(attempts),
                "ResumeTaskPolicy#DEFAULT_MAX_ATTEMPTS"));
        a.add(RegressAssertion.of("R15-未触保险上限", "true",
                String.valueOf(attempts < SIMULATION_STEP_GUARD),
                "RegressReplayRunner#SIMULATION_STEP_GUARD"));
        a.add(RegressAssertion.gate("R15-零上限被拒", "RS_REJECT_MAX_ATTEMPTS_RANGE",
                probeGate(() -> ResumeTaskPolicy.requireMaxAttempts(0)),
                "ResumeTaskPolicy#requireMaxAttempts"));
        a.add(RegressAssertion.gate("R15-超硬边界上限被拒", "RS_REJECT_MAX_ATTEMPTS_RANGE",
                probeGate(() -> ResumeTaskPolicy.requireMaxAttempts(
                        ResumeTaskStatus.MAX_ATTEMPTS_LIMIT + 1)), "ResumeTaskStatus#MAX_ATTEMPTS_LIMIT"));
    }

    /** R16：越上限继续尝试必须被硬拦。 */
    private static void loopGuardTripsAboveCap(List<RegressAssertion> a) {
        a.add(RegressAssertion.gate("R16-越上限抛硬拦码", "WF_LOOP_GUARD_TRIP",
                probeGate(() -> LoopGuard.assertWithinCap(LoopGuard.CHAIN_REDRIVE_CAP + 2,
                        LoopGuard.CHAIN_REDRIVE_CAP)), "LoopGuard#assertWithinCap"));
        a.add(RegressAssertion.of("R16-允许范围内不抛", "OK", safe(() -> {
            LoopGuard.assertWithinCap(LoopGuard.FIRST_ATTEMPT, LoopGuard.CHAIN_REDRIVE_CAP);
            return "OK";
        }), "LoopGuard#assertWithinCap"));
        a.add(RegressAssertion.of("R16-链步上界＝节点数×允许run数",
                String.valueOf(LoopGuard.nodeCount() * (LoopGuard.CHAIN_REDRIVE_CAP + 1)),
                String.valueOf(LoopGuard.chainStepUpperBound(LoopGuard.CHAIN_REDRIVE_CAP)),
                "LoopGuard#chainStepUpperBound"));
        a.add(RegressAssertion.gate("R16-越界上限值被拒", "WF_LOOP_GUARD_CAP_RANGE",
                probeGate(() -> LoopGuard.validateCap(LoopGuard.CHAIN_REDRIVE_CAP_MAX + 1)),
                "LoopGuard#validateCap"));
    }

    /** R17：表外失败码不得获得重驱（fail-closed）。 */
    private static void unmappedCodeNeverRedrives(List<RegressAssertion> a) {
        int mapped = 0;
        for (WorkflowFailureCode code : WorkflowFailureCode.values()) {
            if (RecoveryPolicy.kindOf(code).isPresent()) {
                mapped++;
            }
        }
        a.add(RegressAssertion.of("R17-在册瞬态码数与映射表同值",
                String.valueOf(RecoveryPolicy.mappedCodeCount()), String.valueOf(mapped),
                "RecoveryPolicy#mappedCodeCount"));
        RecoveryDecision empty = RecoveryPolicy.standard().decide(context(LoopGuard.FIRST_ATTEMPT,
                WorkflowFailureCode.NO_EVIDENCE, WorkflowNode.RETRIEVE,
                List.of(WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, WorkflowNode.RETRIEVE)));
        a.add(RegressAssertion.of("R17-表外码不放行重驱", "false",
                String.valueOf(empty.permitsRedrive()), "RecoveryDecision#permitsRedrive"));
        a.add(RegressAssertion.of("R17-空证据理由为受控收口",
                RecoveryReason.FALLBACK_BY_EMPTY_EVIDENCE.name(), empty.reason().name(),
                "RecoveryReason#name"));
        RecoveryDecision unsafe = RecoveryPolicy.standard().decide(context(LoopGuard.FIRST_ATTEMPT,
                WorkflowFailureCode.TOOL_UPSTREAM_ERROR, WorkflowNode.CONTEXT_LOAD,
                List.of(WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, WorkflowNode.CONTEXT_LOAD)));
        a.add(RegressAssertion.of("R17-不可重放节点上的失败不自动重试", "TERMINATE",
                unsafe.disposition().name(), "RecoveryDisposition#name"));
    }

    // ==================== 轴四：审批回写 ====================

    /** R18：恢复任务键三轴确定性，歧义轴即拒。 */
    private static void resumeTaskKeyDeterministic(List<RegressAssertion> a) {
        String draft = draftKey();
        String approval = approvalKey(draft, TicketDraftStatus.APPROVED);
        String k1 = ResumeTaskPolicy.taskKeyOf(IdempotencyKeyLedger.FIXTURE_TENANT, draft, approval);
        String k2 = ResumeTaskPolicy.taskKeyOf(IdempotencyKeyLedger.FIXTURE_TENANT, draft, approval);
        a.add(RegressAssertion.of("R18-同三轴同键", k1, k2, "ResumeTaskPolicy#taskKeyOf"));
        a.add(RegressAssertion.of("R18-合在册任务键形态", "true",
                String.valueOf(ResumeTaskPolicy.isTaskKey(k1)), "ResumeTaskPolicy#isTaskKey"));
        a.add(RegressAssertion.gate("R18-轴含分隔符被拒", "RS_REJECT_AXIS_FORM",
                probeGate(() -> ResumeTaskPolicy.taskKeyOf("two|bad", draft, approval)),
                "ResumeTaskPolicy#taskKeyOf"));
        a.add(RegressAssertion.of("R18-审批标识异则任务键异", "distinct",
                k1.equals(ResumeTaskPolicy.taskKeyOf(IdempotencyKeyLedger.FIXTURE_TENANT, draft,
                        approvalKey(draft, TicketDraftStatus.REJECTED))) ? "same" : "distinct",
                "ResumeTaskPolicy#taskKeyOf"));
    }

    /** R19：两枚终态无出边（重复回写不可能再推进一次）。 */
    private static void terminalHasNoSuccessor(List<RegressAssertion> a) {
        int terminalCount = 0;
        int openCount = 0;
        for (ResumeTaskStatus s : ResumeTaskStatus.values()) {
            if (s.terminal()) {
                terminalCount++;
            } else {
                openCount++;
            }
        }
        a.add(RegressAssertion.of("R19-终态枚数现算", "2", String.valueOf(terminalCount),
                "ResumeTaskStatus#terminal"));
        a.add(RegressAssertion.of("R19-非终态枚数现算", "3", String.valueOf(openCount),
                "ResumeTaskStatus#terminal"));
        a.add(RegressAssertion.of("R19-成功态无后继", "[]",
                String.valueOf(ResumeTaskStatus.legalSuccessors(ResumeTaskStatus.SUCCEEDED)),
                "ResumeTaskStatus#legalSuccessors"));
        a.add(RegressAssertion.of("R19-终止态无后继", "[]",
                String.valueOf(ResumeTaskStatus.legalSuccessors(ResumeTaskStatus.TERMINAL)),
                "ResumeTaskStatus#legalSuccessors"));
        a.add(RegressAssertion.of("R19-边数与在册宽度同值",
                String.valueOf(ResumeTaskStatus.EDGE_WIDTH),
                String.valueOf(ResumeTaskStatus.edges().size()), "ResumeTaskStatus#edges"));
    }

    /** R20：非法迁移判负（与 CAS 判负同轴）。 */
    private static void illegalTransitionRejected(List<RegressAssertion> a) {
        a.add(RegressAssertion.of("R20-待处理→处理中合法", "true",
                String.valueOf(ResumeTaskStatus.isLegal(ResumeTaskStatus.PENDING,
                        ResumeTaskStatus.PROCESSING)), "ResumeTaskStatus#isLegal"));
        a.add(RegressAssertion.of("R20-待处理直接成功非法", "false",
                String.valueOf(ResumeTaskStatus.isLegal(ResumeTaskStatus.PENDING,
                        ResumeTaskStatus.SUCCEEDED)), "ResumeTaskStatus#isLegal"));
        // 在册迁移表实测 PENDING→TERMINAL 是合法边（认领前即判业务拒绝的快速失败路径），
        // 本条把它钉成事实：回归时若有人把它改成非法，这里立刻判红而不是静默换语义。
        a.add(RegressAssertion.of("R20-待处理可直落终止（在册快速失败边）", "true",
                String.valueOf(ResumeTaskStatus.isLegal(ResumeTaskStatus.PENDING,
                        ResumeTaskStatus.TERMINAL)), "ResumeTaskStatus#isLegal"));
        a.add(RegressAssertion.of("R20-终态逆向非法", "false",
                String.valueOf(ResumeTaskStatus.isLegal(ResumeTaskStatus.TERMINAL,
                        ResumeTaskStatus.PENDING)), "ResumeTaskStatus#isLegal"));
        a.add(RegressAssertion.gate("R20-跳过处理态直接成功被硬拦", "RS_REJECT_EDGE_ILLEGAL",
                probeGate(() -> ResumeTaskStatus.assertLegal(ResumeTaskStatus.PENDING,
                        ResumeTaskStatus.SUCCEEDED)), "ResumeTaskStatus#assertLegal"));
    }

    /** R21：唯一键冲突归状态冲突→终止（审批事实已被别人回写）。 */
    private static void duplicateKeyIsStateConflict(List<RegressAssertion> a) {
        ResumeFailureKind kind = ResumeTaskPolicy.kindOf(
                new DuplicateKeyException("Duplicate entry for key 'uk_two_approval_resume_task_key'"));
        a.add(RegressAssertion.of("R21-唯一键冲突归状态冲突", ResumeFailureKind.STATE_CONFLICT.name(),
                kind.name(), "ResumeTaskPolicy#kindOf"));
        a.add(RegressAssertion.of("R21-该族处置为终止", ResumeTaskPolicy.Action.TERMINATE.name(),
                ResumeTaskPolicy.dispositionOf(kind).name(), "ResumeTaskPolicy#dispositionOf"));
        String summary = ResumeTaskPolicy.summaryOf(kind,
                new DuplicateKeyException("raw message with tenant secrets password=hunter2"));
        a.add(RegressAssertion.of("R21-安全摘要零堆栈零原文", "true",
                String.valueOf(summary.indexOf('\n') < 0 && !summary.contains("hunter2")),
                "ResumeTaskPolicy#summaryOf"));
        a.add(RegressAssertion.of("R21-封闭码长度受列宽约束", "true",
                String.valueOf(ResumeTaskPolicy.codeOf(new DuplicateKeyException("x")).length()
                        <= WorkflowStateEventPolicy.ERROR_CODE_MAX_LENGTH),
                "ResumeTaskPolicy#codeOf"));
    }

    // ==================== 轴五：工具重复响应 ====================

    /** R22：审批键同键同载荷重放同值，且 approvalId 与键同值。 */
    private static void approvalKeyReplayEquals(List<RegressAssertion> a) {
        String draft = draftKey();
        String k1 = approvalKey(draft, TicketDraftStatus.APPROVED);
        String k2 = approvalKey(draft, TicketDraftStatus.APPROVED);
        a.add(RegressAssertion.of("R22-同四轴同键", k1, k2, "TicketApprovalIdempotencyPolicy#keyOf"));
        a.add(RegressAssertion.of("R22-approvalId 与键同值", k1,
                TicketApprovalIdempotencyPolicy.approvalIdOf(k1),
                "TicketApprovalIdempotencyPolicy#approvalIdOf"));
        a.add(RegressAssertion.of("R22-与键轴册样本同值", IdempotencyKeyLedger.stableSamples()
                .get(IdempotencyKeyAxis.KeyAxis.TICKET_APPROVAL), k1,
                "IdempotencyKeyLedger#stableSamples"));
        a.add(RegressAssertion.gate("R22-裸散列键形态越界即拒推导", "审批键形态非法",
                probeGate(() -> TicketApprovalIdempotencyPolicy.approvalIdOf(
                        ToolCallLedger.sha256Hex("bare-digest"))),
                "TicketApprovalIdempotencyPolicy#approvalIdOf"));
    }

    /** R23：裁决入轴——批准与拒绝不得落同一键。 */
    private static void approvalDecisionDistinguishable(List<RegressAssertion> a) {
        String draft = draftKey();
        String approved = approvalKey(draft, TicketDraftStatus.APPROVED);
        String rejected = approvalKey(draft, TicketDraftStatus.REJECTED);
        a.add(RegressAssertion.of("R23-异裁决异键", "distinct",
                approved.equals(rejected) ? "same" : "distinct",
                "TicketApprovalIdempotencyPolicy#keyOf"));
        a.add(RegressAssertion.gate("R23-非终态裁决入键被拒", "decision 轴非法",
                probeGate(() -> TicketApprovalIdempotencyPolicy.keyOf(
                        IdempotencyKeyLedger.FIXTURE_TENANT, IdempotencyKeyLedger.FIXTURE_APPROVER,
                        draft, TicketDraftStatus.PENDING_APPROVAL)),
                "TicketApprovalIdempotencyPolicy#keyOf"));
        a.add(RegressAssertion.of("R23-键轴册样本合本轴形态", "true",
                String.valueOf(IdempotencyKeyLedger.of(IdempotencyKeyAxis.KeyAxis.TICKET_APPROVAL)
                        .matches(approved)), "IdempotencyKeyLedger#of"));
    }

    /** R24：{@code DUPLICATE} 只在审批节点上可自动重试。 */
    private static void duplicateOnlyOnApproval(List<RegressAssertion> a) {
        Set<ToolFailureKind> approvalRetryable = WorkflowContracts.of(WorkflowNode.APPROVAL)
                .repeatability().retryableOn();
        a.add(RegressAssertion.of("R24-审批节点重试面恰为 DUPLICATE", "[DUPLICATE]",
                String.valueOf(approvalRetryable.stream().map(Enum::name).sorted().toList()),
                "WorkflowContracts#of"));
        List<String> others = new ArrayList<>();
        for (WorkflowNode n : WorkflowNode.values()) {
            if (n != WorkflowNode.APPROVAL && WorkflowContracts.of(n).repeatability().retryableOn()
                    .contains(ToolFailureKind.DUPLICATE)) {
                others.add(n.name());
            }
        }
        a.add(RegressAssertion.of("R24-其余节点均不含 DUPLICATE", "[]", others.toString(),
                "WorkflowContracts#all"));
        a.add(RegressAssertion.of("R24-目录行重试面与契约同值", "true",
                String.valueOf(RecoverableNodeCatalog.of(WorkflowNode.APPROVAL).retryableOn()
                        .equals(approvalRetryable)), "RecoverableNodeCatalog#of"));
        a.add(RegressAssertion.of("R24-TOOL_DUPLICATE 故障轴锚在册枚上", "ToolFailureKind#DUPLICATE",
                RegressFaultKind.TOOL_DUPLICATE_RESPONSE.authority()
                        .substring(RegressFaultKind.TOOL_DUPLICATE_RESPONSE.authority()
                                .lastIndexOf('.') + 1),
                "RegressFaultKind#authority"));
    }

    // ==================== 夹具与工具 ====================

    /** 状态事件键（六轴固定，仅步序可变）。 */
    public static String eventKey(int stepSeq) {
        return WorkflowStateEventPolicy.keyOf(IdempotencyKeyLedger.FIXTURE_TENANT, FIXTURE_RUN_ID,
                WorkflowRunState.RUNNING, WorkflowRunState.WAITING_APPROVAL,
                WorkflowNode.APPROVAL.name(), stepSeq);
    }

    /** 工单草稿键（在册夹具）。 */
    public static String draftKey() {
        return TicketDraftIdempotencyPolicy.keyOf(IdempotencyKeyLedger.FIXTURE_TENANT,
                IdempotencyKeyLedger.FIXTURE_ACTOR, IdempotencyKeyLedger.FIXTURE_DEVICE,
                IdempotencyKeyLedger.FIXTURE_FAULT, IdempotencyKeyLedger.FIXTURE_BUCKET);
    }

    /** 审批幂等键。 */
    public static String approvalKey(String draftId, TicketDraftStatus decision) {
        return TicketApprovalIdempotencyPolicy.keyOf(IdempotencyKeyLedger.FIXTURE_TENANT,
                IdempotencyKeyLedger.FIXTURE_APPROVER, draftId, decision);
    }

    /** 事实快照夹具（判定与账册共用，禁手拼字符串轴）。 */
    public static RecoveryContext context(int attemptNo, WorkflowFailureCode code, WorkflowNode node,
                                          List<WorkflowNode> executedNodes) {
        return new RecoveryContext(FIXTURE_CHAIN_ID, FIXTURE_RUN_ID, attemptNo, code, node,
                executedNodes, 60_000L);
    }

    /** 按在册判定派生一行尝试并入账。 */
    private static int appendAttempt(ChainAttemptLedger.InMemory ledger, int attemptNo,
                                     WorkflowFailureCode code, WorkflowNode node) {
        RecoveryContext ctx = context(attemptNo, code, node,
                List.of(WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, node));
        RecoveryDecision decision = RecoveryPolicy.standard().decide(ctx);
        return ledger.append(ChainAttemptRecord.of(ctx, decision, IdempotencyKeyLedger.FIXTURE_TENANT,
                FIXTURE_NOW));
    }

    private static String render(List<ChainAttemptRecord> rows) {
        StringBuilder sb = new StringBuilder();
        for (ChainAttemptRecord r : rows) {
            sb.append(r.attemptNo()).append(':').append(r.failureCode()).append(':')
                    .append(r.disposition()).append(':').append(r.closingState()).append('/');
        }
        return sb.toString();
    }

    /** 反射扫调度与异步注解。 */
    private static void scanSchedulingAnnotations(Class<?> type, List<String> hits) {
        for (Annotation ann : type.getAnnotations()) {
            String n = ann.annotationType().getSimpleName();
            if (n.contains("Scheduled") || n.contains("EnableScheduling")) {
                hits.add(type.getSimpleName() + "#" + n);
            }
        }
        for (Method m : type.getDeclaredMethods()) {
            for (Annotation ann : m.getAnnotations()) {
                String n = ann.annotationType().getSimpleName();
                if (n.contains("Scheduled") || n.contains("Async")) {
                    hits.add(type.getSimpleName() + "#" + m.getName() + ":" + n);
                }
            }
        }
    }

    /** 统计在册类中命中的指定方法名枚数（找不到类返回 -1，禁静默返 0 冒充通过）。 */
    private static int countNamedMethods(String fqcn, String... methodNames) {
        int n = 0;
        try {
            Class<?> type = Class.forName(fqcn);
            for (Method m : type.getDeclaredMethods()) {
                for (String name : methodNames) {
                    if (m.getName().equals(name)) {
                        n++;
                    }
                }
            }
        } catch (ClassNotFoundException e) {
            return -1;
        }
        return n;
    }

    /** 执行应当被拒的动作，返回「异常原文」；未抛异常则返回字面「未抛异常」。 */
    private static String probeGate(Runnable action) {
        try {
            action.run();
            return "未抛异常";
        } catch (RuntimeException e) {
            return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
    }

    /** 受控执行：把「抛异常」变成可呈现的实值，禁让异常吞掉整轮回放。 */
    private static String safe(Callable<String> call) {
        try {
            return Objects.requireNonNull(call.call(), "callable 返回 null");
        } catch (Exception e) {
            return "THREW:" + e.getClass().getSimpleName();
        }
    }
}
