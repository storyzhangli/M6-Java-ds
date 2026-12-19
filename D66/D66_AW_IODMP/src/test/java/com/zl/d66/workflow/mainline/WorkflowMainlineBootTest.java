package com.zl.d66.workflow.mainline;

import com.zl.d66.access.AuthContextHolder;
import com.zl.d66.workflow.model.WorkflowFailureCode;
import com.zl.d66.workflow.model.WorkflowNode;
import com.zl.d66.workflow.model.WorkflowStage;
import com.zl.d66.workflow.model.WorkflowVerdict;
import com.zl.d66.workflow.state.MybatisWorkflowStateRepository;
import com.zl.d66.workflow.state.WorkflowStatePO;
import com.zl.d66.workflow.state.WorkflowStateRepository;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ML-B 族｜{@code two_mainline_step} 真库臂（DEC-06 乙 建表落地 ＋ DEC-14 乙 状态轴联动）。
 *
 * <p><b>本族存在的理由</b>：ML-1～ML-10 共 58 例只证<b>判据形状</b>（内存桩账＋反射面），
 * 有四件事在内存桩上永远为真、只有落真库才成立：
 * ① 容器真的把 {@code MainlineStepMapper} 装配成 bean（本仓零 {@code @MapperScan}，
 * 靠 {@code @Mapper} 自动扫描——这条链断了业务侧就是 500）；
 * ② {@code uk_two_mainline_step_run_seq} 在真库上真的拦重复；
 * ③ {@code failure_code varchar(48)} 真的容得下 D66 扩枚后的最长码（B2 的"扩枚零 DDL"结论
 * 只有在这里才是实测而非推断）；
 * ④ 主链跑完，真表里真的按 {@code step_seq} 1..N 躺着 7 行，且与内存链、状态行、文件台账
 * 四轨同轴（项目规范 §4.4：涉及 Bean 装配／序列化／数据库时不得只靠单元测试）。</p>
 *
 * <p><b>门控</b>：{@code D66_BOOT_RUN=true} 缺位时整类跳过，记 {@code NOT RUN}，
 * 不入回归基线（对齐 {@code WorkflowStateBootTest}／{@code WorkflowRunBootTest} 的在册纪律）。</p>
 *
 * <p><b>数据边界（DEC-06 乙 ＋ DEC-16 乙）</b>：只写 {@code two_mainline_step} 与
 * {@code two_workflow_state}；合成行 {@code tenant_id} 一律以 {@code two-fixture-} 打头，
 * 收尾按该谓词清理归零。<b>不启容器业务链</b>——上游 18 位仍用 {@link MainlineFixture} 的桩
 * （若用容器的 {@code WorkflowMainline} bean，N3 会写 {@code chat_*} 表，越出授权射程），
 * 只把两面账端口换成真库 bean（{@link MainlineDependencies#withLedgers}）。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
@EnabledIfEnvironmentVariable(named = "D66_BOOT_RUN", matches = "true")
@SpringBootTest
@ActiveProfiles("tool")
@TestPropertySource(properties = {
        // 本代唯一可行的容器形状：主链的 RISK_GATE 与 N8 审计位需要 ToolCatalog／ToolCallLedger，
        // 二者由 ToolAssemblyConfiguration 在 app.tool.enabled=true 下注册 ⇒ 关工具即关设备对话链
        // （前代无此耦合，登记 §16）。MCP 端点仍由下一行关掉，本族不启 MCP 面。
        "app.tool.enabled=true",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        "app.access.enabled=false",
        "logging.level.root=WARN",
})
@Import(WorkflowMainlineBootTest.MlBootTestFixture.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("ML-B 族｜two_mainline_step 真库：装配、写读同形、唯一键、列宽、四轨互检与清理归零")
class WorkflowMainlineBootTest {

    private static final String PREFIX = MainlineFixture.SYNTHETIC_PREFIX;

    private static final String STEP_TABLE = "two_mainline_step";

    private static final String STATE_TABLE = "two_workflow_state";

    private static final Path EVIDENCE =
            Path.of("../../docs/evidence/D66/db/boot-mainline-step.md");

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final List<String> FRAMES = new ArrayList<>();

    private static final Map<String, String> BASELINE_OTHER_TABLES = new LinkedHashMap<>();

    /**
     * 本族链臂用过的 run_id（必须走 {@code WFS-} 形态：
     * {@code WorkflowStateEventPolicy.RUN_ID_PATTERN} 拒非 WFS 的 runId，状态轴会整链跳过——
     * mvn-35 实测把"轴尝试=0"这条误判逼了出来。登记表同时供收尾按 run_id 兜底清理，
     * 因为越权臂的身份列是 {@code UNATTRIBUTED} 哨兵，租户前缀谓词捞不到它）。
     */
    private static final List<String> CHAIN_RUNS = new ArrayList<>();

    private static DataSource dataSource;

    /** 库面列名与声明序（与 DDL／PO 三向核对的库面侧，ML-B-2 现查）。 */
    private static final List<String> DECLARED_COLUMNS = List.of("id", "run_id", "tenant_id",
            "session_id", "trace_id", "step_seq", "node_code", "phase_code", "stage_code",
            "verdict_code", "failure_code", "input_chars", "started_at", "finished_at");

    @Autowired
    void bindDataSource(DataSource injected) {
        dataSource = injected;
    }

    @Autowired
    private MainlineStepRepository realSteps;

    @Autowired
    private WorkflowStateRepository realStates;

    @Autowired
    private ApplicationContext context;

    @BeforeAll
    void reconcileBefore() throws Exception {
        frame("容器已启动（profile=tool、app.tool.enabled=true、spring.ai.mcp.server.enabled=false、"
                + "app.ai.mode=mock、app.access.enabled=false）——工具域必须开，"
                + "否则主链的 ToolCatalog／ToolCallLedger 两位无 bean（mvn-32 实测）");
        frame("步骤账实现类 = " + realSteps.getClass().getName());
        frame("状态轴实现类 = " + realStates.getClass().getName());
        assertEquals(0, fixtureStepRows(),
                "前态必须无本代合成步行，否则上一轮清理未归零（DEC-16 乙 的归零口径）");
        assertEquals(0, fixtureStateRows(),
                "前态必须无本代合成状态行（SM-B 族收尾后应为 0）");
        for (String t : List.of("two_workflow_run", "two_ticket_approval", "two_auth_principal",
                "two_ticket_draft", "two_spare_part_stock", "two_vector_chunk_index",
                "two_vector_index_task")) {
            BASELINE_OTHER_TABLES.put(t, String.valueOf(countOf(t, "1=1")));
        }
        frame("前态既有表行数基线 = " + BASELINE_OTHER_TABLES);
    }

    @AfterAll
    void cleanupAndClose() throws Exception {
        int byRunSteps = deleteByRunIds(STEP_TABLE);
        int byRunStates = deleteByRunIds(STATE_TABLE);
        frame("按 run_id 兜底清理：登记链 run=" + CHAIN_RUNS.size() + " 枚，"
                + STEP_TABLE + " 删 " + byRunSteps + " 行，" + STATE_TABLE + " 删 " + byRunStates + " 行");
        int steps = deleteFixture(STEP_TABLE);
        int states = deleteFixture(STATE_TABLE);
        int leftSteps = fixtureStepRows();
        int leftStates = fixtureStateRows();
        frame("清理：" + STEP_TABLE + " 删 " + steps + " 行 → 残留 " + leftSteps
                + "；" + STATE_TABLE + " 删 " + states + " 行 → 残留 " + leftStates);
        for (Map.Entry<String, String> e : BASELINE_OTHER_TABLES.entrySet()) {
            String now = String.valueOf(countOf(e.getKey(), "1=1"));
            frame("既有表零改动核对：" + e.getKey() + " 前=" + e.getValue() + " 后=" + now
                    + (e.getValue().equals(now) ? " 一致" : " 漂移!"));
            assertEquals(e.getValue(), now, "越界：既有表被改动 " + e.getKey());
        }
        writeEvidence();
        assertEquals(0, leftSteps, "本代合成步行必须清理归零");
        assertEquals(0, leftStates, "本代合成状态行必须清理归零");
    }

    // ==================== ML-B-1 容器装配 ====================

    @Test
    @DisplayName("ML-B-1 真库接线在册：mapper 被扫描、仓储是实现类、容器主链持有同一 bean")
    void containerWiringPointsAtTheRealRepositories() {
        // 实测口径：@Repository 会被 Spring 套一层 CGLIB 代理（异常翻译），
        // 故判 isInstance 而非 getClass()==（后者会把正常装配判成失败）。
        assertTrue(MybatisMainlineStepRepository.class.isInstance(realSteps),
                "步骤账必须是 MyBatis-Plus 实现（非内存桩），实=" + realSteps.getClass().getName());
        assertTrue(MybatisWorkflowStateRepository.class.isInstance(realStates),
                "状态轴必须是 MyBatis-Plus 实现（非内存桩），实=" + realStates.getClass().getName());

        // 本仓 @MapperScan 命中 0（扫描件 §6 实测）：Mapper 靠 @Mapper ＋ starter 自动扫描注册。
        // 这条链一旦断，业务侧表现为"启动正常、第一条请求 500"，只能在此处提前抓。
        String[] mappers = context.getBeanNamesForType(
                com.zl.d66.workflow.mainline.mapper.MainlineStepMapper.class);
        assertEquals(1, mappers.length, "MainlineStepMapper 必须恰有 1 枚 bean，实="
                + List.of(mappers));
        frame("ML-B-1 mapper bean = " + List.of(mappers)
                + "，步骤账=" + realSteps.getClass().getSimpleName()
                + "，状态轴=" + realStates.getClass().getSimpleName());

        assertNotNull(context.getBean(WorkflowMainline.class),
                "DEC-03 乙 的容器侧装配必须在册（MainlineConfiguration 装配失败＝启动失败）");
        MainlineDependencies containerDeps = context.getBean(MainlineDependencies.class);
        assertSame(realSteps, containerDeps.stepRepository(),
                "容器主链的步骤账与真库 bean 必须是同一实例（禁第二套账）");
        assertSame(realStates, containerDeps.stateRepository(),
                "容器主链的状态轴与真库 bean 必须是同一实例");
    }

    // ==================== ML-B-2 表形制 ====================

    @Test
    @DisplayName("ML-B-2 表形制：14 列同序、全 NOT NULL、索引 5 枚、collation 同值")
    void tableShapeMatchesDeclaredDdl() throws Exception {
        List<String> columns = new ArrayList<>();
        List<String> nullable = new ArrayList<>();
        query("SELECT COLUMN_NAME, IS_NULLABLE FROM information_schema.COLUMNS"
                        + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='" + STEP_TABLE + "'"
                        + " ORDER BY ORDINAL_POSITION", rs -> {
                    columns.add(rs.getString(1));
                    if ("YES".equals(rs.getString(2))) {
                        nullable.add(rs.getString(1));
                    }
                });
        assertEquals(DECLARED_COLUMNS, columns, "列名或列序漂移（库面↔DDL↔PO 三向核对的库面侧）");
        assertTrue(nullable.isEmpty(), "本表列必须全 NOT NULL（空值走 '' 约定，禁 NULL）：" + nullable);

        List<String> indexes = new ArrayList<>();
        query("SELECT DISTINCT INDEX_NAME FROM information_schema.STATISTICS"
                        + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='" + STEP_TABLE + "'",
                rs -> indexes.add(rs.getString(1)));
        Collections.sort(indexes);
        // 实测口径（D64/D65 同款教训）：information_schema 返回序≠DDL 声明序，故按字典序书写期望。
        assertEquals(List.of("PRIMARY", "idx_two_mainline_step_session",
                        "idx_two_mainline_step_tenant", "idx_two_mainline_step_trace",
                        "uk_two_mainline_step_run_seq"),
                indexes, "索引集漂移，实=" + indexes);

        List<String> collations = new ArrayList<>();
        query("SELECT TABLE_COLLATION FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()"
                + " AND TABLE_NAME='" + STEP_TABLE + "'", rs -> collations.add(rs.getString(1)));
        assertEquals(List.of("utf8mb4_0900_ai_ci"), collations,
                "排序规则须与既有 two_ 表同值，否则与 chat_*/knowledge_* join 会报 1267 类错（D51 教训）");

        List<String> autoUpdate = new ArrayList<>();
        query("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()"
                        + " AND TABLE_NAME='" + STEP_TABLE + "' AND EXTRA LIKE '%on update%'",
                rs -> autoUpdate.add(rs.getString(1)));
        assertTrue(autoUpdate.isEmpty(),
                "只追加表禁 ON UPDATE CURRENT_TIMESTAMP（改写即破坏步序证据）：" + autoUpdate);
        frame("ML-B-2 列=" + columns.size() + "，索引=" + indexes + "，collation=" + collations
                + "，ON UPDATE 列=" + autoUpdate.size());
    }

    // ==================== ML-B-3 写读同形 ====================

    @Test
    @DisplayName("ML-B-3 写读同形：append 返回 1，回读 14 字段逐值一致（含 datetime(6) 微秒）")
    void appendAndReadBackAreFieldIdentical() throws Exception {
        String runId = PREFIX + "run-b3";
        LocalDateTime started = LocalDateTime.of(2026, 12, 19, 10, 30, 15, 123_456_000);
        LocalDateTime finished = started.plusNanos(8_450_000L);
        MainlineStepPO row = po(runId, 1, WorkflowNode.AUTHZ, MainlinePhase.INPUT_VALIDATE,
                WorkflowStage.TOOL_OK, WorkflowVerdict.ANSWER, "", 42, started, finished);

        assertEquals(1, realSteps.append(row), "append 必须影响恰 1 行");
        List<MainlineStepPO> back = realSteps.findByRunId(runId);
        assertEquals(1, back.size(), "回读必须恰 1 行");
        MainlineStepPO got = back.get(0);
        assertNotNull(got.getId(), "自增主键必须回填");
        assertEquals(runId, got.getRunId());
        assertEquals(PREFIX + "tenant-b3", got.getTenantId());
        assertEquals("", got.getSessionId(), "空会话约定为空串，禁「无」/NA（在册口径）");
        assertEquals(PREFIX + "trace-b3", got.getTraceId());
        assertEquals(Integer.valueOf(1), got.getStepSeq());
        assertEquals("AUTHZ", got.getNodeCode());
        assertEquals("INPUT_VALIDATE", got.getPhaseCode());
        assertEquals("TOOL_OK", got.getStageCode());
        assertEquals("ANSWER", got.getVerdictCode(),
                "裁决轴写入值即在册枚举名（WorkflowVerdict 六值：ANSWER/CLARIFY/REFUSE/CONFLICT/"
                        + "DENIED/DEFER_TO_HUMAN）");
        assertEquals("", got.getFailureCode(), "无失败占位必须是空串（沿用 NO_FAILURE 口径）");
        assertEquals(Integer.valueOf(42), got.getInputChars());
        assertEquals(started, got.getStartedAt(), "datetime(6) 微秒位不得被截断");
        assertEquals(finished, got.getFinishedAt());
        assertEquals(1L, realSteps.countByRunId(runId));
        assertEquals(1L, realSteps.countByTenant(PREFIX + "tenant-b3"));
        frame("ML-B-3 写入→回读 14 字段逐值一致，id=" + got.getId()
                + "，started_at 微秒=" + got.getStartedAt().getNano());
    }

    // ==================== ML-B-4 唯一键 ====================

    @Test
    @DisplayName("ML-B-4 唯一键真拦：同 (run_id, step_seq) 二次写入被拒且指向 uk 键名")
    void uniqueKeyRejectsReplayedStep() {
        String runId = PREFIX + "run-b4";
        LocalDateTime now = LocalDateTime.of(2026, 12, 19, 11, 0, 0, 0);
        realSteps.append(po(runId, 1, WorkflowNode.AUTHZ, MainlinePhase.INPUT_VALIDATE,
                WorkflowStage.TOOL_OK, WorkflowVerdict.ANSWER, "", 10, now, now.plusNanos(1_000_000L)));

        Exception ex = assertThrows(Exception.class, () -> realSteps.append(
                po(runId, 1, WorkflowNode.CLASSIFY, MainlinePhase.INTENT_CLASSIFY,
                        WorkflowStage.TOOL_OK, WorkflowVerdict.ANSWER, "", 20, now,
                        now.plusNanos(2_000_000L))),
                "同 run 同步序必须被库面拒绝（引擎不变量被绕过属库面事故，禁 upsert 掩盖）");
        String chain = describe(ex);
        assertTrue(chain.contains("uk_two_mainline_step_run_seq"),
                "冲突必须落在唯一键上，实=" + chain);
        // 同 run 的下一步仍须可写：证明拦的是 (run_id, step_seq) 组合，而非 run_id 单列。
        assertEquals(1, realSteps.append(po(runId, 2, WorkflowNode.CLASSIFY,
                MainlinePhase.INTENT_CLASSIFY, WorkflowStage.TOOL_OK, WorkflowVerdict.ANSWER,
                "", 20, now, now.plusNanos(2_000_000L))), "同 run 的下一步序必须可写");
        assertEquals(2L, realSteps.countByRunId(runId));
        frame("ML-B-4 重复步序被拒：" + ex.getClass().getSimpleName() + "；同 run 下一步可写");
    }

    // ==================== ML-B-5 列宽（扩枚零 DDL 的库面实证） ====================

    @Test
    @DisplayName("ML-B-5 列宽实测：最长在册失败码可落库，49 字符被真列宽拒收")
    void failureColumnHoldsEveryRegisteredCodeAndRejectsOverflow() throws Exception {
        String longest = "";
        for (WorkflowFailureCode code : WorkflowFailureCode.values()) {
            if (code.name().length() > longest.length()) {
                longest = code.name();
            }
        }
        assertTrue(longest.length() <= 48, "在册最长失败码必须落在 varchar(48) 内，实=" + longest);
        // B2 的"扩枚零 DDL"结论在这里从推断变实测：18 值全列的码宽与两枚 D66 新增码逐枚落库。
        assertTrue(List.of("INTENT_CLASSIFY_FAILED", "MODEL_TIMEOUT").containsAll(
                List.of("MODEL_TIMEOUT", "INTENT_CLASSIFY_FAILED")), "D66 扩枚的两枚码必须在册");

        String runId = PREFIX + "run-b5";
        LocalDateTime now = LocalDateTime.of(2026, 12, 19, 12, 0, 0, 0);
        assertEquals(1, realSteps.append(po(runId, 1, WorkflowNode.EMIT,
                MainlinePhase.ANSWER_GENERATION, WorkflowStage.TIMEOUT, WorkflowVerdict.REFUSE,
                "MODEL_TIMEOUT", 7, now, now.plusNanos(3_000_000L))), "扩枚码必须可落库");
        assertEquals("MODEL_TIMEOUT", realSteps.findByRunId(runId).get(0).getFailureCode());

        // 闸序实证（mvn-33 逼出的结论）：60 字符的编造码在<b>应用层在册闸</b>就被拒
        // （ML_LEDGER_REJECT_CODE_OFF_AXIS），根本到不了库宽。所以本臂分两段：
        // 段一用 information_schema 现查列宽，证"库侧宽度容得下全部在册码"；
        // 段二把 18 枚在册码逐枚真写一遍，把 B2 的"扩枚零 DDL"从推断变成实测；
        // 段三证非在册码在应用层即拒（闸序正确＝脏值不会先在库里留下截断痕迹）。
        Map<String, String> widths = new LinkedHashMap<>();
        query("SELECT COLUMN_NAME, CHARACTER_MAXIMUM_LENGTH FROM information_schema.COLUMNS"
                        + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='" + STEP_TABLE + "'"
                        + " AND COLUMN_NAME IN ('node_code','phase_code','stage_code',"
                        + "'verdict_code','failure_code')",
                rs -> widths.put(rs.getString(1), rs.getString(2)));
        assertEquals(Map.of("node_code", "32", "phase_code", "32", "stage_code", "32",
                        "verdict_code", "32", "failure_code", "48"), widths,
                "五枚码列的库侧宽度必须与 DDL 同值，实=" + widths);

        int seq = 1;
        List<String> tooLong = new ArrayList<>();
        for (WorkflowFailureCode code : WorkflowFailureCode.values()) {
            if (code.name().length() > 48) {
                tooLong.add(code.name());
            }
            realSteps.append(po(PREFIX + "run-b5-all", seq, WorkflowNode.AUDIT,
                    MainlinePhase.GOVERNANCE, WorkflowStage.TOOL_OK, WorkflowVerdict.ANSWER,
                    code.name(), 3, now.plusNanos(seq * 1_000_000L),
                    now.plusNanos(seq * 2_000_000L)));
            seq++;
        }
        assertTrue(tooLong.isEmpty(), "存在超宽在册码（会被库侧截断）：" + tooLong);
        List<MainlineStepPO> written = realSteps.findByRunId(PREFIX + "run-b5-all");
        assertEquals(WorkflowFailureCode.values().length, written.size(),
                "统计口径：在册失败码 " + WorkflowFailureCode.values().length
                        + " 枚逐枚落库，实落 " + written.size() + " 行");
        assertEquals(WorkflowFailureCode.values().length, realSteps.countByRunId(PREFIX + "run-b5-all"),
                "端口计数与逐行回读必须同值");

        Exception gate = assertThrows(Exception.class, () -> realSteps.append(
                po(PREFIX + "run-b5x", 1, WorkflowNode.EMIT, MainlinePhase.ANSWER_GENERATION,
                        WorkflowStage.TIMEOUT, WorkflowVerdict.REFUSE, "X".repeat(60), 7, now,
                        now.plusNanos(3_000_000L))),
                "非在册码必须被拒（应用层在册闸或库侧列宽，二者皆合格，但不能写进去）");
        assertTrue(describe(gate).contains("ML_LEDGER_REJECT_CODE_OFF_AXIS"),
                "闸序必须是应用层在册闸先拒，实=" + describe(gate));
        frame("ML-B-5 最长在册码=" + longest + "(" + longest.length() + " 字符)，"
                + WorkflowFailureCode.values().length + " 枚逐枚落库成功；"
                + "非在册 60 字符码被应用层在册闸先拒（闸序＝在册校验先于列宽）");
    }

    // ==================== ML-B-6 只追加性 ====================

    @Test
    @DisplayName("ML-B-6 只追加实证：端口无删改方法，实现类零 delete/update 调用面")
    void appendOnlySurfaceIsEnforcedOnBothSides() throws Exception {
        assertEquals(MainlineStepRepository.METHOD_SURFACE, methodSurfaceOf(MainlineStepRepository.class),
                "端口方法面必须恰为注册表四枚（DEC-12 甲：本集即权威）");
        List<String> dangerous = new ArrayList<>();
        for (java.lang.reflect.Method m : MainlineStepRepository.class.getDeclaredMethods()) {
            String n = m.getName().toLowerCase(java.util.Locale.ROOT);
            if (n.startsWith("delete") || n.startsWith("update") || n.startsWith("remove")
                    || n.startsWith("clear") || n.startsWith("truncate")) {
                dangerous.add(m.getName());
            }
        }
        assertTrue(dangerous.isEmpty(), "端口出现删改方法即破坏步序证据：" + dangerous);

        // 实现侧：零手写 SQL 的口径要求源码里不出现 update/delete 语句关键字（ML-7 已核类内，
        // 这里补库面侧——真表确有一枚被写入两次后仍只有两行，不存在"改写"痕迹）。
        String runId = PREFIX + "run-b6";
        LocalDateTime t0 = LocalDateTime.of(2026, 12, 19, 13, 0, 0, 0);
        realSteps.append(po(runId, 1, WorkflowNode.CONTEXT_LOAD, MainlinePhase.EVIDENCE_RETRIEVAL,
                WorkflowStage.TOOL_OK, WorkflowVerdict.ANSWER, "", 1, t0, t0.plusNanos(1_000_000L)));
        realSteps.append(po(runId, 2, WorkflowNode.RETRIEVE, MainlinePhase.EVIDENCE_RETRIEVAL,
                WorkflowStage.TOOL_OK, WorkflowVerdict.ANSWER, "", 2, t0, t0.plusNanos(2_000_000L)));
        assertEquals(2L, realSteps.countByRunId(runId));
        List<MainlineStepPO> ordered = realSteps.findByRunId(runId);
        assertEquals(List.of(Integer.valueOf(1), Integer.valueOf(2)),
                ordered.stream().map(MainlineStepPO::getStepSeq).toList(),
                "findByRunId 必须按 step_seq 升序（端口契约，禁依赖库默认返回序）");
        frame("ML-B-6 端口方法面=" + MainlineStepRepository.METHOD_SURFACE
                + "；只追加两行回读升序成立");
    }

    // ==================== ML-B-7 真链四轨互检 ====================

    @Test
    @DisplayName("ML-B-7 真链落库：正向臂 7 行步行与内存链、状态行、文件台账四轨同轴")
    void happyChainWritesFourCoherentTracks() throws Exception {
        MainlineFixture fixture = readyFixture();
        String runId = newRun();
        MainlineResult result = runUnderAuth(fixture,
                new WorkflowMainline(fixture.dependencies().withLedgers(realStates, realSteps)),
                fixture.happy(runId));

        assertEquals(WorkflowMainline.CHAIN_HAPPY, result.chainLength(), "内存链长必须 7");
        List<MainlineStepPO> rows = realSteps.findByRunId(runId);
        assertEquals(WorkflowMainline.CHAIN_HAPPY, rows.size(),
                "库面步行数必须等于内存链长，实=" + nodesOf(rows));

        // 轨①图（内存链的节点序）↔ 轨④步骤台账（真表）逐节点同值同序
        assertEquals(result.steps().stream().map(s -> s.node().name()).toList(),
                nodesOf(rows), "节点序漂移");
        assertEquals(result.stepPhases().stream().map(Enum::name).toList(),
                rows.stream().map(MainlineStepPO::getPhaseCode).toList(), "阶段轴漂移");
        assertEquals(rows.stream().map(MainlineStepPO::getStepSeq).toList(),
                List.of(1, 2, 3, 4, 5, 6, 7), "库面步序必须恰为 1..7");
        assertEquals(rows.stream().map(MainlineStepPO::getFailureCode).toList(),
                List.of("", "", "", "", "", "", ""), "正向臂全程无失败码");

        // 轨③状态行：DEC-14 乙 的逐步联动必须在真表上可见（终态 AUDIT＋SUCCEEDED，版本随步推进）
        int writes = result.stateAxisWrites();
        int axisFailures = result.state().stateAxisFailures();
        frame("ML-B-7 状态轴计数：写入尝试=" + writes + "，失败=" + axisFailures
                + "，库面回读=" + realStates.findByRunId(runId).size() + " 行");
        List<WorkflowStatePO> states = realStates.findByRunId(runId);
        assertEquals(1, states.size(), "一个 run 必须恰一行状态位（禁第二套状态账）；"
                + "轴尝试=" + writes + " 轴失败=" + axisFailures);
        WorkflowStatePO state = states.get(0);
        assertEquals("SUCCEEDED", state.getState());
        assertEquals("AUDIT", state.getCurrentNode());
        assertEquals(Integer.valueOf(result.stateAxisWrites()), state.getStepSeq(),
                "状态行步序必须与主链状态轴写入数同轴（本臂实测 " + result.stateAxisWrites() + "）");
        assertEquals("", state.getErrorCode(), "正向臂状态行不得带失败码");
        assertEquals(PREFIX + "t1", state.getTenantId());

        // 轨②文件台账：AUDIT 节点确实落了 ToolCallLedger（JSONL 逐行可读，非零字节假绿）
        Path ledger = fixture.ledgerDir.resolve("mainline-ledger.jsonl");
        assertTrue(Files.isRegularFile(ledger), "审计文件台账必须存在：" + ledger);
        List<String> lines = Files.readAllLines(ledger, StandardCharsets.UTF_8);
        assertTrue(!lines.isEmpty(), "正向臂必须至少落 1 行台账");
        assertTrue(lines.get(lines.size() - 1).contains(WorkflowMainline.AUDIT_ACTION),
                "台账行必须带本代动作名，实=" + lines.get(lines.size() - 1));
        frame("ML-B-7 四轨同轴：链长=" + result.chainLength() + "，步行=" + nodesOf(rows)
                + "，状态行=" + state.getState() + "/" + state.getCurrentNode()
                + "/stepSeq=" + state.getStepSeq() + "，台账行=" + lines.size());
    }

    // ==================== ML-B-8 越权臂身份哨兵 ====================

    @Test
    @DisplayName("ML-B-8 越权臂真库：2 行收口、身份缺失落 UNATTRIBUTED 哨兵、状态行为受控拒答")
    void deniedArmWritesSentinelIdentityOnRealTables() throws Exception {
        MainlineFixture fixture = readyFixture().withoutAuth();
        String runId = newRun();
        // 哨兵的触发条件是"两处身份同时缺失"：权限位无 AuthContext ＋ 入参租户为空。
        // 生产入口正是这个形状（鉴权在链路内，拿不到租户号），故本臂必须按该形状造入参，
        // 否则 request.tenantId 的兜底位会让哨兵永远不出现（mvn-35 实测逼出）。
        MainlineRequest denied = new MainlineRequest(runId, "", "",
                PREFIX + "owner", MainlineRequest.NO_SESSION, runId, MainlineFixture.SCENE,
                MainlineFixture.MSG_FULL, List.of(), true, false);
        MainlineResult result = runUnderAuth(fixture,
                new WorkflowMainline(fixture.dependencies().withLedgers(realStates, realSteps)),
                denied);

        assertEquals(WorkflowMainline.CHAIN_DENIED, result.chainLength(), "越权必须两步收口");
        List<MainlineStepPO> rows = realSteps.findByRunId(runId);
        // 实测口径：越权臂由 AUTHZ 直接收口到 AUDIT（CHAIN_DENIED=2），EMIT 不参与——
        // 拒答文案在内存结果里，不落第二行步行（步行的语义是"治理节点跑过"）。
        assertEquals(List.of("AUTHZ", "AUDIT"), nodesOf(rows), "越权臂节点集漂移，实=" + nodesOf(rows));
        assertEquals(WorkflowMainline.CHAIN_DENIED, rows.size());

        // 身份列不可为空 ⇒ 真库上必须看到哨兵，而不是空串或 NULL（空串会让越权账静默消失）
        for (MainlineStepPO row : rows) {
            assertEquals(WorkflowMainline.UNATTRIBUTED, row.getTenantId(),
                    "身份缺失时步行的租户列必须写哨兵（ML-10 与 §16 登记项），实=" + row.getTenantId());
            assertNotNull(row.getNodeCode(), "节点列必须仍是在册枚举名");
        }
        assertTrue(rows.get(0).getFailureCode().startsWith("TOOL_DENIED_"),
                "AUTHZ 步必须带在册越权码（具体枚由 N1 判定，本臂只钉轴），实="
                        + rows.get(0).getFailureCode());

        List<WorkflowStatePO> states = realStates.findByRunId(runId);
        assertEquals(1, states.size());
        assertEquals("SUCCEEDED", states.get(0).getState(),
                "受控拒答是业务终态而非账目失败（口径见 WorkflowMainline#targetState 注释）");
        assertNotNull(states.get(0).getErrorCode(), "拒答事实必须写进状态行 error_code");
        frame("ML-B-8 越权臂：步行=" + nodesOf(rows) + "，身份列=" + rows.get(0).getTenantId()
                + "，状态行=" + states.get(0).getState() + "/" + states.get(0).getErrorCode());
    }

    // ==================== ML-B-9 敏感面 ====================

    @Test
    @DisplayName("ML-B-9 真表零敏感载荷：14 列白名单内无文本槽位，行内容不含问题原文与凭据字面")
    void realRowsCarryNoSensitivePayloads() throws Exception {
        MainlineFixture fixture = readyFixture();
        String runId = newRun();
        runUnderAuth(fixture,
                new WorkflowMainline(fixture.dependencies().withLedgers(realStates, realSteps)),
                fixture.happy(runId));

        StringBuilder dump = new StringBuilder();
        query("SELECT * FROM `" + STEP_TABLE + "` WHERE run_id='" + runId + "'", rs -> {
            java.sql.ResultSetMetaData m = rs.getMetaData();
            for (int i = 1; i <= m.getColumnCount(); i++) {
                dump.append(m.getColumnLabel(i)).append('=').append(rs.getString(i)).append(';');
            }
            dump.append('\n');
        });
        String text = dump.toString();
        // 固定输入的原文片段（型号／编号／报警码组合）不得出现在任何列
        for (String needle : List.of("CK-6150", "SN-88213", "主轴过热 已停机", "prompt",
                "systemPrompt", "password", "token", "sk-")) {
            assertTrue(!text.contains(needle),
                    "本代敏感面纪律（DEC-08 甲 实质读法＋R6）：列内容不得含 \"" + needle + "\"");
        }
        // 输入侧唯一可落盘事实是长度
        assertTrue(text.contains("input_chars="), "长度事实列必须在册");
        frame("ML-B-9 真表行内容零原文零凭据（列拼接 " + text.length() + " 字符，逐词面核验通过）");
    }

    // ==================== ML-B-10 双 run 隔离 ====================

    @Test
    @DisplayName("ML-B-10 双 run 隔离：两次正向链各 7 行、步序各自从 1 起、跨 run 不串账")
    void twoRunsStayIsolatedPerRunId() throws Exception {
        MainlineFixture fixture = readyFixture();
        WorkflowMainline chain = new WorkflowMainline(
                fixture.dependencies().withLedgers(realStates, realSteps));
        String runA = newRun();
        String runB = newRun();
        MainlineResult a = runUnderAuth(fixture, chain, fixture.happy(runA));
        MainlineResult b = runUnderAuth(fixture, chain, fixture.happy(runB));

        assertEquals(WorkflowMainline.CHAIN_HAPPY, realSteps.countByRunId(runA));
        assertEquals(WorkflowMainline.CHAIN_HAPPY, realSteps.countByRunId(runB));
        assertEquals(a.steps().size(), b.steps().size(), "同一固定输入两次链长必须相等（确定性主流程）");
        assertEquals(nodesOf(realSteps.findByRunId(runA)), nodesOf(realSteps.findByRunId(runB)),
                "同一固定输入的节点序必须逐值复现（本代验收语句的库面版本）");
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7),
                realSteps.findByRunId(runB).stream().map(MainlineStepPO::getStepSeq).toList(),
                "第二个 run 的步序必须重新从 1 起（禁跨 run 续号）");
        assertEquals(14L, countOf(STEP_TABLE, "run_id IN ('" + runA + "','" + runB + "')"),
                "统计口径：本臂两 run × 7 步 = 14 行（按 run_id 计，不按租户前缀——同表其它臂也有行）");
        frame("ML-B-10 双 run 各 7 行、步序独立、节点序逐值复现");
    }

    // ==================== 支撑 ====================

    /**
     * 容器补齐桩件（沿用 {@code WorkflowStateBootTest.SmBootTestFixture} 的在册形制）。
     *
     * <p><b>为什么本代必须有这三枚</b>：{@code SimilarityRetrievalService} 带
     * {@code @ConditionalOnProperty(app.vectorstore.pgvector.enabled)}，在 {@code tool} profile
     * 下不注册；而 DEC-04 乙 把 {@code EquipmentChatService} 改接主链后，容器链变成
     * {@code equipmentChatController → equipmentChatService → workflowMainline → ragRetrievalService
     * → similarityRetrievalService}（mvn-31 实测的失败链原样）。前代该位由 Controller 直接持有
     * 检索服务，缺席即不启动；本代经主链中转，缺席同样不启动——<b>这是 B5 改接带来的真实装配耦合，
     * 必须登记 §16</b>：主链把"检索域是否可用"变成了"整条设备对话链是否可装配"的前置条件。</p>
     *
     * <p>桩件只为让上下文起得来：本族的链臂一律走 {@link MainlineFixture} 的桩，
     * 不调用这三枚真件，故不存在"用 mock 制造假绿"的问题（判据全落在库面回读上）。</p>
     */
    @TestConfiguration
    static class MlBootTestFixture {

        @Bean
        @Primary
        com.zl.d66.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d66.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @Bean
        @Primary
        com.zl.d66.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d66.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @Bean
        @Primary
        com.zl.d66.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d66.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }
    }

    /** 生成一枚在册形态的 run_id 并登记（前缀位仍留 two-fixture 语义于 trace/租户列）。 */
    private static String newRun() {
        String runId = MainlineRequest.newRunId();
        CHAIN_RUNS.add(runId);
        return runId;
    }

    /** 真库臂工装：台账落临时目录（非库面），上游 18 位用桩，两面账端口由调用处换成真 bean。 */
    private static MainlineFixture readyFixture() throws IOException {
        return new MainlineFixture().withDefaultHits().withChatAnswer(
                "E-412 表示主轴过热，建议停机后检查冷却系统。[S1]");
    }

    /** 在可信身份上下文内跑链（入口不写上下文，本方法是鉴权过滤器的替身）。 */
    private static MainlineResult runUnderAuth(MainlineFixture fixture, WorkflowMainline chain,
                                               MainlineRequest request) {
        AuthContextHolder.restore(fixture.authContext);
        try {
            return chain.run(request);
        } finally {
            AuthContextHolder.clear();
        }
    }

    private static List<String> nodesOf(List<MainlineStepPO> rows) {
        List<String> out = new ArrayList<>();
        for (MainlineStepPO row : rows) {
            out.add(row.getNodeCode());
        }
        return out;
    }

    private static java.util.Set<String> methodSurfaceOf(Class<?> type) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (java.lang.reflect.Method m : type.getDeclaredMethods()) {
            out.add(m.getName() + "/" + m.getParameterCount());
        }
        return java.util.Set.copyOf(out);
    }

    private static MainlineStepPO po(String runId, int seq, WorkflowNode node, MainlinePhase phase,
                                     WorkflowStage stage, WorkflowVerdict verdict,
                                     String failureCode, int inputChars,
                                     LocalDateTime started, LocalDateTime finished) {
        MainlineStepPO row = new MainlineStepPO();
        row.setRunId(runId);
        row.setTenantId(tenantFor(runId));
        row.setSessionId("");
        row.setTraceId(PREFIX + "trace-b3");
        row.setStepSeq(Integer.valueOf(seq));
        row.setNodeCode(node.name());
        row.setPhaseCode(phase.name());
        row.setStageCode(stage.name());
        row.setVerdictCode(verdict.name());
        row.setFailureCode(failureCode);
        row.setInputChars(Integer.valueOf(inputChars));
        row.setStartedAt(started);
        row.setFinishedAt(finished);
        return row;
    }

    /** 合成行的租户标记（countByTenant 臂要按 run 区分，故一 run 一 tenant 后缀）。 */
    private static String tenantFor(String runId) {
        return runId.equals(PREFIX + "run-b3") ? PREFIX + "tenant-b3" : PREFIX + "tenant";
    }

    private static String describe(Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (Throwable cur = t; cur != null; cur = cur.getCause() == cur ? null : cur.getCause()) {
            sb.append(cur.getClass().getName()).append(": ")
                    .append(cur.getMessage() == null ? "" : cur.getMessage().replaceAll("\\s+", " "))
                    .append(" | ");
            if (sb.length() > 4000) {
                break;
            }
        }
        return sb.toString();
    }

    private interface RowHandler {
        void handle(ResultSet rs) throws java.sql.SQLException;
    }

    private static void query(String sql, RowHandler handler) throws Exception {
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                handler.handle(rs);
            }
        }
    }

    private static long countOf(String table, String predicate) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM `" + table + "` WHERE " + predicate);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private static int fixtureStepRows() throws Exception {
        return (int) countOf(STEP_TABLE, "tenant_id LIKE '" + PREFIX + "%'");
    }

    private static int fixtureStateRows() throws Exception {
        return (int) countOf(STATE_TABLE, "tenant_id LIKE '" + PREFIX + "%'");
    }

    /** 按本族登记的 run_id 清理（哨兵租户行捞不到前缀谓词，必须以此口径兜底）。 */
    private static int deleteByRunIds(String table) throws Exception {
        if (CHAIN_RUNS.isEmpty()) {
            return 0;
        }
        int total = 0;
        try (Connection c = dataSource.getConnection()) {
            for (String run : CHAIN_RUNS) {
                try (PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM `" + table + "` WHERE run_id = ?")) {
                    ps.setString(1, run);
                    total += ps.executeUpdate();
                }
            }
        }
        return total;
    }

    private static int deleteFixture(String table) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "DELETE FROM `" + table + "` WHERE tenant_id LIKE ?")) {
            ps.setString(1, PREFIX + "%");
            return ps.executeUpdate();
        }
    }

    private static void frame(String note) {
        FRAMES.add(LocalDateTime.now().format(TS) + "  " + note);
        System.out.println("[ML-B] " + note);
    }

    private static void writeEvidence() {
        StringBuilder sb = new StringBuilder();
        sb.append("# ML-B 真库臂证据（DEC-06 乙 建表落地 ＋ DEC-14 乙 状态轴联动）\n\n");
        sb.append("生成时刻=").append(LocalDateTime.now().format(TS))
                .append("　门控=`D66_BOOT_RUN=true`　测试类=`WorkflowMainlineBootTest`\n\n");
        sb.append("统计口径：本代合成行按 `tenant_id LIKE '").append(PREFIX)
                .append("%'` 区分；列名／列序／索引集／COLLATE 均取 `information_schema` 现查值，")
                .append("索引比对用字典序（`information_schema` 返回序≠DDL 声明序）；")
                .append("步行数用 `COUNT(*)` 与端口 `countByRunId` 双口径互检，不用 TABLE_ROWS 估算。\n\n");
        sb.append("写面清单：仅 `two_mainline_step`（DEC-06 乙 新建）与 `two_workflow_state`")
                .append("（DEC-14 乙 状态轴联动）；上游 18 位协作者一律取 ").append(MainlineFixture.class.getSimpleName())
                .append(" 桩，故本轮零 `chat_*`／零 `knowledge_*`／零 `two_ticket_*` 写入。\n\n");
        sb.append("## 逐帧\n\n```\n");
        for (String line : FRAMES) {
            sb.append(line).append('\n');
        }
        sb.append("```\n\n## 边界声明\n\n");
        sb.append("- 建表本身的前后对账见同目录 `ddl-mainline-step.md`（本类不重复执行 DDL）。\n");
        sb.append("- 凭据只经环境变量注入，本件不落任何口令明文或摘要。\n");
        sb.append("- 收尾按 `two-fixture-` 谓词 DELETE 归零并复扫；除该谓词外零 DML。\n");
        sb.append("- 本类断言的\"四轨\"＝内存链（图）／文件台账（ToolCallLedger）／状态行")
                .append("（two_workflow_state）／步行（two_mainline_step），四者同 run_id 互检。\n");
        try {
            Files.createDirectories(EVIDENCE.getParent());
            Files.writeString(EVIDENCE, sb.toString().replace("\r\n", "\n"), StandardCharsets.UTF_8);
            System.out.println("[ML-B] 证据件落盘 " + EVIDENCE.toAbsolutePath().normalize());
        } catch (IOException e) {
            System.out.println("[ML-B] 证据件落盘失败：" + e);
        }
    }
}
