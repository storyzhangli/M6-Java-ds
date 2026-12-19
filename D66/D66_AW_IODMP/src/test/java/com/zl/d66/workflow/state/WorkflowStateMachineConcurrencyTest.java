package com.zl.d66.workflow.state;

import com.zl.d66.workflow.model.WorkflowFailureCode;
import com.zl.d66.workflow.model.WorkflowNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SM-5 族｜并发更新（任务书 §4 行 SM-5，配额 6 例，<b>内存 CAS 桩</b>，非 boot）。
 *
 * <p><b>本族证判据形状，SM-B 证库面生效</b>：桩件把 {@code advanceCas} 的语义
 * （{@code WHERE run_id=? AND version=?} ⇒ 影响 0 或 1 行）等价替换为
 * {@code AtomicReference#compareAndSet}。两者互为双轨证据，不是重复劳动
 * ——桩件无法证明 MySQL 的隔离级别与行锁行为，真库臂无法证明判定分支的形状。</p>
 *
 * <p>线程取虚拟线程（JDK 21，与本仓基线一致，不引入线程池配置面）。</p>
 *
 * @author D66 项目迭代（工作流状态机与合法转换）
 */
@DisplayName("SM-5 族｜同版本竞争、判负不变、重读重试与无丢失更新")
class WorkflowStateMachineConcurrencyTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 18, 13, 0, 0);

    private static final String TENANT = "two-fixture-tenant-sm5";

    /** 竞争目标态（均自 RUNNING 可达；下标奇偶在 SM-5-5 中另有分工）。 */
    private static final WorkflowRunState[] RACE_TARGETS = {WorkflowRunState.FAILED,
            WorkflowRunState.CANCELLED, WorkflowRunState.EXPIRED, WorkflowRunState.WAITING_INPUT};

    /** 一次尝试：生效标记与其提案<b>成对记录</b>（并发下两个 list 的下标会错位，故不拆开存）。 */
    private record Attempt(boolean win, WorkflowStatePO proposal) {
    }

    /** 一轮竞争的结果集。 */
    private record Race(List<Attempt> attempts) {

        int wins() {
            int n = 0;
            for (Attempt a : attempts) {
                if (a.win()) {
                    n++;
                }
            }
            return n;
        }

        List<Boolean> flags() {
            List<Boolean> out = new ArrayList<>(attempts.size());
            for (Attempt a : attempts) {
                out.add(Boolean.valueOf(a.win()));
            }
            return out;
        }

        /** 恰一胜时返回该胜方提案，否则抛（把「多胜」当场判死，禁静默取第一个）。 */
        WorkflowStatePO winner() {
            WorkflowStatePO found = null;
            int n = 0;
            for (Attempt a : attempts) {
                if (a.win()) {
                    n++;
                    found = a.proposal();
                }
            }
            if (n != 1) {
                throw new IllegalStateException("胜者数≠1（实=" + n + "）");
            }
            return found;
        }
    }

    /** 库面 CAS 的内存等价桩：版本不符或 run 不符即影响 0 行。 */
    private static final class CasStub {

        private final AtomicReference<WorkflowStatePO> row;

        private final AtomicInteger wins = new AtomicInteger();

        private final AtomicInteger losses = new AtomicInteger();

        CasStub(WorkflowStatePO initial) {
            this.row = new AtomicReference<>(initial);
        }

        WorkflowStatePO read() {
            return row.get();
        }

        boolean cas(WorkflowStatePO next, int expectedVersion) {
            WorkflowStatePO current = row.get();
            if (current == null || !next.getRunId().equals(current.getRunId())
                    || !Objects.equals(current.getVersion(), expectedVersion)) {
                losses.incrementAndGet();
                return false;
            }
            if (!row.compareAndSet(current, next)) {
                losses.incrementAndGet();
                return false;
            }
            wins.incrementAndGet();
            return true;
        }
    }

    @Test
    @DisplayName("SM-5-1 八线程抢同一 version ⇒ 恰 1 例生效、7 例判负")
    void eightThreadsOnSameVersionProduceExactlyOneWinner() throws Exception {
        WorkflowStatePO base = running();
        CasStub stub = new CasStub(base);
        Race race = compete(stub, base, 8);
        assertEquals(8, race.attempts().size());
        assertEquals(1, race.wins(), "同版本并发必须恰 1 胜，实=" + race.flags());
        assertEquals(1, stub.wins.get());
        assertEquals(7, stub.losses.get());
        assertEquals(base.getVersion() + 1, stub.read().getVersion());
    }

    @Test
    @DisplayName("SM-5-2 判负方不得改写行：落库行恒等于唯一胜方提案")
    void losersLeaveTheRowUntouched() throws Exception {
        WorkflowStatePO base = running();
        CasStub stub = new CasStub(base);
        Race race = compete(stub, base, 8);
        assertEquals(1, race.wins());
        WorkflowStatePO persisted = stub.read();
        assertSame(race.winner(), persisted,
                "落库行必须是胜方提案本身（败方提案不得覆盖）");
        assertEquals(base.getVersion() + 1, persisted.getVersion(),
                "7 个败方不得叠加推进版本");
        assertEquals(base.getStepSeq() + 1, persisted.getStepSeq(),
                "7 个败方不得叠加推进步序");
        assertEquals(1, stub.wins.get());
    }

    @Test
    @DisplayName("SM-5-3 判负后重读版本可重试成功（且不产生二次推进）")
    void retryAfterLossSucceedsAfterReread() {
        WorkflowStatePO base = running();
        CasStub stub = new CasStub(base);
        String key = WorkflowStateRecorder.eventKeyFor(base, WorkflowRunState.FAILED,
                WorkflowNode.RETRIEVE);
        WorkflowStatePO stale = WorkflowStateMachine.apply(base, WorkflowRunState.FAILED,
                WorkflowNode.RETRIEVE, key, WorkflowFailureCode.TOOL_TIMEOUT, "第一次尝试",
                base.getVersion(), T0.plusSeconds(1)).row();
        assertTrue(stub.cas(stale, base.getVersion()));
        assertFalse(stub.cas(stale, base.getVersion()), "同版本重投必须判负");

        WorkflowStatePO fresh = stub.read();
        assertEquals(WorkflowRunState.FAILED.code(), fresh.getState());
        assertEquals(base.getVersion() + 1, fresh.getVersion(),
                "基线 running() 已在 version=1，生效一次即 +1");
        assertEquals(1, stub.wins.get());
        assertEquals(1, stub.losses.get());
    }

    @Test
    @DisplayName("SM-5-4 同事件键并发：一次生效＋四次 reused，绝不二次推进")
    void duplicateEventKeyNeverDoubleApplies() {
        WorkflowStatePO base = running();
        CasStub stub = new CasStub(base);
        // 目标非终态（RUNNING 自环到下一节点），否则终态闸会先于幂等判定生效。
        String sharedKey = WorkflowStateRecorder.eventKeyFor(base, WorkflowRunState.RUNNING,
                WorkflowNode.RISK_GATE);
        int applied = 0;
        int reused = 0;
        for (int i = 0; i < 5; i++) {
            WorkflowStatePO view = stub.read();
            WorkflowStateMachine.Outcome out = WorkflowStateMachine.apply(view,
                    WorkflowRunState.RUNNING, WorkflowNode.RISK_GATE, sharedKey, null,
                    "上游回执重投", view.getVersion(), T0.plusSeconds(i));
            if (out.reused()) {
                reused++;
                continue;
            }
            if (stub.cas(out.row(), view.getVersion())) {
                applied++;
            }
        }
        assertEquals(1, applied, "同一事件键最多生效一次");
        assertEquals(4, reused, "其余四次必须判为重放");
        assertEquals(base.getVersion() + 1, stub.read().getVersion(), "重放不推版本");
        assertEquals(base.getStepSeq() + 1, stub.read().getStepSeq(), "重放不推步序");
        assertEquals(WorkflowNode.RISK_GATE.code(), stub.read().getCurrentNode());
    }

    @Test
    @DisplayName("SM-5-5 合法与非法混跑：非法臂全按码被拒且不污染行")
    void illegalProposalsAreRejectedUnderConcurrency() throws Exception {
        WorkflowStatePO base = running();
        CasStub stub = new CasStub(base);
        List<Boolean> illegalRejected = Collections.synchronizedList(new ArrayList<>());
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch gate = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    await(gate);
                    if (idx % 2 == 0) {
                        try {
                            WorkflowStateMachine.apply(base, WorkflowRunState.CREATED,
                                    WorkflowNode.AUTHZ,
                                    WorkflowStateRecorder.eventKeyFor(base,
                                            WorkflowRunState.CREATED, WorkflowNode.AUTHZ),
                                    null, null, base.getVersion(), T0.plusSeconds(idx));
                            illegalRejected.add(Boolean.FALSE);
                        } catch (IllegalArgumentException expected) {
                            illegalRejected.add(expected.getMessage()
                                    .startsWith("WF_STATE_REJECT_ILLEGAL_TRANSITION"));
                        }
                    } else {
                        WorkflowRunState target = RACE_TARGETS[idx % RACE_TARGETS.length];
                        WorkflowStatePO next = WorkflowStateMachine.apply(base, target,
                                WorkflowNode.RETRIEVE,
                                WorkflowStateRecorder.eventKeyFor(base, target,
                                        WorkflowNode.RETRIEVE), null, "竞争臂-" + idx,
                                base.getVersion(), T0.plusSeconds(idx)).row();
                        stub.cas(next, base.getVersion());
                    }
                }));
            }
            gate.countDown();
            for (Future<?> f : futures) {
                f.get(20, TimeUnit.SECONDS);
            }
        }
        assertEquals(4, illegalRejected.size());
        assertEquals(0, count(illegalRejected, false), "四枚非法臂未全部按 _ILLEGAL_TRANSITION 抛出");
        assertEquals(1, stub.wins.get(), "奇数臂共用同一版本快照，应恰 1 胜");
        assertEquals(3, stub.losses.get());
        List<String> allowed = List.of(WorkflowRunState.CANCELLED.code(),
                WorkflowRunState.WAITING_INPUT.code());
        assertTrue(allowed.contains(stub.read().getState()),
                "落库态必须来自合法臂，实=" + stub.read().getState());
        assertFalse(WorkflowRunState.CREATED.code().equals(stub.read().getState()),
                "非法臂不得改写行");
    }

    @Test
    @DisplayName("SM-5-6 十轮竞争无丢失更新：最终 version 增量＝轮数")
    void tenRoundsHaveNoLostUpdate() throws Exception {
        WorkflowStatePO base = running();
        CasStub stub = new CasStub(base);
        int rounds = 10;
        for (int r = 0; r < rounds; r++) {
            WorkflowStatePO view = stub.read();
            // 目标态必须由<b>当前状态</b>决定（RUNNING↔WAITING_INPUT 交替）：
            // 若按下标固定，某轮胜方进入 WAITING_INPUT 后，同轮的 WAITING_INPUT 臂会撞非法迁移。
            WorkflowRunState target = WorkflowRunState.of(view.getState()) == WorkflowRunState.RUNNING
                    ? WorkflowRunState.WAITING_INPUT : WorkflowRunState.RUNNING;
            Race race = compete(stub, view, 8, new WorkflowRunState[]{target});
            assertEquals(1, race.wins(), "第 " + r + " 轮胜者数不符：" + race.flags());
        }
        assertEquals(base.getVersion() + rounds, stub.read().getVersion(),
                "无丢失更新：版本增量必须等于生效轮数");
        assertEquals(base.getStepSeq() + rounds, stub.read().getStepSeq());
        assertEquals(rounds, stub.wins.get());
    }

    /** {@code threads} 个虚拟线程用<b>同一快照</b>各打一次 CAS（默认竞争面）。 */
    private static Race compete(CasStub stub, WorkflowStatePO base, int threads)
            throws InterruptedException {
        return compete(stub, base, threads, RACE_TARGETS);
    }

    private static Race compete(CasStub stub, WorkflowStatePO base, int threads,
                               WorkflowRunState[] targets) throws InterruptedException {
        List<Attempt> attempts = Collections.synchronizedList(new ArrayList<>());
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch gate = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    await(gate);
                    WorkflowRunState target = targets[idx % targets.length];
                    WorkflowNode node = nodeFor(base, target);
                    WorkflowStatePO next = WorkflowStateMachine.apply(base, target, node,
                            WorkflowStateRecorder.eventKeyFor(base, target, node),
                            target == WorkflowRunState.FAILED
                                    ? WorkflowFailureCode.TOOL_TIMEOUT : null,
                            "竞争臂-" + idx, base.getVersion(), T0.plusSeconds(idx)).row();
                    attempts.add(new Attempt(stub.cas(next, base.getVersion()), next));
                }));
            }
            gate.countDown();
            for (Future<?> f : futures) {
                try {
                    f.get(20, TimeUnit.SECONDS);
                } catch (Exception e) {
                    fail("并发臂异常：" + e, e);
                }
            }
        }
        return new Race(attempts);
    }

    /**
     * 目标态对应的节点取值：自环臂（RUNNING→RUNNING）必须沿 D64 EDGES 前进，
     * 其余臂沿用当前节点（合法，因为非自环臂不触发相邻闸）。
     *
     * <p>当唯一后继是 AUDIT（即 {@code APPROVAL} 之后）时回落当前节点——本族不测收口，
     * 落到 AUDIT 会让下一轮的 {@code WAITING_INPUT} 撞「等待态不能在审计节点」闸（SM-3-12 已单独覆盖）。</p>
     */
    private static WorkflowNode nodeFor(WorkflowStatePO base, WorkflowRunState target) {
        WorkflowNode previous = WorkflowNode.valueOf(base.getCurrentNode());
        if (target == WorkflowRunState.RUNNING) {
            for (WorkflowNode n : com.zl.d66.workflow.WorkflowDefinition.successors(previous)) {
                if (n != WorkflowNode.AUDIT) {
                    return n;
                }
            }
            return previous;
        }
        return previous;
    }

    /**
     * 胜方提案定位：{@code results} 与 {@code proposals} 由同一线程按同序追加，
     * 因此下标一一对应（并发下各自 list 内部顺序不保证，但配对关系由线程内顺序保证）。
     */
    private static void await(CountDownLatch gate) {
        try {
            gate.await(20, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static int count(List<Boolean> list, boolean want) {
        int n = 0;
        for (Boolean b : list) {
            if (b.booleanValue() == want) {
                n++;
            }
        }
        return n;
    }

    private static WorkflowStatePO running() {
        String run = "WFS-" + "3".repeat(32);
        WorkflowStatePO created = WorkflowStateMachine.open(run, TENANT, "two-fixture-user-sm5",
                "", "", WorkflowNode.AUTHZ, "two-fixture-trace-sm5",
                WorkflowStateEventPolicy.keyOf(TENANT, run, WorkflowRunState.CREATED,
                        WorkflowRunState.CREATED, WorkflowNode.AUTHZ.code(),
                        WorkflowStateRecorder.INITIAL_STEP), T0).row();
        return WorkflowStateMachine.apply(created, WorkflowRunState.RUNNING, WorkflowNode.RETRIEVE,
                WorkflowStateRecorder.eventKeyFor(created, WorkflowRunState.RUNNING,
                        WorkflowNode.RETRIEVE), null, null, created.getVersion(),
                T0.plusSeconds(1)).row();
    }
}
