package com.zl.d71.workflow.state;

import com.zl.d71.workflow.state.WorkflowRunState;
import com.zl.d71.workflow.state.WorkflowStateMachine;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 合法迁移表（任务书 §2.2；<b>唯一权威源</b>，Mermaid 图是它的派生物）。
 *
 * <p><b>矩阵口径</b>（全部由 {@link #assertClosed()} 现算自证，禁引用注释数字）：</p>
 * <ul>
 *   <li>全矩阵 {@code 8 × 8 = }{@link #MATRIX_CELLS}<b> 64 格</b>；</li>
 *   <li>非终态 4 行 × 8 列 ＝ 32 格，其中合法 {@link #LEGAL_EDGES}<b> 20 条</b>、非法 12 格；</li>
 *   <li>终态 4 行 × 8 列 ＝ 32 格<b>全非法</b>（含 4 格终态自环），出边集恒为空集；</li>
 *   <li>唯一合法自环是 {@code RUNNING → RUNNING}（DEC-09，守卫在 {@link WorkflowStateMachine}）。</li>
 * </ul>
 *
 * <p><b>为什么图必须是派生物</b>：D64 已实测 {@code WorkflowDefinition#mermaid} 用
 * {@code Q<position>} 别名 id，交付物①若手写一份连线清单就会与代码漂移。本代同样输出别名 id
 * （{@code S<seq>}），并同时导出 {@link #mermaidIds()} 映射表供 SM-1 做 id↔枚举名互检
 * 与「图边数＝表边数＝20」的双轨判定（任务书 §2.2 判据 4）。</p>
 *
 * <p><b>刻意不做的边</b>（SM-3 逐条钉死，机读码见 {@link #assertLegal}）：</p>
 * <ol>
 *   <li>{@code CREATED → SUCCEEDED}：未跑节点即收口＝伪造执行历史，与 D64
 *       {@code WF_RUN_REJECT_*} 同纪律（任务书 §2.2 判据 1）；</li>
 *   <li>{@code CREATED → WAITING_*}：还没执行就挂起，状态与业务事实脱钩；</li>
 *   <li>{@code CREATED → CREATED}／{@code WAITING_* → WAITING_*}：重放入队不是状态迁移，
 *       由幂等键承担（DEC-06），出现在迁移表里会让「重复事件」与「合法自环」不可分辨；</li>
 *   <li>{@code WAITING_INPUT → WAITING_APPROVAL}：必须先回 RUNNING 执行 EMIT，
 *       不允许跳过执行直接出草稿；</li>
 *   <li>任何终态出边（含 {@code SUCCEEDED → SUCCEEDED}）。</li>
 * </ol>
 *
 * @author  项目迭代（工作流状态机与合法转换）
 */
public final class WorkflowStateTransitions {

    /** 全矩阵格数＝8×8（由枚举基数现算，禁硬编）。 */
    public static final int MATRIX_CELLS = WorkflowRunState.WIDTH * WorkflowRunState.WIDTH;

    /** 非终态行数＝4（现算）。 */
    public static final int OPEN_ROWS = WorkflowRunState.openStates().size();

    /**
     * 迁移表：键覆盖全部 8 枚状态（终态键存在但值为<b>空集</b>，与「键缺失」严格区分——
     * 缺键意味着表不完整，空集意味着该态不可推进）。
     */
    public static final Map<WorkflowRunState, Set<WorkflowRunState>> LEGAL = build();

    /** 合法边总数＝20（现算自 {@link #LEGAL}，非声明常量；供 SM-1 与交付物①互检）。 */
    public static final int LEGAL_EDGES = countLegal(LEGAL);

    /** 初始态（唯一允许的建行情状态）。 */
    public static final WorkflowRunState INITIAL = WorkflowRunState.CREATED;

    private WorkflowStateTransitions() {
        throw new AssertionError("静态迁移表禁实例化");
    }

    private static int countLegal(Map<WorkflowRunState, Set<WorkflowRunState>> table) {
        int n = 0;
        for (Set<WorkflowRunState> targets : table.values()) {
            n += targets.size();
        }
        return n;
    }

    private static Map<WorkflowRunState, Set<WorkflowRunState>> build() {
        Map<WorkflowRunState, Set<WorkflowRunState>> m = new LinkedHashMap<>();
        for (WorkflowRunState s : WorkflowRunState.values()) {
            m.put(s, new LinkedHashSet<>());
        }
        // CREATED：只能开工或整体作废，不可跳步收口
        edge(m, WorkflowRunState.CREATED, WorkflowRunState.RUNNING);
        edge(m, WorkflowRunState.CREATED, WorkflowRunState.FAILED);
        edge(m, WorkflowRunState.CREATED, WorkflowRunState.CANCELLED);
        edge(m, WorkflowRunState.CREATED, WorkflowRunState.EXPIRED);
        // RUNNING：全出边（含 DEC-09 自环）
        edge(m, WorkflowRunState.RUNNING, WorkflowRunState.RUNNING);
        edge(m, WorkflowRunState.RUNNING, WorkflowRunState.WAITING_INPUT);
        edge(m, WorkflowRunState.RUNNING, WorkflowRunState.WAITING_APPROVAL);
        edge(m, WorkflowRunState.RUNNING, WorkflowRunState.SUCCEEDED);
        edge(m, WorkflowRunState.RUNNING, WorkflowRunState.FAILED);
        edge(m, WorkflowRunState.RUNNING, WorkflowRunState.CANCELLED);
        edge(m, WorkflowRunState.RUNNING, WorkflowRunState.EXPIRED);
        // WAITING_INPUT：补充后回 RUNNING，或直接作废（4 条）
        edge(m, WorkflowRunState.WAITING_INPUT, WorkflowRunState.RUNNING);
        edge(m, WorkflowRunState.WAITING_INPUT, WorkflowRunState.FAILED);
        edge(m, WorkflowRunState.WAITING_INPUT, WorkflowRunState.CANCELLED);
        edge(m, WorkflowRunState.WAITING_INPUT, WorkflowRunState.EXPIRED);
        // WAITING_APPROVAL：批→SUCCEEDED，驳→RUNNING（沿 D64 图重跑），或作废（5 条）
        edge(m, WorkflowRunState.WAITING_APPROVAL, WorkflowRunState.RUNNING);
        edge(m, WorkflowRunState.WAITING_APPROVAL, WorkflowRunState.SUCCEEDED);
        edge(m, WorkflowRunState.WAITING_APPROVAL, WorkflowRunState.FAILED);
        edge(m, WorkflowRunState.WAITING_APPROVAL, WorkflowRunState.CANCELLED);
        edge(m, WorkflowRunState.WAITING_APPROVAL, WorkflowRunState.EXPIRED);
        // 终态四枚：不出边（键在、值空集）
        Map<WorkflowRunState, Set<WorkflowRunState>> out =
                new EnumMap<>(WorkflowRunState.class);
        for (Map.Entry<WorkflowRunState, Set<WorkflowRunState>> e : m.entrySet()) {
            out.put(e.getKey(), Collections.unmodifiableSet(new LinkedHashSet<>(e.getValue())));
        }
        return Collections.unmodifiableMap(out);
    }

    private static void edge(Map<WorkflowRunState, Set<WorkflowRunState>> m,
                            WorkflowRunState from, WorkflowRunState to) {
        if (from.terminal()) {
            throw new IllegalStateException("WF_STATE_REJECT_TERMINAL_OUTGOING: 建表期试图给终态加出边 "
                    + from);
        }
        m.get(from).add(to);
    }

    /** 只读判定：该迁移是否在表内。 */
    public static boolean isLegal(WorkflowRunState from, WorkflowRunState to) {
        if (from == null || to == null) {
            return false;
        }
        Set<WorkflowRunState> targets = LEGAL.get(from);
        return targets != null && targets.contains(to);
    }

    /** 合法后继集（终态返回空集，永不返回 null）。 */
    public static Set<WorkflowRunState> legalSuccessors(WorkflowRunState from) {
        if (from == null) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NULL: from 不可为 null");
        }
        Set<WorkflowRunState> targets = LEGAL.get(from);
        return targets == null ? Collections.emptySet() : targets;
    }

    /**
     * 迁移闸：非法即抛 {@link IllegalArgumentException}，机读前缀区分两类原因
     * （终态出边与表内缺失），供 SM-3 断言。
     */
    public static void assertLegal(WorkflowRunState from, WorkflowRunState to) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NULL: 迁移两端不可为 null（from="
                    + from + ", to=" + to + "）");
        }
        if (from.terminal()) {
            throw new IllegalArgumentException("WF_STATE_REJECT_TERMINAL_OUTGOING: 终态 " + from
                    + " 出边集恒空，禁再推进（目标=" + to + "）");
        }
        if (!isLegal(from, to)) {
            throw new IllegalArgumentException("WF_STATE_REJECT_ILLEGAL_TRANSITION: " + from
                    + " → " + to + " 不在迁移表内，合法后继=" + legalSuccessors(from));
        }
    }

    /** 别名 id（{@code S<seq>}）→ 枚举名，供交付物①与 SM-1 做 id↔名互检。 */
    public static Map<String, String> mermaidIds() {
        Map<String, String> ids = new LinkedHashMap<>();
        for (WorkflowRunState s : WorkflowRunState.values()) {
            ids.put("S" + s.seq(), s.name());
        }
        return Collections.unmodifiableMap(ids);
    }

    /**
     * Mermaid 派生图（仅 {@code graph TD}；节点文本英文半角双引号，零 HTML 标签）。
     *
     * <p>边数恒等于 {@link #LEGAL_EDGES}——本方法不接受任何外部边输入，双轨不可能漂移，
     * 漂移即 SM-1 红。</p>
     */
    public static String mermaid() {
        StringBuilder sb = new StringBuilder("graph TD\n");
        for (WorkflowRunState s : WorkflowRunState.values()) {
            sb.append("    S").append(s.seq()).append("[\"").append(s.name())
                    .append(' ').append(s.description()).append("\"]\n");
        }
        for (WorkflowRunState from : WorkflowRunState.values()) {
            for (WorkflowRunState to : LEGAL.get(from)) {
                sb.append("    S").append(from.seq()).append(" --> S").append(to.seq()).append('\n');
            }
        }
        return sb.toString();
    }

    /**
     * 表体自证（SM-1 调用；任一条件不满足直接抛，禁静默）。
     *
     * <ol>
     *   <li>键数＝枚举枚数（终态也在键内，值为空集）；</li>
     *   <li>合法边总数＝20，且非终态行数×列数＝32 格中恰 20 合法、12 非法；</li>
     *   <li>终态出边集恒空；非终态出边集非空；</li>
     *   <li>自环仅 {@code RUNNING}；</li>
     *   <li>每枚非终态都可达终态（无死态）；{@code CREATED} 不可被任何状态指回（单向生命周期）；</li>
     *   <li>{@code INITIAL} 无入边（建行走 {@code Recorder.initial}，不走迁移）。</li>
     * </ol>
     */
    public static void assertClosed() {
        if (LEGAL.size() != WorkflowRunState.WIDTH) {
            throw new IllegalStateException("WF_STATE_DEF_KEY_GAP: 键数=" + LEGAL.size()
                    + " 枚举=" + WorkflowRunState.WIDTH);
        }
        if (LEGAL_EDGES != 20) {
            throw new IllegalStateException("WF_STATE_DEF_EDGE_COUNT: 合法边=" + LEGAL_EDGES + "，应为 20");
        }
        int openCells = OPEN_ROWS * WorkflowRunState.WIDTH;
        if (openCells != 32 || LEGAL_EDGES + 12 != openCells) {
            throw new IllegalStateException("WF_STATE_DEF_CELL_MATH: 非终态格=" + openCells
                    + " 合法=" + LEGAL_EDGES);
        }
        for (WorkflowRunState from : WorkflowRunState.values()) {
            Set<WorkflowRunState> targets = LEGAL.get(from);
            if (targets == null) {
                throw new IllegalStateException("WF_STATE_DEF_EDGE_MISSING: " + from);
            }
            if (from.terminal() != targets.isEmpty()) {
                throw new IllegalStateException("WF_STATE_DEF_TERMINAL_FORM: " + from
                        + " terminal=" + from.terminal() + " 出边数=" + targets.size());
            }
            if (targets.contains(from) && from != WorkflowRunState.RUNNING) {
                throw new IllegalStateException("WF_STATE_DEF_SELF_LOOP: 仅 RUNNING 可自环，实=" + from);
            }
        }
        if (!LEGAL.get(WorkflowRunState.RUNNING).contains(WorkflowRunState.RUNNING)) {
            throw new IllegalStateException("WF_STATE_DEF_NO_SELF_LOOP: DEC-09 要求 RUNNING 自环在册");
        }
        for (WorkflowRunState from : WorkflowRunState.openStates()) {
            if (!canReachTerminal(from, new LinkedHashSet<>())) {
                throw new IllegalStateException("WF_STATE_DEF_DEAD_STATE: " + from + " 不可达任何终态");
            }
        }
        for (WorkflowRunState from : WorkflowRunState.values()) {
            if (LEGAL.get(from).contains(INITIAL)) {
                throw new IllegalStateException("WF_STATE_DEF_ENTRY_REACHABLE: " + from
                        + " 不应指回初始态 " + INITIAL);
            }
        }
    }

    private static boolean canReachTerminal(WorkflowRunState from, Set<WorkflowRunState> seen) {
        if (from.terminal()) {
            return true;
        }
        if (!seen.add(from)) {
            return false;
        }
        for (WorkflowRunState next : LEGAL.get(from)) {
            if (canReachTerminal(next, seen)) {
                return true;
            }
        }
        return false;
    }

    static {
        assertClosed();
    }
}
