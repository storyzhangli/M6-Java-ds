package com.zl.d74.workflow.failure;

import com.zl.d74.workflow.failure.ChainAttemptLedger;
import com.zl.d74.workflow.failure.ChainAttemptRecord;
import com.zl.d74.workflow.failure.LoopGuard;
import com.zl.d74.workflow.failure.RecoveryContext;
import com.zl.d74.workflow.failure.RecoveryDecision;
import com.zl.d74.workflow.failure.RecoveryOutcome;
import com.zl.d74.workflow.mainline.MainlineClock;
import com.zl.d74.workflow.mainline.MainlineRequest;
import com.zl.d74.workflow.mainline.MainlineResult;
import com.zl.d74.workflow.mainline.MainlineStepRecord;
import com.zl.d74.workflow.model.WorkflowNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 工作流恢复控制器（ 唯一把「失败→判定→重驱/终止」跑起来的件）。
 *
 * <p><b>职责边界（务必先读）</b>：本件<b>不</b>推进工作流状态机、<b>不</b>写
 * {@code two_workflow_state}、<b>不</b>改主链八节点的结论轴——它只做一件事：
 * 拿到一次 run 的结果，判定「还能不能再跑一次」，若不能则把终态理由入账。
 * 状态轴与步序轴的落账仍由 {@code WorkflowMainline} 自己完成（每 run 一份），
 * 本件在其外挂，因此关掉它（{@code app.workflow.recovery.enabled=false}）
 * 整条链的行为与 D67R2 <b>逐字一致</b>——这是本代的灰度位形制，沿用 R2 的
 * {@code dispatchForeign=false} 退回法。</p>
 *
 * <p><b>「禁止无限循环」在本件上有三重结构性保证</b>：
 * ① 循环次数由 {@link LoopGuard#assertWithinCap} 在进入下一次 run <b>之前</b>判定，
 * 越限即抛而不是继续；② 每次判定都先入账再决策，因此即使进程被打断，
 * 台账里的尝试数也不会少于真实发生数（不会出现「跑了但没记」）；
 * ③ 单 run 内部无环（{@code WorkflowDefinition} 禁自环＋引擎 I1/I3），
 * 链上界＝{@code 节点数 ×（重驱上限＋1）}，由 {@link LoopGuard#chainStepUpperBound} 现算。</p>
 *
 * <p><b>注入点</b>：{@link MainlineRunner} 让故障注入不需要改生产件、
 * 也不需要真实模型（DEC-10 甲）。生产装配传 {@code WorkflowMainline::run}；
 * 测试传「永远失败」的假执行体，用来逼出「上限耗尽后终止」与「第 N+1 次调用次数恒 0」。</p>
 *
 * @author 项目迭代（失败分支、重试与终止）
 */
public final class WorkflowRecoveryController {

    /** 主链执行体（生产＝{@code WorkflowMainline::run}；测试＝故障注入桩）。 */
    @FunctionalInterface
    public interface MainlineRunner {
        MainlineResult run(MainlineRequest request);
    }

    private final MainlineRunner runner;

    private final RecoveryPolicy policy;

    private final ChainAttemptLedger ledger;

    private final MainlineClock clock;

    private final long perRunDeadlineMillis;

    private final int redriveCap;

    public WorkflowRecoveryController(MainlineRunner runner, RecoveryPolicy policy,
                                      ChainAttemptLedger ledger, MainlineClock clock,
                                      long perRunDeadlineMillis) {
        this.runner = Objects.requireNonNull(runner, "runner 不可为 null");
        this.policy = Objects.requireNonNull(policy, "policy 不可为 null");
        this.ledger = Objects.requireNonNull(ledger, "ledger 不可为 null");
        this.clock = Objects.requireNonNull(clock, "clock 不可为 null");
        this.redriveCap = policy.redriveCap();
        if (perRunDeadlineMillis < 1L) {
            throw new IllegalArgumentException("WF_RECOVERY_REJECT_DEADLINE: 单 run 预算必须 >= 1"
                    + "（实=" + perRunDeadlineMillis + "）");
        }
        this.perRunDeadlineMillis = perRunDeadlineMillis;
    }

    /**
     * 以恢复语义跑一条链。
     *
     * @param chainId       链标识（{@code WFC-}＋32hex；同一次用户请求固定一枚）
     * @param firstRequest  首跑入参（其 {@code runId} 即入口 trace 轴）
     * @return 结论（含每次 run 的结果与判定，数量互检）
     * @throws IllegalStateException {@code WF_LOOP_GUARD_TRIP}（越上限仍尝试下一次 run）
     */
    public RecoveryOutcome execute(String chainId, MainlineRequest firstRequest) {
        Objects.requireNonNull(firstRequest, "firstRequest 不可为 null");
        LoopGuard.requireChainIdForm(chainId);
        long chainDeadline = LoopGuard.chainDeadlineMillis(perRunDeadlineMillis, redriveCap);
        long chainStart = clock.nanoTime();

        List<MainlineResult> results = new ArrayList<>();
        List<RecoveryDecision> decisions = new ArrayList<>();
        MainlineRequest current = firstRequest;
        int attempt = LoopGuard.FIRST_ATTEMPT - 1;

        while (true) {
            attempt++;
            // 闸在最前：越限不执行，而不是「执行完再说不该执行」——后者已经把副作用打出去了
            LoopGuard.assertWithinCap(attempt, redriveCap);
            MainlineResult result = runner.run(current);
            if (result == null) {
                throw new IllegalStateException("WF_RECOVERY_NULL_RESULT: run=" + current.runId()
                        + " 执行体返回 null（无结果不构成一次 run，禁降级成「当没事发生」）");
            }
            results.add(result);

            long elapsedMillis = Math.max(0L, (clock.nanoTime() - chainStart) / 1_000_000L);
            long remained = Math.max(0L, chainDeadline - elapsedMillis);
            RecoveryContext context = contextOf(chainId, current.runId(), attempt, remained, result);
            RecoveryDecision decision = policy.decide(context);
            // 先入账再决策出口：与 D67R2「判定入账先于出口分派」同一纪律，保证每轮恰一行
            ledger.append(ChainAttemptRecord.of(context, decision, current.tenantId(), clock.now()));
            decisions.add(decision);

            if (!decision.permitsRedrive()) {
                return new RecoveryOutcome(chainId, attempt, results, decisions, current.runId());
            }
            current = deriveRedriveRequest(current);
        }
    }

    /**
     * 派生重驱入参：<b>新 {@code runId}、同 {@code traceId}、其余十轴逐字继承</b>（DEC-13 甲）。
     *
     * <p>不换 runId 会撞 {@code uk_two_workflow_run_id}（轨迹表唯一键），而按在册注释
     * 「重复落账即拒，不做幂等重放：轨迹重放等于伪造执行历史」；
     * 换 traceId 则会断开路由台账与主链步序的同轴关系。两者都不是可选风格问题。</p>
     */
    private static MainlineRequest deriveRedriveRequest(MainlineRequest previous) {
        return new MainlineRequest(MainlineRequest.newRunId(), previous.tenantId(), previous.userId(),
                previous.owner(), previous.sessionId(), previous.traceId(), previous.scene(),
                previous.latestMessage(), previous.previousMessages(), previous.retrieveEnabled(),
                previous.draftRequested());
    }

    /** 由 run 结果投影出判定上下文（失败节点取<b>最后一个失败步</b>，与链终态同轴）。 */
    private static RecoveryContext contextOf(String chainId, String runId, int attempt,
                                            long budgetRemainedMillis, MainlineResult result) {
        List<WorkflowNode> executed = result.nodeSequence();
        List<MainlineStepRecord> failed = result.failedSteps();
        if (failed.isEmpty()) {
            return RecoveryContext.noFailure(chainId, runId, attempt, executed, budgetRemainedMillis);
        }
        MainlineStepRecord last = failed.get(failed.size() - 1);
        return new RecoveryContext(chainId, runId, attempt, last.failureCode(), last.node(),
                executed, budgetRemainedMillis);
    }

    /** 生效上限（灰度与文档对账用，禁业务代码据此自行判次数）。 */
    public int redriveCap() {
        return redriveCap;
    }

    /**
     * 实际生效的台账臂名（boot 臂断言用）。
     *
     * <p>本仓 {@code @MapperScan} 的包名命中 0，Mapper 缺 {@code @Mapper} 时容器不会报错，
     * 只会静默退化到内存臂——那条装配事实必须有可读出口，否则「真库留痕」是否成立无从判断
     * （与 {@code RouteEntryConfiguration} 对缺件的 WARN 同源，但这里还要能被测试断到）。</p>
     */
    public String ledgerKind() {
        return ledger.getClass().getSimpleName();
    }

    /** 最坏链步数（交付物①②与测试报告共用的护栏值）。 */
    public int chainStepUpperBound() {
        return LoopGuard.chainStepUpperBound(redriveCap);
    }

    /** 链墙钟预算（由单 run 预算乘算而来，非新常量）。 */
    public long chainDeadlineMillis() {
        return LoopGuard.chainDeadlineMillis(perRunDeadlineMillis, redriveCap);
    }
}
