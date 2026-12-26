package com.zl.d73.workflow.failure;

import com.zl.d73.workflow.failure.ChainAttemptRecord;
import com.zl.d73.workflow.failure.FailureSource;
import com.zl.d73.workflow.failure.LoopGuard;
import com.zl.d73.workflow.failure.RecoveryReason;
import com.zl.d73.workflow.model.WorkflowFailureCode;
import com.zl.d73.workflow.model.WorkflowNode;
import com.zl.d73.workflow.state.WorkflowRunState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 链尝试台账端口（写面只追加，读面只按链计数）。
 *
 * <p><b>端口化的理由</b>：恢复判定必须在<b>没有数据库</b>的形态下也能被穷举测试
 * （五闸全组合若都要真库臂，代价与不稳定度都不可接受）；同时生产装配又要真库证据
 * （DEC-07 甲）。因此本代与 D66/D67 同形制：内存实现负责判定与单测，
 * MyBatis 实现负责真库留痕，二者对<b>同一组结构闸</b>负责——
 * 校验逻辑落在本接口的 {@link #requireShape} 静态方法上，两臂共用同一份，
 * 避免「内存臂放行、库臂拒绝」或反向的口径分裂。</p>
 *
 * @author 项目迭代（失败分支、重试与终止）
 */
public interface ChainAttemptLedger {

    /** 无值占位（空串＝「无」的唯一写法，禁「无」/NA/NULL 三套并存）。 */
    String NONE = ChainAttemptRecord.NONE;

    /**
     * 追加一行。
     *
     * @return 影响行数（幂等重放命中同结论时返 0）
     * @throws IllegalArgumentException 行形制非法（标识形态、枚举名越界、序号非法、时刻缺失）
     * @throws IllegalStateException    {@code WF_LOOP_GUARD_TRIP}（越上限仍尝试入账）
     */
    int append(ChainAttemptRecord row);

    /** 按链读取全部尝试行（按尝试号升序；缺链返空表，空表不等于失败）。 */
    List<ChainAttemptRecord> findByChainId(String chainId);

    /** 本链已发生的尝试次数（重驱判定前的对账读，禁与 {@code LoopGuard} 的写侧上限互替）。 */
    int attemptsOf(String chainId);

    /** 在册链数（仅用于测试与证据对账，禁进业务判定）。 */
    int chainCount();

    // ---------- 双臂共用的结构闸 ----------

    Set<String> SOURCE_CODES = withEmpty(names(FailureSource.values()));
    Set<String> FAILURE_CODES = withEmpty(names(WorkflowFailureCode.values()));
    Set<String> NODE_CODES = withEmpty(names(WorkflowNode.values()));
    Set<String> DISPOSITION_CODES = names(RecoveryDisposition.values());
    Set<String> REASON_CODES = names(RecoveryReason.values());
    Set<String> STATE_CODES = names(WorkflowRunState.values());

    /**
     * 入账前的结构闸（内存臂与库臂同值）。
     *
     * <p><b>为什么约束落在 Java 而不是库面 CHECK</b>：实测本仓同族表
     * （{@code two_route_decision}／{@code two_mainline_step}）的码列均为
     * {@code VARCHAR} 无 CHECK，本代新表逐字沿用该形制以保持族内一致。
     * 于是「有人自造一枚 {@code RETRY_FOREVER} 塞进库」这件事只能在写入点拦——
     * 拦在这里，两臂都拦，绕过仓储直接 {@code mapper.insert} 之外的任何路径都不存在。</p>
     */
    static void requireShape(ChainAttemptRecord row) {
        Objects.requireNonNull(row, "row 不可为 null");
        LoopGuard.requireChainIdForm(row.chainId());
        if (!ChainAttemptRecord.isRunIdForm(row.runId())) {
            throw new IllegalArgumentException("WF_ATTEMPT_REJECT_RUN_ID: run_id 形态非法 run="
                    + row.runId() + "（须为 WFS-＋32 位十六进制，与 MainlineRequest.newRunId 同族）");
        }
        if (row.tenantId() == null || row.tenantId().isBlank()) {
            throw new IllegalArgumentException("WF_ATTEMPT_REJECT_TENANT: tenant_id 不可为空"
                    + "（身份缺失应归一为 " + ChainAttemptRecord.identity(null) + "，禁空串绕过归属轴）");
        }
        if (row.attemptNo() < LoopGuard.FIRST_ATTEMPT) {
            throw new IllegalArgumentException("WF_ATTEMPT_REJECT_SEQ: attempt_no=" + row.attemptNo()
                    + " 必须 >= " + LoopGuard.FIRST_ATTEMPT);
        }
        requireCode(SOURCE_CODES, row.source(), "source_code");
        requireCode(FAILURE_CODES, row.failureCode(), "failure_code");
        requireCode(NODE_CODES, row.failedNode(), "failed_node");
        requireCode(DISPOSITION_CODES, row.disposition(), "disposition_code");
        requireCode(REASON_CODES, row.reason(), "reason_code");
        requireCode(STATE_CODES, row.closingState(), "closing_state");
        if (row.executedNodes() < 0) {
            throw new IllegalArgumentException("WF_ATTEMPT_REJECT_NODES: executed_nodes="
                    + row.executedNodes() + " 不可为负");
        }
        if (row.budgetRemainedMs() < 0L) {
            throw new IllegalArgumentException("WF_ATTEMPT_REJECT_BUDGET: budget_remained_ms="
                    + row.budgetRemainedMs() + " 不可为负（负数意味着时钟回拨，不是「预算用完」）");
        }
        if (row.decidedAt() == null) {
            throw new IllegalArgumentException("WF_ATTEMPT_REJECT_TIME: decided_at 不可为 null"
                    + "（时刻只由调用方时钟注入，禁组件取系统时间顶替）");
        }
        // 码值与失败事实的成对关系（RecoveryContext 构造期已钉一次，此处防旁路写入）
        boolean hasFailure = !NONE.equals(row.failureCode());
        boolean hasSource = !NONE.equals(row.source());
        if (hasFailure != hasSource) {
            throw new IllegalArgumentException("WF_ATTEMPT_REJECT_PAIRING: failure_code 与 source_code"
                    + " 必须同空同非空（实：failure=" + row.failureCode() + ", source=" + row.source() + "）");
        }
    }

    static void requireCode(Set<String> allowed, String value, String column) {
        if (value == null || !allowed.contains(value)) {
            throw new IllegalArgumentException("WF_ATTEMPT_REJECT_CODE: " + column + "=" + value
                    + " 不在在册封闭值集内（在册枚数含空串占位=" + allowed.size() + "）");
        }
    }

    /**
     * 十一字段判同（剔除 {@code decidedAt}）：同一 attemptNo 的重放必须结论完全一致才算幂等。
     *
     * <p>时刻列不参与比较是有意为之：重放的判定时刻天然不同，若把它算进比较，
     * 幂等臂永远不成立，「重放返 0」这条判据就无从验证（与
     * {@code MybatisRouteDecisionRepository#sameAxis} 八列同参的取舍一致）。</p>
     */
    static boolean sameIgnoringTime(ChainAttemptRecord a, ChainAttemptRecord b) {
        if (a == null || b == null) {
            return false;
        }
        return a.attemptNo() == b.attemptNo()
                && Objects.equals(a.chainId(), b.chainId())
                && Objects.equals(a.runId(), b.runId())
                && Objects.equals(ChainAttemptRecord.identity(a.tenantId()),
                        ChainAttemptRecord.identity(b.tenantId()))
                && Objects.equals(a.source(), b.source())
                && Objects.equals(a.failureCode(), b.failureCode())
                && Objects.equals(a.failedNode(), b.failedNode())
                && Objects.equals(a.disposition(), b.disposition())
                && Objects.equals(a.reason(), b.reason())
                && Objects.equals(a.closingState(), b.closingState())
                && a.executedNodes() == b.executedNodes()
                && a.budgetRemainedMs() == b.budgetRemainedMs();
    }

    /** 只读快照工具（双臂共用，避免各自再写一份排序）。 */
    static List<ChainAttemptRecord> sortedByAttempt(List<ChainAttemptRecord> rows) {
        List<ChainAttemptRecord> copy = new ArrayList<>(rows == null ? List.of() : rows);
        copy.sort((a, b) -> Integer.compare(a.attemptNo(), b.attemptNo()));
        return Collections.unmodifiableList(copy);
    }

    static Set<String> names(Enum<?>[] values) {
        Set<String> names = new LinkedHashSet<>();
        for (Enum<?> value : values) {
            names.add(value.name());
        }
        return Set.copyOf(names);
    }

    static Set<String> withEmpty(Set<String> names) {
        Set<String> merged = new LinkedHashSet<>(names);
        merged.add(ChainAttemptRecord.NONE);
        return Set.copyOf(merged);
    }

    /**
     * 内存实现（单测、无库装配与降级形态）。
     *
     * <p><b>三条硬闸与库臂同值</b>：① 结构闸走 {@link #requireShape}；② 尝试号必须恰为
     * 「已有次数＋1」——跳号或重复号都意味着有人在链外伪造进度；③ 越上限即抛
     * {@code WF_LOOP_GUARD_TRIP}，使「超限写入」不可能发生。
     * 同一 attemptNo 的重复追加按十一字段全等判幂等：全等返 0，任一不等抛。</p>
     */
    final class InMemory implements ChainAttemptLedger {

        private final Map<String, List<ChainAttemptRecord>> rows = new LinkedHashMap<>();

        private final int redriveCap;

        public InMemory(int redriveCap) {
            LoopGuard.validateCap(redriveCap);
            this.redriveCap = redriveCap;
        }

        public InMemory() {
            this(LoopGuard.CHAIN_REDRIVE_CAP);
        }

        @Override
        public synchronized int append(ChainAttemptRecord row) {
            requireShape(row);
            List<ChainAttemptRecord> held = rows.get(row.chainId());
            if (held == null) {
                held = new ArrayList<>();
                rows.put(row.chainId(), held);
            }
            if (row.attemptNo() != held.size() + 1) {
                if (row.attemptNo() <= held.size()) {
                    ChainAttemptRecord same = held.get(row.attemptNo() - 1);
                    if (ChainAttemptLedger.sameIgnoringTime(same, row)) {
                        return 0;
                    }
                    throw new IllegalStateException("WF_ATTEMPT_REJECT_REROLL: chain=" + row.chainId()
                            + " 尝试号 " + row.attemptNo() + " 已存在且结论不同——同一次尝试"
                            + "出现两种判定，说明恢复层有隐藏可变态");
                }
                throw new IllegalStateException("WF_ATTEMPT_REJECT_GAP: chain=" + row.chainId()
                        + " 期望尝试号 " + (held.size() + 1) + "，实=" + row.attemptNo()
                        + "（尝试号必须连续，跳号＝伪造进度）");
            }
            if (LoopGuard.runCountExceeded(row.attemptNo(), redriveCap)) {
                throw new IllegalStateException("WF_LOOP_GUARD_TRIP: chain=" + row.chainId()
                        + " 尝试号 " + row.attemptNo() + " 超过允许 run 数 " + (redriveCap + 1)
                        + "，重驱预算已尽仍尝试入账");
            }
            held.add(row);
            return 1;
        }

        @Override
        public synchronized List<ChainAttemptRecord> findByChainId(String chainId) {
            LoopGuard.requireChainIdForm(chainId);
            List<ChainAttemptRecord> held = rows.get(chainId);
            return held == null ? List.of() : ChainAttemptLedger.sortedByAttempt(held);
        }

        @Override
        public synchronized int attemptsOf(String chainId) {
            return findByChainId(chainId).size();
        }

        @Override
        public synchronized int chainCount() {
            return rows.size();
        }

        /** 生效上限（证据件与测试对账用）。 */
        public int redriveCap() {
            return redriveCap;
        }
    }
}
