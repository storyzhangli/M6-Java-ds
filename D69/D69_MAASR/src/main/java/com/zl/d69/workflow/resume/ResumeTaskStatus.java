package com.zl.d69.workflow.resume;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 恢复任务的执行状态（D69 R2／P1-02 第 8 条的封闭承载体）。
 *
 * <p><b>为什么必须有这一枚独立枚举</b>：R2 扫描实测在册 {@code two_workflow_recovery}
 * 是「链尝试判定台账」——只追加、无 status 列、建行后不得改写（{@code ChainAttemptPO} 类注释
 * 原文），它回答的是「第 N 次跑成了什么判定」，<b>不能</b>回答「这次恢复还欠不欠、
 * 能不能重试、要不要转人工」。R2 任务书要求的五态（PENDING／PROCESSING／SUCCEEDED／
 * FAILED／TERMINAL）在既有库面上零承载体，故新开本枚枚举 ＋ 新表
 * {@code two_approval_resume_task}（用户 2026-12-22 裁决甲）。</p>
 *
 * <p><b>与执行态轴的边界（禁混用）</b>：本枚举描述的是<b>恢复任务</b>的生命周期，
 * 不是 {@code WorkflowRunState}（工作流执行到哪）。二者不可互相推定：
 * 任务 {@code SUCCEEDED} 意味着「关联状态行已收口且续链有产出」，
 * 而关联行本身落在 {@code SUCCEEDED@AUDIT} 还是 {@code CANCELLED@APPROVAL}
 * 由 {@code ApprovalFlowDecision} 决定。本件源码<b>零</b> {@code WorkflowRunState} 引用。</p>
 *
 * <p><b>封闭集纪律</b>（沿用 D65 {@code WorkflowRunState}／D68 {@code RecoveryDisposition}
 * 的同族形制）：声明序唯一、{@link #WIDTH} 与枚数逐字对账、非法值 {@code of(String)} 严格拒绝
 * （禁大小写宽容、禁 trim 后接受），迁移只允许 {@link #LEGAL_EDGES} 在册 6 条，
 * 两个终态拒一切出边。</p>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
public enum ResumeTaskStatus {

    /** 已承诺但未开始：与审批行同事务落盘，进程此刻退出也不会丢（P1-02 第 2 个重点场景）。 */
    PENDING(1, false),

    /** 已被某一消费者认领（{@code claim} CAS 命中），正在执行关联轴与续链。 */
    PROCESSING(2, false),

    /** 恢复成功：关联状态轴已收口且续链产出执行标识。 */
    SUCCEEDED(3, true),

    /** 恢复失败但可重试：按退避阶梯排入 {@code next_attempt_at}，未超上限前不得当终态读。 */
    FAILED(4, false),

    /** 不可恢复，需人工介入：业务拒绝／状态冲突直接落此，或重试越上限后由策略收口至此。 */
    TERMINAL(5, true);

    /** 声明的封闭集宽度（结构测试现算对账，禁手写常量漂移）。 */
    public static final int WIDTH = 5;

    /** 允许的推进边数（下方 {@link #LEGAL_EDGES} 的逐字对账基准）。 */
    public static final int EDGE_WIDTH = 7;

    /** 允许的重试上限硬边界（防把 {@code max_attempts} 配成无界，即 R1 已钉死的「禁无限循环」）。 */
    public static final int MAX_ATTEMPTS_LIMIT = 9;

    /** 状态机迁移表：键＝起点，值＝允许的终点集；终态两枚刻意<b>不出现在键集</b>。 */
    private static final Map<ResumeTaskStatus, Set<ResumeTaskStatus>> LEGAL_EDGES;

    static {
        Map<ResumeTaskStatus, Set<ResumeTaskStatus>> m = new LinkedHashMap<>();
        m.put(PENDING, Set.of(PROCESSING, TERMINAL));
        m.put(PROCESSING, Set.of(SUCCEEDED, FAILED, TERMINAL));
        m.put(FAILED, Set.of(PROCESSING, TERMINAL));
        LEGAL_EDGES = Collections.unmodifiableMap(m);
    }

    private final int seq;
    private final boolean terminal;

    ResumeTaskStatus(int seq, boolean terminal) {
        this.seq = seq;
        this.terminal = terminal;
    }

    /** 声明序号（1..5，逐字对账用）。 */
    public int seq() {
        return seq;
    }

    /** 是否终态（{@code SUCCEEDED}／{@code TERMINAL}）。{@code FAILED} 刻意<b>非</b>终态：仍可重试。 */
    public boolean terminal() {
        return terminal;
    }

    /** 机读码＝枚举名逐字（与 {@code ApprovalFlowEvent#code()} 同形制，禁另立缩写表）。 */
    public String code() {
        return name();
    }

    /** 逐字解析：{@code null}／空串／大小写不符／含空格一律拒。 */
    public static ResumeTaskStatus of(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("RS_REJECT_STATUS_NULL: 恢复任务态不可为空（禁 NA／无 字面）");
        }
        for (ResumeTaskStatus value : values()) {
            if (value.name().equals(raw)) {
                return value;
            }
        }
        throw new IllegalArgumentException("RS_REJECT_STATUS_ILLEGAL: 恢复任务态不在封闭集内（实测长度="
                + raw.length() + "）");
    }

    /** 在册合法迁移判定（终态行拒一切事件，与 D65 状态机同一口径）。 */
    public static boolean isLegal(ResumeTaskStatus from, ResumeTaskStatus to) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("RS_REJECT_EDGE_NULL: 迁移两端不可为 null");
        }
        return LEGAL_EDGES.getOrDefault(from, Set.of()).contains(to);
    }

    /** 某态的全部合法后继（终态回空集）。 */
    public static Set<ResumeTaskStatus> legalSuccessors(ResumeTaskStatus from) {
        return LEGAL_EDGES.getOrDefault(from, Set.of());
    }

    /** 非法即抛（供 {@code MybatisResumeTaskRepository} 的转换前置闸使用）。 */
    public static void assertLegal(ResumeTaskStatus from, ResumeTaskStatus to) {
        if (!isLegal(from, to)) {
            throw new IllegalStateException("RS_REJECT_EDGE_ILLEGAL: 恢复任务态迁移不合法（"
                    + from.name() + "→" + to.name() + "），禁绕过状态机推进");
        }
    }

    /** 在册边集（不可变视图，供交付件现算对账）。 */
    public static Set<String> edges() {
        Set<String> out = new LinkedHashSet<>();
        LEGAL_EDGES.forEach((from, tos) -> tos.forEach(to -> out.add(from.name() + "→" + to.name())));
        return Collections.unmodifiableSet(out);
    }

    /**
     * 封闭集自证：枚数＝宽度、序号连续无空洞、终态数＝2、边数＝{@link #EDGE_WIDTH}。
     * 任一不符即抛——本方法由结构测试现算调用，不是文档承诺。
     */
    public static void assertClosedSet() {
        ResumeTaskStatus[] values = values();
        if (values.length != WIDTH) {
            throw new IllegalStateException("RS_DEF_WIDTH_GAP: 声明宽度=" + WIDTH
                    + " 实测枚数=" + values.length);
        }
        for (int i = 0; i < values.length; i++) {
            if (values[i].seq != i + 1) {
                throw new IllegalStateException("RS_DEF_SEQ_GAP: 序号非 1..N 连续（位=" + (i + 1)
                        + " 实测=" + values[i].seq + "）");
            }
        }
        int terminalCount = 0;
        for (ResumeTaskStatus value : values) {
            if (value.terminal) {
                terminalCount++;
            }
        }
        if (terminalCount != 2) {
            throw new IllegalStateException("RS_DEF_TERMINAL_GAP: 终态应恰 2 枚，实测=" + terminalCount);
        }
        if (edges().size() != EDGE_WIDTH) {
            throw new IllegalStateException("RS_DEF_EDGE_GAP: 在册边应 " + EDGE_WIDTH + " 条，实测="
                    + edges().size());
        }
        for (ResumeTaskStatus value : values) {
            if (value.terminal && !legalSuccessors(value).isEmpty()) {
                throw new IllegalStateException("RS_DEF_TERMINAL_OUTBOUND: 终态存在出边 " + value.name());
            }
            if (!value.terminal && legalSuccessors(value).isEmpty()) {
                throw new IllegalStateException("RS_DEF_DEADLOCK: 非终态无出边即死锁 " + value.name());
            }
        }
    }
}
