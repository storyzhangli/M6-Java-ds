package com.zl.d66.workflow.state;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SM-1 族｜迁移表本体自证（任务书 §4 行 SM-1，配额 12 例，非 boot）。
 *
 * <p>本族只回答一个问题：<b>表本身是否等于 §2.2 的口径</b>——矩阵 64 格、合法 20 边、
 * 终态 32 格全非法、唯一自环在 RUNNING、图是表的派生物。推进语义的合法/非法臂在
 * SM-2／SM-3，不在本族重复。</p>
 *
 * @author D66 项目迭代（工作流状态机与合法转换）
 */
@DisplayName("SM-1 族｜8×8 迁移矩阵、20 条合法边与图↔表双轨互检")
class WorkflowStateTransitionsTest {

    /** 表 §2.2 判据 4 的行分布口径（现算核对，禁只信注释）。 */
    private static final Map<WorkflowRunState, Integer> EXPECTED_ROW_WIDTH = Map.of(
            WorkflowRunState.CREATED, 4,
            WorkflowRunState.RUNNING, 7,
            WorkflowRunState.WAITING_INPUT, 4,
            WorkflowRunState.WAITING_APPROVAL, 5);

    @Test
    @DisplayName("SM-1-1 全矩阵格数＝8×8＝64，且由枚举基数现算")
    void matrixCellCountMatchesEnumWidthProduct() {
        assertEquals(8, WorkflowRunState.values().length, "状态轴枚数必须为 8（DEC-03 甲）");
        assertEquals(WorkflowRunState.WIDTH, WorkflowRunState.values().length,
                "WIDTH 常量与枚数漂移");
        assertEquals(64, WorkflowStateTransitions.MATRIX_CELLS);
        assertEquals(WorkflowRunState.WIDTH * WorkflowRunState.WIDTH,
                WorkflowStateTransitions.MATRIX_CELLS);
    }

    @Test
    @DisplayName("SM-1-2 合法边总数＝20，且＝表内值集求和（无双源）")
    void legalEdgeCountIsTwentyAndSelfConsistent() {
        int sum = 0;
        for (Set<WorkflowRunState> targets : WorkflowStateTransitions.LEGAL.values()) {
            sum += targets.size();
        }
        assertEquals(20, WorkflowStateTransitions.LEGAL_EDGES, "合法边必须为 20（§2.2 判据 4）");
        assertEquals(WorkflowStateTransitions.LEGAL_EDGES, sum,
                "LEGAL_EDGES 与表体求和不同源（存在第二套计数）");
    }

    @Test
    @DisplayName("SM-1-3 终态 4 行出边恒空集，32 格全非法（含终态自环）")
    void terminalRowsHaveNoOutgoingEdges() {
        assertEquals(4, WorkflowRunState.terminalStates().size());
        int cells = 0;
        for (WorkflowRunState t : WorkflowRunState.terminalStates()) {
            Set<WorkflowRunState> targets = WorkflowStateTransitions.legalSuccessors(t);
            assertTrue(targets.isEmpty(), "终态 " + t + " 出边必须为空集，实=" + targets);
            for (WorkflowRunState to : WorkflowRunState.values()) {
                cells++;
                assertFalse(WorkflowStateTransitions.isLegal(t, to), "终态出边被判合法：" + t + "→" + to);
                assertThrows(IllegalArgumentException.class,
                        () -> WorkflowStateTransitions.assertLegal(t, to));
            }
        }
        assertEquals(32, cells, "终态格数必须为 4×8＝32");
    }

    @Test
    @DisplayName("SM-1-4 键数＝8 且终态键在册（空集≠缺键）；非终态 32 格中合法 20／非法 12")
    void keyCoverageDistinguishesEmptySetFromMissingKey() {
        assertEquals(8, WorkflowStateTransitions.LEGAL.size(), "终态必须也在键内（值为空集）");
        for (WorkflowRunState s : WorkflowRunState.values()) {
            assertNotNull(WorkflowStateTransitions.LEGAL.get(s), "缺键：" + s);
        }
        int openCells = WorkflowStateTransitions.OPEN_ROWS * WorkflowRunState.WIDTH;
        assertEquals(32, openCells);
        assertEquals(4, WorkflowStateTransitions.OPEN_ROWS);
        assertEquals(12, openCells - WorkflowStateTransitions.LEGAL_EDGES,
                "非终态非法格必须为 12");
    }

