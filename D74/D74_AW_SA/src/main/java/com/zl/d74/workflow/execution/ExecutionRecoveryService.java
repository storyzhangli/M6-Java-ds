package com.zl.d74.workflow.execution;

import com.zl.d74.workflow.execution.ExecutionRecord;
import com.zl.d74.workflow.execution.ExecutionRecordRepository;
import com.zl.d74.workflow.execution.ExecutionVerdict;
import com.zl.d74.workflow.execution.MybatisExecutionRecordRepository;
import com.zl.d74.workflow.mainline.MainlineClock;
import com.zl.d74.workflow.model.WorkflowNode;
import com.zl.d74.workflow.state.WorkflowRunState;
import com.zl.d74.workflow.state.WorkflowStateMachine;
import com.zl.d74.workflow.state.WorkflowStatePO;
import com.zl.d74.workflow.state.WorkflowStateRecorder;
import com.zl.d74.workflow.state.WorkflowStateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 执行记录恢复编排（本代主题「重启后恢复未完成流程」的落点件）。
 *
 * <p><b>它做什么</b>：扫某租户的未完成执行记录 → 逐行判定（{@link ExecutionVerdict}）→
 * 只对 {@link ExecutionVerdict#STALE_UNFINISHED} 行<b>推进一步</b>到
 * {@link WorkflowRunState#EXPIRED}（在册语义＝"执行超时或审批窗口失效"）→
 * 输出一份计数自洽的 {@link ExecutionScanOutcome}。
 * 目标态选 {@code EXPIRED} 而非 {@code FAILED} 的理由是硬的：进入 {@code FAILED} 必须携带
 * {@code error_code}（{@code WorkflowStateRecorder} 的 R5 闸），而"陈旧未完成"没有可归因的
 * 18 枚在册失败码中的任何一枚——本代绝不扩枚举（DEC-04 甲）；
 * {@code EXPIRED} 是四枚非终态<b>都有出边</b>（{@code WorkflowStateTransitions.LEGAL} 实测
 * {@code CREATED/RUNNING/WAITING_INPUT/WAITING_APPROVAL} 各含 {@code EXPIRED}）且语义吻合的唯一目标。</p>
 *
 * <p><b>它不做什么（四条硬边界）</b>：
 * ① <b>不重跑主链</b>——续跑需引擎扩契约，属前代遗留未授权项（DEC-04 甲）；
 * ② <b>不自建写通道</b>——收口只走 {@code WorkflowStateRepository#advanceCas}
 * 这一在册 CAS 入口（{@code WorkflowMainline:740}、{@code AssociationAxisExecutor:139} 同门）；
 * ③ <b>不重试、不轮转</b>——CAS 判负即让位并计数，本轮每行最多一次写尝试，
 * 这就是「禁止无限循环」在本件上的结构性保证（同 {@code WorkflowRecoveryController} 的三重保证口径）；
 * ④ <b>不改写终态行</b>——{@code WorkflowStateMachine#apply} 对终态一律拒写，
 * 本件把它转成 {@code reused} 计数（"重复触发不产生第二笔写"的正向证据），
 * 不转成异常上抛给调用方。</p>
 *
 * <p><b>重复触发为什么安全</b>：幂等锚是 {@code last_event_key}（DEC-07 甲）。事件键由
 * {@link WorkflowStateRecorder#eventKeyFor} 从当前行确定性派生，同一行第二次到达时要么已终态
 * （扫描谓词不再命中），要么被状态机判重放／同键异载荷冲突——三种结局都不产生第二笔生效写。
 * 另有一道<b>版本前置闸</b>：写前重读的行若版本已变（扫描与写之间有人推进），本件直接让位，
 * 绝不"按最新版本强行写"。</p>
 *
 * <p><b>阈值单源</b>：陈旧阈值真值在仓储侧（由装配方从在册常量
 * {@code ResumeTaskPolicy.CLAIM_LEASE_MILLIS} 传入），本件通过
 * {@link ExecutionRecordRepository#staleMillis()} 回读，绝不另存一份。</p>
 *
 * <p><b>标识轴不外泄</b>：本件日志与结论只带机读码与计数；状态机抛出的
 * {@code WF_STATE_REJECT_*} 原文不含标识轴（其 {@code redact} 在 state 包内已处理），
 * 本件只取前缀入结论。</p>
 *
 * <p><b>本件不带 Spring 注解</b>：bean 由 {@code ExecutionRecoveryConfiguration} 在灰度位
 * {@code app.workflow.execution.enabled=true} 时装配（缺键＝不装配，沿用
 * {@code RecoveryConfiguration} 的 {@code matchIfMissing=false} 形制），
 * 故既不会在既有上下文里凭空多出默认 bean，也不会因缺依赖让启动失败。</p>
 *
 * @author  项目迭代（执行记录与持久化状态）
 */
public final class ExecutionRecoveryService {

    private static final Logger LOG = LoggerFactory.getLogger(ExecutionRecoveryService.class);

    /** 批量上限（沿用 {@code MybatisExecutionRecordRepository.SCAN_LIMIT_MAX}，禁两套数）。 */
    public static final int SCAN_LIMIT_MAX = MybatisExecutionRecordRepository.SCAN_LIMIT_MAX;

    /** 收口摘要（不含标识轴原文、不含凭据字面、不含裸十六进制，长度远低 512 列宽）。 */
    public static final String SUMMARY_STALE_EXPIRED =
            "重启后扫描判定为陈旧未完成，执行记录恢复器按 EXPIRED 收口";

    /** 机读码：节点轴不可解析（状态轴 current_node 落到了非在册节点值）。 */
    public static final String NOTE_NODE_UNAVAILABLE = "WF_EXEC_REJECT_NODE_UNKNOWN";

    /** 状态机前缀：终态拒写（＝重复触发命中）。 */
    static final String PREFIX_TERMINAL = "WF_STATE_REJECT_TERMINAL_OUTGOING";

    /** 状态机前缀：同键异载荷冲突（＝重复触发命中）。 */
    static final String PREFIX_CONFLICT = "WF_STATE_REJECT_EVENT_CONFLICT";

    private final ExecutionRecordRepository records;
    private final WorkflowStateRepository stateRepository;
    private final MainlineClock clock;

    public ExecutionRecoveryService(ExecutionRecordRepository records,
                                    WorkflowStateRepository stateRepository,
                                    MainlineClock clock) {
        this.records = Objects.requireNonNull(records, "records 不可为 null");
        this.stateRepository = Objects.requireNonNull(stateRepository,
                "stateRepository 不可为 null（收口必须走在册 CAS 入口）");
        this.clock = Objects.requireNonNull(clock, "clock 不可为 null（禁隐式时钟）");
    }

    /**
     * 只扫描、只判定、<b>零写</b>（灰度开态的第一段，也是"重启后能看到什么"的证据入口）。
     *
     * @param tenantId 租户谓词
     * @param limit    批量上限（1..1000）
     * @return 计数自洽的快照（{@code closed/reused/yielded/skipped} 恒 0）
     */
    public ExecutionScanOutcome scanOnly(String tenantId, int limit) {
        LocalDateTime now = clock.now();
        List<ExecutionRecord> rows = records.scanOpen(tenantId, limit);
        Map<ExecutionVerdict, Integer> counts = bucket(rows);
        ExecutionScanOutcome outcome = new ExecutionScanOutcome(tenantId, now,
                records.staleMillis(), rows.size(), counts, 0, 0, 0, 0, List.of());
        outcome.assertConsistent();
        LOG.debug("执行记录只读扫描完成：批量={}，行数={}，陈旧桶={}",
                limit, rows.size(), counts.get(ExecutionVerdict.STALE_UNFINISHED));
        return outcome;
    }

    /**
     * 扫描并对陈旧未完成行收口（恢复动作；每行至多一次写尝试，判负即让位）。
     *
     * @param tenantId 租户谓词
     * @param limit    批量上限（1..1000）
     * @return 计数自洽的快照；{@link ExecutionScanOutcome#assertConsistent()} 已在返回前执行
     */
    public ExecutionScanOutcome recoverStale(String tenantId, int limit) {
        LocalDateTime now = clock.now();
        List<ExecutionRecord> rows = records.scanOpen(tenantId, limit);
        Map<ExecutionVerdict, Integer> counts = bucket(rows);
        int closed = 0;
        int reused = 0;
        int yielded = 0;
        int skipped = 0;
        List<String> notes = new ArrayList<>();
        for (ExecutionRecord record : rows) {
            if (record.verdict() != ExecutionVerdict.STALE_UNFINISHED) {
                continue;
            }
            CloseResult result = closeOne(record, now);
            switch (result) {
                case CLOSED -> closed++;
                case REPLAYED -> reused++;
                case YIELDED -> yielded++;
                case NODE_UNAVAILABLE -> {
                    skipped++;
                    if (!notes.contains(NOTE_NODE_UNAVAILABLE)) {
                        notes.add(NOTE_NODE_UNAVAILABLE);
                    }
                }
            }
        }
        ExecutionScanOutcome outcome = new ExecutionScanOutcome(tenantId, now,
                records.staleMillis(), rows.size(), counts, closed, reused, yielded, skipped, notes);
        outcome.assertConsistent();
        LOG.info("执行记录恢复完成：租户键控行数={}，陈旧桶={}，收口={}，重放={}，让位={}，跳过={}",
                rows.size(), counts.get(ExecutionVerdict.STALE_UNFINISHED), closed, reused,
                yielded, skipped);
        return outcome;
    }

    /**
     * 单行一次收口尝试（包私有以便单测直接逼出四类结局，公开面不额外扩口）。
     *
     * <p>写序：读裸行 → 版本前置闸 → 派生事件键 → 状态机推进（终态／冲突按重放计）
     * → {@code advanceCas} → 生效／让位。</p>
     */
    CloseResult closeOne(ExecutionRecord record, LocalDateTime now) {
        WorkflowNode node;
        try {
            node = WorkflowNode.valueOf(record.getCurrentNode());
        } catch (RuntimeException ex) {
            return CloseResult.NODE_UNAVAILABLE;
        }
        WorkflowStatePO current = records.readStateRow(record.getTenantId(), record.getRunId());
        if (current == null) {
            return CloseResult.YIELDED;
        }
        // 终态闸置于版本闸之前：并发方若已把该行收口，本轮属"重复触发命中"而非让位，
        // 计数语义必须分开——让位意味着本代没做成任何事，重放意味着事已完成。
        if (WorkflowRunState.of(current.getState()).terminal()) {
            return CloseResult.REPLAYED;
        }
        if (!Objects.equals(current.getVersion(), record.getVersion())) {
            return CloseResult.YIELDED;
        }
        String eventKey = WorkflowStateRecorder.eventKeyFor(current, WorkflowRunState.EXPIRED, node);
        WorkflowStateMachine.Outcome outcome;
        try {
            outcome = WorkflowStateMachine.apply(current, WorkflowRunState.EXPIRED, node, eventKey,
                    null, SUMMARY_STALE_EXPIRED, current.getVersion(), now);
        } catch (RuntimeException ex) {
            String message = ex.getMessage() == null ? "" : ex.getMessage();
            if (message.startsWith(PREFIX_TERMINAL) || message.startsWith(PREFIX_CONFLICT)) {
                return CloseResult.REPLAYED;
            }
            // 其余一律上抛：本代绝不把「未知缺陷」洗成「让位」，那会制造假绿。
            throw ex;
        }
        if (outcome.reused()) {
            return CloseResult.REPLAYED;
        }
        if (!stateRepository.advanceCas(outcome.row(), current.getVersion())) {
            return CloseResult.YIELDED;
        }
        return CloseResult.CLOSED;
    }

    /** 单行收口的四类结局（封闭集，禁第 5 值）。 */
    public enum CloseResult {
        /** CAS 生效，状态轴已推到 {@code EXPIRED}。 */
        CLOSED,
        /**
         * 重复触发命中：裸读行已终态（并发方已完成收口），或同键同载荷命中 D65 幂等路径。
         * <p>与 {@link #YIELDED} <b>必须分开</b>：让位＝本代没做成任何事；重放＝事已完成，
         * 只是不由本代完成。合并两桶会在证据上掩盖"恢复到底有没有用"。</p>
         */
        REPLAYED,
        /** CAS 判负、行不可见或版本已变，本件让位且不重试。 */
        YIELDED,
        /** 节点轴不可解析，不可动作。 */
        NODE_UNAVAILABLE
    }

    /** 判定分桶（现算，六桶齐备，供交付物②直接引用）。 */
    private static Map<ExecutionVerdict, Integer> bucket(List<ExecutionRecord> rows) {
        Map<ExecutionVerdict, Integer> m = new EnumMap<>(ExecutionVerdict.class);
        for (ExecutionVerdict v : ExecutionVerdict.values()) {
            m.put(v, 0);
        }
        for (ExecutionRecord r : rows) {
            m.merge(r.verdict(), 1, Integer::sum);
        }
        return m;
    }
}
