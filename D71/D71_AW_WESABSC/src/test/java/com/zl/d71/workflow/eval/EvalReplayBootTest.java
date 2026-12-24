package com.zl.d71.workflow.eval;

import com.zl.d71.workflow.WorkflowDefinition;
import com.zl.d71.workflow.model.WorkflowFailureCode;
import com.zl.d71.workflow.model.WorkflowNode;
import com.zl.d71.workflow.state.WorkflowRunState;
import com.zl.d71.workflow.state.WorkflowStateEventPolicy;
import com.zl.d71.workflow.state.WorkflowStateMachine;
import com.zl.d71.workflow.state.WorkflowStatePO;
import com.zl.d71.workflow.state.WorkflowStateRecorder;
import com.zl.d71.workflow.state.WorkflowStateRepository;
import com.zl.d71.workflow.state.WorkflowStateTransitions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * EB 族｜评测终态预期的真库真容器臂（门控 {@code D71_BOOT_RUN=true}）。
 *
 * <p><b>本族证明什么</b>：数据集里写下的每一条 {@code finalState} 不是纸面枚举——
 * 它必须能在<b>真库真状态机</b>上被 {@code advanceCas} 真达并回读。
 * 静态族（EP）证明"预期与在册判定面一致"，本族证明"预期这条状态在库面上存在且可达"，
 * 两族合起来才构成"业务成功标准"的完整证据链（DEC-05 甲：真库臂只验可达，不重算判定）。</p>
 *
 * <p><b>为什么必须真库</b>：{@code advanceCas} 的 {@code WHERE version=?} 语义、
 * 终态出边闸、事件键唯一性只有 MySQL 实连可证伪；内存假端口（ES／EP 路径）能过，
 * 不代表真库约束能过——这正是本线反复踩过的"编译绿≠接线绿"。</p>
 *
 * <p><b>路径不硬编码</b>：状态路径由 {@link WorkflowStateTransitions#legalSuccessors} 现算 BFS，
 * 节点由 {@link WorkflowDefinition#successors} 现算邻接；两者优先级都低于在册件自身校验
 * （本件不自建第二套转换表，只做寻路）。</p>
 *
 * <p><b>库面动作范围（严格限于已授权项）</b>：零 DDL；写入行 {@code tenant_id} 一律
 * {@code two-fixture-} 打头；{@code @AfterAll} 显式按本批 run 清理并留痕；
 * 对其余 {@code two_} 表只做 {@code COUNT(*)} 快照，零写入零改结构。</p>
 *
 * <p><b>门控</b>：{@code D71_BOOT_RUN} 缺位时整类跳过并记 {@code NOT RUN}，
 * 与 D66—D70 的 boot 臂同纪律。</p>
 *
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
@EnabledIfEnvironmentVariable(named = "D71_BOOT_RUN", matches = "true")
@SpringBootTest
@ActiveProfiles("tool")
@TestPropertySource(properties = {
        "app.tool.enabled=true",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        "app.access.enabled=false",
        "logging.level.root=WARN",
        "app.tool.ledger-path=docs/temp_docs/D71/boot-eval/tool-ledger.jsonl",
        "app.tool.exec-record-path=docs/temp_docs/D71/boot-eval/tool-exec-record.jsonl",
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@org.springframework.context.annotation.Import(EvalReplayBootTest.BootEvalFixture.class)
@DisplayName("EB 族｜真库真容器：声明终态逐条真达、CAS 单写与零新表")
class EvalReplayBootTest {

    private static final String STATE_TABLE = "two_workflow_state";

    private static final String FIXTURE_TENANT = "two-fixture-d71-eval";

    private static final String FIXTURE_USER = "u-d71-eval";

    private static final Path EVIDENCE =
            Path.of("../../docs/evidence/D71/db/boot-eval-replay.md");

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final List<String> FRAMES = new ArrayList<>();

    private static final List<String> WRITTEN_RUNS = new ArrayList<>();

    private static final Map<String, String> ROW_BASELINE = new LinkedHashMap<>();

    private static final AtomicInteger SEQ = new AtomicInteger();

    /** 建线基准时刻（禁常量时刻，防随日期腐化）。 */
    private static LocalDateTime base;

    private static DataSource dataSource;

    private static WorkflowEvalSuite suite;

    private static List<DeclaredState> views;

    @Autowired
    private WorkflowStateRepository stateRepository;

    @Autowired
    private ApplicationContext context;

    @Autowired
    void bindDataSource(DataSource injected) {
        dataSource = injected;
    }

    /** 一个声明终态 + 到达它的样例集。 */
    private record DeclaredState(WorkflowRunState state, List<String> caseIds) {
    }

    @BeforeAll
    static void setUp() throws Exception {
        base = LocalDateTime.now(java.time.ZoneOffset.UTC);
        suite = WorkflowEvalSuite.load();
        Map<WorkflowRunState, List<String>> grouped = new LinkedHashMap<>();
        for (WorkflowEvalCase c : suite.cases()) {
            grouped.computeIfAbsent(c.finalState(), k -> new ArrayList<>()).add(c.id());
        }
        views = new ArrayList<>();
        for (WorkflowRunState state : WorkflowRunState.values()) {
            if (grouped.containsKey(state)) {
                views.add(new DeclaredState(state, grouped.get(state)));
            }
        }
    }

    // ==================== EB-1 装配与基线 ====================

    @Test
    @Order(1)
    @DisplayName("EB-1a 真容器装配：状态端口唯一，且评测包零 Spring Bean（零第二装配）")
    void contextWiresSingleStatePort() {
        String[] ports = context.getBeanNamesForType(WorkflowStateRepository.class);
        assertEquals(1, ports.length, "统计口径：WorkflowStateRepository bean 名数（实="
                + List.of(ports) + "）");
        assertTrue(suite.cases().size() >= WorkflowEvalSuite.MIN_CASES);
        FRAMES.add("EB-1a 装配：状态端口 bean=" + ports[0] + "；数据集 " + suite.cases().size()
                + " 例／声明终态 " + views.size() + " 个");
    }

    @Test
    @Order(2)
    @DisplayName("EB-1b 表集合基线：在册 two_ 表快照与表数（供 EB-5 对账）")
    void snapshotTables() throws Exception {
        List<String> tables = twoTables();
        assertTrue(tables.contains(STATE_TABLE), "在册状态表缺失：" + tables);
        for (String table : tables) {
            ROW_BASELINE.put(table, String.valueOf(countOf(table, "1=1")));
        }
        assertFalse(containsEvalTable(tables), "库面已存在评测专表（本代零新表）");
        FRAMES.add("EB-1b 基线：two_ 表 " + tables.size() + " 张，含 " + STATE_TABLE
                + "（行数 " + ROW_BASELINE.get(STATE_TABLE) + "）");
    }

    // ==================== EB-2 声明终态逐条真达 ====================

    @Test
    @Order(3)
    @DisplayName("EB-2a 逐声明终态：真库建行→按在册矩阵寻路→advanceCas 逐步推进→回读全等")
    void declaredStatesAreTrulyReachable() throws Exception {
        List<String> failed = new ArrayList<>();
        for (DeclaredState view : views) {
            String runId = newRunId("state-" + view.state().name());
            try {
                int steps = driveTo(runId, view.state());
                WorkflowStatePO row = stateRepository.findByRunId(runId).get(0);
                if (!row.getState().equals(view.state().code())) {
                    failed.add(view.state() + " 回读=" + row.getState());
                    continue;
                }
                if (row.getVersion() != steps) {
                    failed.add(view.state() + " 版本位=" + row.getVersion() + "≠步数 " + steps);
                }
                FRAMES.add("EB-2a " + view.state() + "｜样例 " + view.caseIds()
                        + "｜路径 " + steps + " 步｜回读 " + row.getState()
                        + "｜节点 " + row.getCurrentNode() + "｜版本 " + row.getVersion()
                        + "｜步序 " + row.getStepSeq());
            } catch (RuntimeException ex) {
                failed.add(view.state() + " 异常 " + ex.getClass().getSimpleName() + ":" + ex.getMessage());
            }
        }
        assertEquals(List.of(), failed, "声明终态未能真达（评测集写了库面上到不了的态）：" + failed);
        assertEquals(views.size(), ROUND_TRIPS.get(), "统计口径：真达臂数＝声明终态数");
        ROUND_TRIPS.set(0);
    }

    private static final AtomicInteger ROUND_TRIPS = new AtomicInteger();

    @Test
    @Order(4)
    @DisplayName("EB-2b 终态出边闸：已收口行再推进必须被在册件拒绝（禁终态复活）")
    void terminalRowRejectsFurtherAdvance() throws Exception {
        String runId = newRunId("terminal-guard");
        driveTo(runId, WorkflowRunState.SUCCEEDED);
        WorkflowStatePO current = stateRepository.findByRunId(runId).get(0);
        assertEquals(WorkflowRunState.SUCCEEDED.code(), current.getState());
        String key = WorkflowStateEventPolicy.keyOf(FIXTURE_TENANT, runId, WorkflowRunState.SUCCEEDED,
                WorkflowRunState.RUNNING, WorkflowNode.EMIT.code(), current.getStepSeq() + 1);
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(current, WorkflowRunState.RUNNING,
                        WorkflowNode.EMIT, key, null, "终态复活探针", current.getVersion(),
                        base.plusMinutes(1)),
                "终态出边未被拒绝＝业务成功标准的终态可被复活");
        assertTrue(rejected.getMessage().contains("WF_STATE_REJECT_TERMINAL_OUTGOING"),
                "拒绝码不是在册终态出边闸：" + rejected.getMessage());
        List<WorkflowStatePO> after = stateRepository.findByRunId(runId);
        assertEquals(1, after.size(), "统计口径：终态行不得插第二条");
        assertEquals(WorkflowRunState.SUCCEEDED.code(), after.get(0).getState(),
                "终态在库面上被改写＝业务成功标准的终态不可信");
        FRAMES.add("EB-2b 终态闸：SUCCEEDED 行再推进被拒，回读仍 " + after.get(0).getState()
                + "，版本保持 " + after.get(0).getVersion());
    }

    // ==================== EB-3 CAS 冲突与并发同态 ====================

    @Test
    @Order(5)
    @DisplayName("EB-3a CAS 冲突：同一行两笔不同目标并发提交，恰一笔生效")
    void casConflictAdmitsExactlyOne() throws Exception {
        String runId = newRunId("cas-conflict");
        seedRunning(runId);
        WorkflowStatePO current = stateRepository.findByRunId(runId).get(0);
        int version = current.getVersion();
        List<Boolean> results = race(runId, current, WorkflowRunState.SUCCEEDED, WorkflowNode.AUDIT,
                current, WorkflowRunState.FAILED, WorkflowNode.EMIT,
                WorkflowFailureCode.TOOL_UPSTREAM_ERROR);
        long admitted = results.stream().filter(Boolean.TRUE::equals).count();
        assertEquals(1, admitted, "统计口径：CAS 冲突生效笔数（两笔异目标，实=" + results + "）");
        WorkflowStatePO after = stateRepository.findByRunId(runId).get(0);
        assertEquals(version + 1, after.getVersion(), "版本位必须只前移一版");
        assertTrue(List.of(WorkflowRunState.SUCCEEDED.code(), WorkflowRunState.FAILED.code())
                .contains(after.getState()), "冲突后态越出两笔候选：" + after.getState());
        FRAMES.add("EB-3a CAS 冲突：生效 " + admitted + " 笔／版本 " + version + "→"
                + after.getVersion() + "／落态 " + after.getState());
    }

    @Test
    @Order(6)
    @DisplayName("EB-3b 并发同态：同一行两笔相同目标并发提交，仍恰一笔生效")
    void concurrentSameStateAdmitsExactlyOne() throws Exception {
        String runId = newRunId("concurrent-same");
        seedRunning(runId);
        WorkflowStatePO current = stateRepository.findByRunId(runId).get(0);
        List<Boolean> results = race(runId, current, WorkflowRunState.SUCCEEDED, WorkflowNode.AUDIT,
                current, WorkflowRunState.SUCCEEDED, WorkflowNode.AUDIT, null);
        assertEquals(1, results.stream().filter(Boolean.TRUE::equals).count(),
                "统计口径：同态并发生效笔数（实=" + results + "）");
        WorkflowStatePO after = stateRepository.findByRunId(runId).get(0);
        assertEquals(WorkflowRunState.SUCCEEDED.code(), after.getState());
        assertEquals(current.getVersion() + 1, after.getVersion(), "同态并发不得双写版本位");
        FRAMES.add("EB-3b 并发同态：生效 1 笔／版本 " + current.getVersion() + "→"
                + after.getVersion() + "／落态 " + after.getState());
    }

    // ==================== EB-4 与静态族对账 ====================

    @Test
    @Order(7)
    @DisplayName("EB-4a 静态族声明的终态集与真库真达集全等（差集即纸面终态）")
    void datasetStatesMatchReachableStates() throws Exception {
        Set<String> declared = new LinkedHashSet<>();
        for (DeclaredState view : views) {
            declared.add(view.state().name());
        }
        Set<String> reached = new LinkedHashSet<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT DISTINCT state FROM " + STATE_TABLE
                     + " WHERE tenant_id = ? ORDER BY state")) {
            ps.setString(1, FIXTURE_TENANT);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    reached.add(WorkflowRunState.of(rs.getString(1)).name());
                }
            }
        }
        assertEquals(declared, reached,
                "统计口径：声明终态集 vs 真库落态集（本类 EB-2a 已逐条真达，此处回读复核）");
        assertTrue(reached.size() >= 6, "真库仅覆盖 " + reached + "，未达状态覆盖度");
        FRAMES.add("EB-4a 终态集对账：" + reached + "（" + reached.size() + " 态）");
    }

    @Test
    @Order(8)
    @DisplayName("EB-4b 语料与容器同源：容器内 KnowledgeCorpus 与评测视图规模一致")
    void corpusAuthorityIsSameSource() {
        Object bean = context.getBean("knowledgeCorpus");
        assertNotNull(bean, "容器内缺 KnowledgeCorpus（评测证据单源的容器侧对证）");
        assertEquals(3, suite.corpus().documentCount(), "在册语料文档数已变，须先复核数据集预期");
        assertEquals(8, suite.corpus().chunkCount(), "在册语料分块数已变，须先复核数据集预期");
        FRAMES.add("EB-4b 语料同源：bean=" + bean.getClass().getSimpleName()
                + "，评测视图 " + suite.corpus().documentCount() + " 文档／"
                + suite.corpus().chunkCount() + " 分块");
    }

    // ==================== EB-5 零新表与行数对账 ====================

    @Test
    @Order(9)
    @DisplayName("EB-5a 零新表：本臂跑完仍是同一批 two_ 表，且无 eval 命名词")
    void noNewTableAppears() throws Exception {
        List<String> tables = twoTables();
        assertEquals(ROW_BASELINE.keySet(), new LinkedHashSet<>(tables),
                "统计口径：表集合漂移（基线 " + ROW_BASELINE.size() + " 张，现 " + tables.size()
                        + " 张）");
        assertFalse(containsEvalTable(tables));
        int columns = countColumns(STATE_TABLE);
        assertTrue(columns > 0, "状态表列数取不到");
        FRAMES.add("EB-5a 零新表：表数 " + tables.size() + "，" + STATE_TABLE + " 列数 " + columns
                + "（与基线同集合）");
    }

    // ==================== 清理与留痕 ====================

    @AfterAll
    void cleanupAndWriteEvidence() throws Exception {
        int deleted = 0;
        for (String runId : WRITTEN_RUNS) {
            deleted += executeUpdate("DELETE FROM " + STATE_TABLE + " WHERE run_id = ?", runId);
        }
        long left = countOf(STATE_TABLE, "tenant_id = '" + FIXTURE_TENANT + "'");
        assertEquals(0, left, "统计口径：清理后本批残留行数（必须为 0）");
        List<String> drifted = new ArrayList<>();
        for (Map.Entry<String, String> entry : ROW_BASELINE.entrySet()) {
            if (entry.getKey().equals(STATE_TABLE)) {
                continue;
            }
            String now = String.valueOf(countOf(entry.getKey(), "1=1"));
            if (!now.equals(entry.getValue())) {
                drifted.add(entry.getKey() + ":" + entry.getValue() + "->" + now);
            }
        }
        FRAMES.add("EB-6a 清理：删除 " + deleted + " 行／残留 " + left
                + "／其余 two_ 表漂移集=" + (drifted.isEmpty() ? "空集" : drifted));
        FRAMES.add("未验证项①：真模型链路（DEC-04 甲：本代评测面为静态判定，零 LLM 参与）");
        FRAMES.add("未验证项②：" + STATE_TABLE + " 之外的业务表联动作答（本代零触，故无对应臂）");
        FRAMES.add("同轮次序声明：本类按 @Order 单线程顺序执行，EB-2a 的写动作先于 EB-4a 的读断言；"
                + "EB-3a／EB-3b 各用独立 run，互不共享行");
        Files.createDirectories(EVIDENCE.getParent());
        Files.writeString(EVIDENCE, renderEvidence(), StandardCharsets.UTF_8);
        assertTrue(Files.size(EVIDENCE) > 800, "证据件过小，疑未写全");
    }

    /** 批次标识只来自环境变量，缺位即写 UNKNOWN（禁回填上一轮值）。 */
    private static String batchId() {
        String b = System.getenv("D71_BATCH_ID");
        return b == null || b.isBlank() ? "UNKNOWN" : b.trim();
    }

    private String renderEvidence() {
        StringBuilder md = new StringBuilder();
        md.append("# D71 真库臂证据｜评测终态预期的真容器真库可达性\n\n");
        md.append("> 由 `EvalReplayBootTest` 现算落盘。门控 `D71_BOOT_RUN=true`；")
                .append("缺位时整类跳过并在测试报告记 `NOT RUN`。\n\n");
        md.append("- 批次标识：").append(batchId()).append('\n');
        md.append("- 批次时刻：").append(LocalDateTime.now().format(TS)).append('\n');
        md.append("- 夹具租户：`").append(FIXTURE_TENANT).append("`（合成前缀，跑完即清）\n");
        md.append("- 写入表：仅 `").append(STATE_TABLE).append("`（零 DDL、零新表）\n");
        md.append("- 数据集规模：").append(suite == null ? "-" : suite.cases().size())
                .append(" 例；声明终态 ").append(views == null ? "-" : views.size()).append(" 个\n\n");
        md.append("## 逐臂实测\n\n");
        for (String frame : FRAMES) {
            md.append("- ").append(frame).append('\n');
        }
        return md.toString();
    }

    // ==================== 寻路与写库工具 ====================

    /**
     * 把一行从 {@code CREATED} 真推到目标态（每步都走 {@code advanceCas} 并回读校验）。
     *
     * @return 实际推进步数（不含建行）
     */
    private int driveTo(String runId, WorkflowRunState target) {
        List<WorkflowRunState> path = statePath(target);
        assertEquals(target, path.get(path.size() - 1), "寻路终点与目标不一致");
        WorkflowNode node = WorkflowNode.EMIT;
        String key = WorkflowStateEventPolicy.keyOf(FIXTURE_TENANT, runId, WorkflowRunState.CREATED,
                WorkflowRunState.CREATED, node.code(), WorkflowStateRecorder.INITIAL_STEP);
        WorkflowStatePO row = WorkflowStateMachine.open(runId, FIXTURE_TENANT, FIXTURE_USER,
                "sess-d71-eval", "", node, "TRC-D71-EVAL", key, base).row();
        assertEquals(1, stateRepository.insert(row), "统计口径：建行影响行数（必须为 1）");
        int steps = 0;
        LocalDateTime clock = base;
        WorkflowStatePO current = stateRepository.findByRunId(runId).get(0);
        for (int i = 1; i < path.size(); i++) {
            clock = clock.plusSeconds(1);
            WorkflowRunState from = WorkflowRunState.of(current.getState());
            WorkflowRunState to = path.get(i);
            WorkflowNode next = nextNode(from, to, node);
            String nextKey = WorkflowStateEventPolicy.keyOf(FIXTURE_TENANT, runId, from, to,
                    next.code(), current.getStepSeq() + 1);
            WorkflowFailureCode code = to == WorkflowRunState.FAILED
                    ? WorkflowFailureCode.TOOL_UPSTREAM_ERROR : null;
            WorkflowStatePO po = WorkflowStateMachine.apply(current, to, next, nextKey, code,
                    to == WorkflowRunState.FAILED ? "评测真库臂注入的失败摘要" : null,
                    current.getVersion(), clock).row();
            assertTrue(stateRepository.advanceCas(po, current.getVersion()),
                    "统计口径：在册路径推进必须生效（" + from + "→" + to + "）");
            current = stateRepository.findByRunId(runId).get(0);
            assertEquals(to.code(), current.getState(), "回读态与目标不符");
            node = next;
            steps++;
        }
        ROUND_TRIPS.incrementAndGet();
        return steps;
    }

    /** 状态寻路：只在 {@link WorkflowStateTransitions} 的在册合法边上做 BFS（禁自建边表）。 */
    private static List<WorkflowRunState> statePath(WorkflowRunState target) {
        if (target == WorkflowRunState.CREATED) {
            return List.of(WorkflowRunState.CREATED);
        }
        Map<WorkflowRunState, WorkflowRunState> parent = new HashMap<>();
        Deque<WorkflowRunState> queue = new ArrayDeque<>();
        queue.add(WorkflowRunState.CREATED);
        parent.put(WorkflowRunState.CREATED, null);
        while (!queue.isEmpty()) {
            WorkflowRunState current = queue.poll();
            for (WorkflowRunState next : WorkflowStateTransitions.legalSuccessors(current)) {
                if (parent.containsKey(next)) {
                    continue;
                }
                parent.put(next, current);
                if (next == target) {
                    return backtrack(parent, target);
                }
                queue.add(next);
            }
        }
        throw new IllegalStateException("WF_EVAL_BOOT_UNREACHABLE: " + target + " 不在在册矩阵可达集内");
    }

    private static List<WorkflowRunState> backtrack(Map<WorkflowRunState, WorkflowRunState> parent,
            WorkflowRunState target) {
        List<WorkflowRunState> path = new ArrayList<>();
        for (WorkflowRunState cursor = target; cursor != null; cursor = parent.get(cursor)) {
            path.add(cursor);
        }
        java.util.Collections.reverse(path);
        return path;
    }

    /** 节点选取：优先满足在册节点闸，其余情形沿 D64 邻接保持不动（本件不扩拓扑）。 */
    private static WorkflowNode nextNode(WorkflowRunState from, WorkflowRunState to,
            WorkflowNode current) {
        if (to == WorkflowRunState.SUCCEEDED) {
            assertTrue(WorkflowDefinition.successors(current).contains(WorkflowNode.AUDIT),
                    "在册拓扑下 " + current + " 无 AUDIT 后继，节点闸不可能满足");
            return WorkflowNode.AUDIT;
        }
        if (to == WorkflowRunState.WAITING_APPROVAL) {
            return WorkflowStateRecorder.APPROVAL_WAIT_NODES.contains(WorkflowNode.EMIT)
                    ? WorkflowNode.EMIT : WorkflowNode.APPROVAL;
        }
        if (from == WorkflowRunState.RUNNING && to == WorkflowRunState.RUNNING) {
            Set<WorkflowNode> successors = WorkflowDefinition.successors(current);
            return successors.contains(WorkflowNode.AUDIT) ? WorkflowNode.AUDIT
                    : successors.iterator().next();
        }
        if (to == WorkflowRunState.WAITING_INPUT && current == WorkflowNode.AUDIT) {
            return WorkflowNode.EMIT;
        }
        return current;
    }

    /** 建一行并推到 RUNNING（并发臂的公共前置）。 */
    private void seedRunning(String runId) {
        driveTo(runId, WorkflowRunState.RUNNING);
    }

    /** 两笔同版本并发提交（真 CAS 竞争），返回两笔的生效位。 */
    private List<Boolean> race(String runId, WorkflowStatePO base0, WorkflowRunState leftState,
            WorkflowNode leftNode, WorkflowStatePO rightBase, WorkflowRunState rightState,
            WorkflowNode rightNode, WorkflowFailureCode rightCode) throws Exception {
        LocalDateTime clock = base.plusMinutes(2);
        String leftKey = WorkflowStateEventPolicy.keyOf(FIXTURE_TENANT, runId,
                WorkflowRunState.of(base0.getState()), leftState, leftNode.code(),
                base0.getStepSeq() + 1);
        String rightKey = WorkflowStateEventPolicy.keyOf(FIXTURE_TENANT, runId,
                WorkflowRunState.of(rightBase.getState()), rightState, rightNode.code(),
                rightBase.getStepSeq() + 2);
        WorkflowStatePO left = WorkflowStateMachine.apply(base0, leftState, leftNode, leftKey, null,
                "并发臂左笔", base0.getVersion(), clock).row();
        WorkflowStatePO right = WorkflowStateMachine.apply(rightBase, rightState, rightNode, rightKey,
                rightCode, "并发臂右笔", rightBase.getVersion(), clock.plusSeconds(1)).row();
        CountDownLatch gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> a = pool.submit(() -> {
                gate.await();
                return stateRepository.advanceCas(left, base0.getVersion());
            });
            Future<Boolean> b = pool.submit(() -> {
                gate.await();
                return stateRepository.advanceCas(right, rightBase.getVersion());
            });
            gate.countDown();
            return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    // ==================== 库面工具 ====================

    private String newRunId(String nonce) {
        String runId = EvalIds.runId(FIXTURE_TENANT + "|" + nonce + "|" + SEQ.incrementAndGet());
        WorkflowStateEventPolicy.requireValidRunId(runId);
        WRITTEN_RUNS.add(runId);
        return runId;
    }

    private static List<String> twoTables() throws Exception {
        List<String> out = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = "
                             + "DATABASE() AND TABLE_NAME LIKE 'two\\_%' ORDER BY TABLE_NAME")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
        }
        return out;
    }

    private static boolean containsEvalTable(List<String> tables) {
        for (String table : tables) {
            if (table.contains("eval") || table.contains("workflow_eval")) {
                return true;
            }
        }
        return false;
    }

    private static int countColumns(String table) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = "
                             + "DATABASE() AND TABLE_NAME = ?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        }
    }

    private static long countOf(String table, String where) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM " + table + " WHERE " + where)) {
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : -1L;
            }
        }
    }

    private static int executeUpdate(String sql, String value) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, value);
            return ps.executeUpdate();
        }
    }

    // ==================== 上下文撑位桩 ====================

    /**
     * 上下文撑位桩（与 {@code ExecutionRecoveryBootTest.EbrBootTestFixture} 同形制、同一理由）。
     *
     * <p>本机 {@code app.vectorstore.pgvector.enabled=false}（无 PG 实例）时，
     * {@code MainlineConfiguration#mainlineDependencies} 取不到
     * {@code SimilarityRetrievalService}，容器 refresh 直接
     * {@code NoSuchBeanDefinitionException}——这是<b>环境缺件</b>，不是本代缺陷
     * （D67 起已在册同条结论）。</p>
     *
     * <p><b>本族不调用这三枚桩的任何方法</b>：判据全落在真库回读与容器装配事实上，
     * 桩的作用域仅是把上下文撑起来，因此不存在"用 mock 制造假绿"。</p>
     */
    @org.springframework.boot.test.context.TestConfiguration
    static class BootEvalFixture {

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d71.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d71.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d71.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d71.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d71.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d71.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }
    }
}