    @Test
    @DisplayName("SM-1-5 每行出边数逐行等于 §2.2 口径（CREATED 4／RUNNING 7／WAITING_INPUT 4／WAITING_APPROVAL 5）")
    void perRowOutDegreeMatchesTaskbook() {
        for (Map.Entry<WorkflowRunState, Integer> e : EXPECTED_ROW_WIDTH.entrySet()) {
            assertEquals(e.getValue(), WorkflowStateTransitions.LEGAL.get(e.getKey()).size(),
                    "行出边数漂移：" + e.getKey());
        }
        assertEquals(20, EXPECTED_ROW_WIDTH.values().stream().mapToInt(Integer::intValue).sum(),
                "行口径自身必须合计 20");
    }

    @Test
    @DisplayName("SM-1-6 唯一合法自环是 RUNNING→RUNNING（DEC-09 甲）")
    void selfLoopExistsOnlyOnRunning() {
        assertTrue(WorkflowStateTransitions.isLegal(WorkflowRunState.RUNNING,
                WorkflowRunState.RUNNING), "RUNNING 自环必须在册（DEC-09）");
        for (WorkflowRunState s : WorkflowRunState.values()) {
            if (s == WorkflowRunState.RUNNING) {
                continue;
            }
            assertFalse(WorkflowStateTransitions.isLegal(s, s), "非法自环在册：" + s);
        }
    }

    @Test
    @DisplayName("SM-1-7 判据 1：CREATED→SUCCEEDED 非法（未跑节点即收口＝伪造执行历史）")
    void createdCannotJumpToSucceeded() {
        assertFalse(WorkflowStateTransitions.isLegal(WorkflowRunState.CREATED,
                WorkflowRunState.SUCCEEDED));
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateTransitions.assertLegal(WorkflowRunState.CREATED,
                        WorkflowRunState.SUCCEEDED));
        assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_ILLEGAL_TRANSITION"),
                "机读前缀不符：" + ex.getMessage());
    }

    @Test
    @DisplayName("SM-1-8 无死态：每枚非终态沿表可达某终态")
    void everyOpenStateReachesATerminal() {
        for (WorkflowRunState from : WorkflowRunState.openStates()) {
            assertTrue(canReachTerminal(from, new LinkedHashSet<>()), "死态：" + from);
        }
    }

    @Test
    @DisplayName("SM-1-9 初始态无入边（建行走 Recorder.initial，不走迁移）")
    void initialHasNoIncomingEdge() {
        assertEquals(WorkflowRunState.CREATED, WorkflowStateTransitions.INITIAL);
        for (WorkflowRunState from : WorkflowRunState.values()) {
            assertFalse(WorkflowStateTransitions.LEGAL.get(from).contains(WorkflowRunState.CREATED),
                    from + " 不应指回 CREATED");
        }
    }

    @Test
    @DisplayName("SM-1-10 Mermaid 边数＝20 且是表的派生物（id↔枚举名互检）")
    void mermaidIsDerivedFromTable() {
        String graph = WorkflowStateTransitions.mermaid();
        Matcher nodes = Pattern.compile("^\\s{4}S\\d+\\[\"", Pattern.MULTILINE).matcher(graph);
        int nodeCount = 0;
        while (nodes.find()) {
            nodeCount++;
        }
        assertEquals(8, nodeCount, "节点声明数必须等于状态枚数");

        Matcher edges = Pattern.compile("^\\s{4}S(\\d+) --> S(\\d+)$", Pattern.MULTILINE).matcher(graph);
        List<String> pairs = new ArrayList<>();
        while (edges.find()) {
            pairs.add(edges.group(1) + "->" + edges.group(2));
        }
        assertEquals(WorkflowStateTransitions.LEGAL_EDGES, pairs.size(),
                "图边数必须等于表边数（双轨互检，§2.2 判据 4）");

        Map<String, String> ids = WorkflowStateTransitions.mermaidIds();
        assertEquals(8, ids.size());
        Set<String> seen = new LinkedHashSet<>();
        for (String pair : pairs) {
            String[] parts = pair.split("->");
            String from = ids.get("S" + parts[0]);
            String to = ids.get("S" + parts[1]);
            assertNotNull(from, "图出现未登记 id：S" + parts[0]);
            assertNotNull(to, "图出现未登记 id：S" + parts[1]);
            assertTrue(WorkflowStateTransitions.isLegal(WorkflowRunState.valueOf(from),
                            WorkflowRunState.valueOf(to)),
                    "图边不在表内：" + from + "→" + to);
            assertTrue(seen.add(from + "→" + to), "图边重复：" + from + "→" + to);
        }
        assertEquals(20, seen.size());
    }

    @Test
    @DisplayName("SM-1-11 Mermaid 语法闸：仅 graph TD、文本用英文半角双引号、零 HTML 标签")
    void mermaidGrammarGuard() {
        String graph = WorkflowStateTransitions.mermaid();
        assertTrue(graph.startsWith("graph TD\n"), "首行必须是 graph TD");
        assertFalse(graph.contains("<"), "禁 HTML 标签（线级规范 §8）：" + graph);
        assertFalse(graph.indexOf('\u201C') >= 0 || graph.indexOf('\u201D') >= 0,
                "禁全角引号（U+201C/U+201D），节点文本必须用英文半角双引号");
        assertTrue(graph.indexOf('"') >= 0, "派生图应使用英文半角双引号");
        assertTrue(graph.contains("\"CREATED "), "节点文本应以枚举名打头，便于 id↔名互检");
        assertFalse(graph.contains("subgraph"), "本代图不引入子图，避免派生口径分叉");
    }

    @Test
    @DisplayName("SM-1-12 状态轴自证：seq 连续、code==name、开闭集各 4、of 严格解析、表体 assertClosed 通过")
    void stateAxisSelfCheck() {
        WorkflowStateTransitions.assertClosed();
        List<Integer> seqs = new ArrayList<>();
        int longest = 0;
        for (WorkflowRunState s : WorkflowRunState.values()) {
            seqs.add(s.seq());
            assertEquals(s.name(), s.code(), "机器码必须与枚举名逐字相同");
            assertFalse(s.description() == null || s.description().isBlank(), "文案缺失：" + s);
            longest = Math.max(longest, s.name().length());
        }
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7, 8), seqs, "seq 必须 1..8 连续无空洞");
        assertTrue(longest <= WorkflowRunState.MAX_CODE_LENGTH,
                "最长枚举名 " + longest + " 超过 state 列宽 " + WorkflowRunState.MAX_CODE_LENGTH);
        assertEquals(4, WorkflowRunState.openStates().size());
        assertEquals(4, WorkflowRunState.terminalStates().size());
        assertThrows(IllegalArgumentException.class, () -> WorkflowRunState.of("running"),
                "严格解析必须拒小写（库面脏值不得被洗成合法态）");
        assertThrows(IllegalArgumentException.class, () -> WorkflowRunState.of("DONE"));
        assertThrows(IllegalArgumentException.class, () -> WorkflowRunState.of(null));
        assertEquals(WorkflowRunState.RUNNING, WorkflowRunState.of("RUNNING"));
    }

    private static boolean canReachTerminal(WorkflowRunState from, Set<WorkflowRunState> seen) {
        if (from.terminal()) {
            return true;
        }
        if (!seen.add(from)) {
            return false;
        }
        for (WorkflowRunState next : WorkflowStateTransitions.legalSuccessors(from)) {
            if (canReachTerminal(next, seen)) {
                return true;
            }
        }
        return false;
    }
}
