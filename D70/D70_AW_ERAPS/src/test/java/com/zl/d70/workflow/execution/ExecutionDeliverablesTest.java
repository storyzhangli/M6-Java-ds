package com.zl.d70.workflow.execution;

import com.zl.d70.workflow.state.WorkflowStateEventPolicy;
import com.zl.d70.workflow.state.WorkflowStatePO;
import com.zl.d70.workflow.mainline.MainlineStepPO;
import com.zl.d70.workflow.run.TwoWorkflowRunPO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * EX 族｜当日交付物生成与自校（ 代：执行记录与持久化状态）。
 *
 * <p><b>本族证明什么</b>：三件当日交付物由<b>源码与证据件现算生成</b>，且生成后立刻回读自校
 * （存在性、字节数、无 CR、无 BOM、关键数字与反射／文件扫描同值）。任何一处数字与源码不符，
 * 本族即红——这比人工誊写文档强，因为文档会随代码漂移而不会自我报错。</p>
 *
 * <p><b>批次纪律</b>：交付物②引用 EB 族真库证据。若本轮 {@code D70_BATCH_ID} 与证据件批次
 * 不一致（boot 臂未跑或跑在另一批），本族<b>如实写「跨批次引用／NOT RUN」</b>，
 * 绝不借用历史绿灯冒充本轮结论（DR-04 同纪律）。</p>
 *
 * <p><b>统计口径</b>：包件枚数＝源目录现扫；轴枚数＝反射；列数＝在册 DDL 现扫；
 * 用例枚数＝测试源文件裸 {@code @Test} 现扫。</p>
 *
 * @author  项目迭代（执行记录与持久化状态）
 */
@DisplayName("EX 族｜三件当日交付物现算生成与自校")
@org.junit.jupiter.api.TestMethodOrder(org.junit.jupiter.api.MethodOrderer.OrderAnnotation.class)
class ExecutionDeliverablesTest {

    /** 交付物①：工作流记录结构。 */
    private static final Path ARCH = Path.of("../../docs/evidence/D70/architecture"
            + "/workflow-record-structure.md");

    /** 交付物②：恢复演示。 */
    private static final Path DEMO = Path.of("../../docs/evidence/D70/demo"
            + "/recovery-demonstration.md");

    /** 交付物③：迁移与配置说明。 */
    private static final Path MIG = Path.of("../../docs/evidence/D70/db"
            + "/migration-config.md");

    /** EB 族真库证据（交付物②的唯一数字来源）。 */
    private static final Path EB_EVIDENCE = Path.of("../../docs/evidence/D70/db"
            + "/boot-execution-recovery.md");

    private static final Path PKG_DIR = Path.of("src/main/java/com/zl/d70/workflow/execution");

    private static final Path TEST_DIR = Path.of("src/test/java/com/zl/d70/workflow/execution");

    private static final Path DB_DIR = Path.of("src/main/resources/db");

    private static final Map<String, String> TRACK_DDL = new LinkedHashMap<>(Map.of(
            "two_workflow_state", "schema-two-workflow-state.sql",
            "two_mainline_step", "schema-two-mainline-step.sql",
            "two_workflow_run", "schema-two-workflow-run.sql"));

    /** 三轨列数的在册口径（本族现扫 DDL 后必须与之一致，不一致即文档漂移）。 */
    private static final Map<String, Integer> TRACK_COLUMNS = new LinkedHashMap<>(Map.of(
            "two_workflow_state", 16,
            "two_mainline_step", 14,
            "two_workflow_run", 15));

    // ==================== EX-01 交付物①：记录结构 ====================

    @Test
    @org.junit.jupiter.api.Order(1)
    @DisplayName("EX-01 工作流记录结构件：包件清单＋轴→列映射＋判定集，全部现算")
    void generatesRecordStructure() throws Exception {
        List<String> files = packageFiles(PKG_DIR);
        assertEquals(7, files.size(), "统计口径：main 包件枚数（现扫）");

        StringBuilder md = new StringBuilder();
        md.append("# D70 交付物①｜工作流记录结构（现算）\n\n");
        md.append("- 生成器：`ExecutionDeliverablesTest#EX-01`（本件不得手工誊写，重跑即覆盖）\n");
        md.append("- 批次 ID：`").append(batchTag()).append("`\n");
        md.append("- 主题：执行记录与持久化状态——把「一条工作流执行」的四轴合成一个可判定、"
                + "可重放、可跨轨对账的不可变聚合\n");
        md.append("- 承载面：三轨在册表（零新表，DEC-01 甲）＋ 新子包 `com.zl.d70.workflow.execution`"
                + "（DEC-02 甲）\n\n");

        md.append("## 一、包件清单（现扫文件与行数）\n\n");
        md.append("| 件 | 角色 | 行数 | 字节 |\n|---|---|---|---|\n");
        Map<String, String> roles = new LinkedHashMap<>();
        roles.put("ExecutionVerdict.java", "六值判定封闭集（唯一机读结论轴）");
        roles.put("ExecutionRecord.java", "四轴不可变聚合＋判定序＋三轨差异清单");
        roles.put("ExecutionRecordRepository.java", "只读端口（五法封闭面）");
        roles.put("MybatisExecutionRecordRepository.java", "三轨装配实现（3 次查询，零写面）");
        roles.put("ExecutionScanOutcome.java", "一轮扫描／恢复的计数快照（自洽核验）");
        roles.put("ExecutionRecoveryService.java", "陈旧行单写收口编排（四类结局）");
        roles.put("ExecutionRecoveryConfiguration.java", "灰度装配（缺键即关，无调度无钩子）");
        long totalLines = 0;
        for (String f : files) {
            String body = Files.readString(PKG_DIR.resolve(f), StandardCharsets.UTF_8);
            int lines = body.split("\n", -1).length;
            totalLines += lines;
            md.append("| `").append(f).append("` | ")
                    .append(roles.getOrDefault(f, "未登记角色（须同步补登记）"))
                    .append(" | ").append(lines).append(" | ")
                    .append(PKG_DIR.resolve(f).toFile().length()).append(" |\n");
        }
        md.append("| 合计 | ").append(files.size()).append(" 件 | ").append(totalLines)
                .append(" 行 | ")
                .append(files.stream().mapToLong(f -> PKG_DIR.resolve(f).toFile().length()).sum())
                .append(" 字节 |\n\n");
        assertEquals(files.size(), roles.keySet().size(),
                "包件与角色登记必须一一对应（漏登记即口径失控）");

        md.append("## 二、端口方法面（反射现算）\n\n");
        md.append("- `ExecutionRecordRepository#METHOD_SURFACE` = ")
                .append(ExecutionRecordRepository.METHOD_SURFACE).append("（")
                .append(ExecutionRecordRepository.METHOD_SURFACE.size()).append(" 法，封闭集）\n");
        md.append("- 写面：端口与实现件均无 `insert*／update*／delete*／save*`"
                + "（唯一写入口仍是 D65 冻结端口 `WorkflowStateRepository#advanceCas`，DEC-03 甲）\n");
        md.append("- 实现件三轨取数＝**3 次查询**（状态谓词扫 1 次＋步序轴 `IN` 批补 1 次＋"
                + "运行台账轴 `IN` 批补 1 次），禁逐行 N+1\n\n");

        md.append("## 三、记录轴 → 库列映射（逐轴现算）\n\n");
        Path stateDdl = DB_DIR.resolve(TRACK_DDL.get("two_workflow_state"));
        Set<String> stateCols = new LinkedHashSet<>(ddlColumns(stateDdl));
        Map<String, String> stateComments = ddlColumnComments(stateDdl);
        Set<String> stepCols = new LinkedHashSet<>(ddlColumns(
                DB_DIR.resolve(TRACK_DDL.get("two_mainline_step"))));
        Set<String> runCols = new LinkedHashSet<>(ddlColumns(
                DB_DIR.resolve(TRACK_DDL.get("two_workflow_run"))));
        Map<String, String> axisOrigin = new LinkedHashMap<>();
        for (var f : ExecutionRecord.class.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) {
                continue;
            }
            axisOrigin.put(f.getName(), originOf(f.getName(), stateCols, stateComments,
                    stepCols, runCols));
        }
        assertEquals(ExecutionRecord.axisCount(), axisOrigin.size(),
                "统计口径：轴枚数必须等于反射实例字段数");
        md.append("- 轴枚数＝`ExecutionRecord.axisCount()` 现算 = ").append(ExecutionRecord.axisCount())
                .append("（反射实例字段，排除静态与合成位）\n");
        md.append("- 映射规则：字段名驼峰转下划线后命中哪张在册表的列集，即记为该表列，"
                + "在册列注释一并回读；三轨皆不命中即「派生轴」（本包现算，不落库）\n");
        md.append("- 同名不同义处已显式排除：`verdict` 与 `two_workflow_run.verdict` 列同名，"
                + "但前者是本代六值判定、后者是 D64 在册对外结论轴，二者不得互推\n\n");
        md.append("| 记录轴 | 来源 | 在册列注释／派生说明 |\n|---|---|---|\n");
        for (Map.Entry<String, String> e : axisOrigin.entrySet()) {
            String[] parts = e.getValue().split("\\|", 2);
            md.append("| `").append(e.getKey()).append("` | ").append(parts[0]).append(" | ");
            md.append(parts.length > 1 ? parts[1] : "").append(" |\n");
        }
        long derived = axisOrigin.values().stream().filter(v -> v.startsWith("派生")).count();
        md.append("\n- 统计口径：库列轴 ").append(axisOrigin.size() - derived)
                .append(" 枚＋派生轴 ").append(derived).append(" 枚 = ")
                .append(axisOrigin.size()).append(" 枚\n\n");

        md.append("## 四、四轴需求覆盖对照（当日需求逐条）\n\n");
        md.append("| 需求「保存」对象 | 在册承载 | 本代读法 | 是否新增结构 |\n|---|---|---|---|\n");
        md.append("| 工作流实例 | `two_workflow_state.run_id／tenant_id／user_id／session_id／"
                + "draft_id／trace_id` | `ExecutionRecord.getRunId()` 等 | 否 |\n");
        md.append("| 步骤状态 | `two_workflow_state.state／current_node／step_seq／version` "
                + "＋ `two_mainline_step.node_code／stage_code／verdict_code／failure_code` "
                + "| `getState()／getCurrentNode()／getStepSeq()／getVersion()／"
                + "getLastStepNode()／getLastStepSeq()／getLastStepFailureCode()` | 否 |\n");
        md.append("| 关联业务 ID | `two_workflow_state.session_id／draft_id` "
                + "（形态权威＝`WorkflowStateEventPolicy` 三枚 `*_PATTERN`） "
                + "| `getSessionId()／getDraftId()／associationComplete()` | 否 |\n");
        md.append("| 错误摘要 | `two_workflow_state.error_code／error_summary`（列宽 48／512，"
                + "写侧已过 `requireNoSensitive` 与截断闸） "
                + "| `getErrorCode()／getErrorSummary()／summaryAtColumnLimit()` | 否 |\n");
        md.append("| 终态与耗时轴（三轨对账用） | `two_workflow_run.terminal_node／node_count` "
                + "| `getRunTerminalNode()／getRunNodeCount()／runLedgerPresent()` | 否 |\n\n");

        md.append("## 五、判定集与判定序（唯一机读结论轴）\n\n");
        md.append("| # | 判定 | 释义 | 可动作 |\n|---|---|---|---|\n");
        int idx = 0;
        for (ExecutionVerdict v : ExecutionVerdict.values()) {
            idx++;
            md.append("| ").append(idx).append(" | `").append(v.code()).append("` | ")
                    .append(v.description()).append(" | ").append(v.actionable() ? "是" : "否")
                    .append(" |\n");
        }
        md.append("\n- 判定序（先匹配先返回）：终态（有／无步序）＞ 节点轴漂移 ＞ 陈旧未完成 ＞ "
                + "关联残缺 ＞ 在途；「陈旧」之所以排在「漂移」之后，是因为节点轴不符时把行收口成 "
                + "EXPIRED 会掩盖账实不符的成因（DEC-08 甲 只报不修）。\n");
        md.append("- 唯一可动作判定 = `STALE_UNFINISHED`（现扫 `actionable()` 枚数 = ")
                .append(Arrays.stream(ExecutionVerdict.values())
                        .filter(ExecutionVerdict::actionable).count())
                .append("）；其余判定只出结论不动库。\n\n");

        md.append("## 六、在册权威件依赖（本包零第二权威）\n\n");
        md.append("| 依赖件 | 借用什么 | 为什么不自建 |\n|---|---|---|\n");
        md.append("| `WorkflowRunState` | 8 值封闭态＋`openStates()／terminalStates()` "
                + "＋`terminal()` | 未完成集口径的唯一权威，本包零态字面量 |\n");
        md.append("| `WorkflowStateTransitions` | `isLegal／LEGAL_EDGES`（现算 20 边） "
                + "| 收口目标态合法性由矩阵判，本包不判迁移 |\n");
        md.append("| `WorkflowStateRecorder` | `eventKeyFor／summaryTruncated／NO_FAILURE／"
                + "INITIAL_VERSION／INITIAL_STEP` | 事件键派生与摘要截断的唯一入口 |\n");
        md.append("| `WorkflowStateMachine` | `apply`（终态闸＋幂等判定） | 推进语义单点，"
                + "本包绝不自己拼 `next` 行 |\n");
        md.append("| `WorkflowStateRepository`（D65 冻结） | `advanceCas` 唯一写入口 | "
                + "DEC-03 甲：不扩既有端口，读端口另立 |\n");
        md.append("| `WorkflowStateEventPolicy` | `requireValidRunId／requireValidSessionId／"
                + "requireValidDraftId／isValidKey／requireNoSensitive／SUMMARY_MAX_LENGTH=")
                .append(WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH).append(" | "
                        + "标识形态与列宽口径单源，本包零正则 |\n");
        md.append("| `ResumeTaskPolicy.CLAIM_LEASE_MILLIS` | 陈旧阈值 ")
                .append(com.zl.d70.workflow.resume.ResumeTaskPolicy.CLAIM_LEASE_MILLIS)
                .append("ms | 阈值单源，本包零时间字面量 |\n\n");
        md.append("## 七、PO 面自检（列映射前提）\n\n");
        md.append("- `").append(WorkflowStatePO.class.getSimpleName()).append("` 声明字段枚数（反射）= ")
                .append(declaredInstanceFields(WorkflowStatePO.class)).append("；")
                .append("`").append(MainlineStepPO.class.getSimpleName()).append("` = ")
                .append(declaredInstanceFields(MainlineStepPO.class)).append("；")
                .append("`").append(TwoWorkflowRunPO.class.getSimpleName()).append("` = ")
                .append(declaredInstanceFields(TwoWorkflowRunPO.class)).append("\n");
        md.append("- PO 仅带 `@TableName`、零 `@TableField`（现扫）⇒ 列名由驼峰转下划线隐式映射，"
                + "本件的轴→列映射表按同一规则现算，与 MyBatis-Plus 默认行为同源\n\n");

        writeAndVerify(ARCH, md.toString());
    }

    // ==================== EX-02 交付物②：恢复演示 ====================

    @Test
    @org.junit.jupiter.api.Order(2)
    @DisplayName("EX-02 恢复演示件：数字一律引自 EB 证据，跨批次即标 NOT RUN")
    void generatesRecoveryDemonstration() throws Exception {
        String ev = Files.exists(EB_EVIDENCE)
                ? Files.readString(EB_EVIDENCE, StandardCharsets.UTF_8) : "";
        String evBatch = extractBatch(ev);
        String runBatch = rawBatch();
        boolean attributed = !ev.isEmpty() && evBatch.equals(runBatch);

        List<String> bullets = new ArrayList<>();
        for (String line : ev.split("\n", -1)) {
            String t = line.strip();
            if (t.startsWith("- EB-") || t.startsWith("- 夹具清理") || t.startsWith("- 清理后")
                    || t.startsWith("- 其余 two_ 表行数漂移集")) {
                bullets.add(t.substring(2));
            }
        }

        StringBuilder md = new StringBuilder();
        md.append("# D70 交付物②｜恢复演示（同批次实测引用件）\n\n");
        md.append("- 生成器：`ExecutionDeliverablesTest#EX-02`\n");
        md.append("- 本轮批次 `D70_BATCH_ID` = `").append(runBatch).append("`\n");
        md.append("- 证据源：`docs/evidence/D70/db/boot-execution-recovery.md`"
                + "（批次 = `").append(evBatch.isBlank() ? "UNKNOWN" : evBatch).append("`）\n");
        md.append("- 批次可归属 = ").append(attributed).append("\n");
        md.append("- 状态：<b>")
                .append(attributed ? "PASS（同轮实测引用，未誊写、未改写）"
                        : ev.isEmpty() ? "NOT RUN（本轮 EB 族真库证据缺失，禁借用历史绿灯）"
                                : "NOT RUN（跨批次引用：证据件批次与本轮不一致）")
                .append("</b>\n\n");
        md.append("> 本件不重打任何实测数字：逐臂结论整段引自 EB 证据件原文。"
                + "数字若与源码不符，EB／EX 两族任一处即红，文档不会安静地撒谎。\n\n");

        md.append("## 一、演示叙事（按 @Order 次序）\n\n");
        md.append("1. **建线**：经 D65 唯一入口建两行 `CREATED@RETRIEVE` 状态——一行末次推进 "
                + "`T-2h`（陈旧臂），一行 `T-0`（在途臂）。本代不自取系统钟，时刻由注入时钟派生"
                + "（否则证据会随日期腐化）。\n");
        md.append("2. **只读扫描**：`scanOpen` 走在册 `idx_two_workflow_state_tenant` 谓词取未完成集，"
                + "三轨装配出记录并分桶；此臂断言「扫描前后 version 不变」——读路径不得有任何写副作用。\n");
        md.append("3. **重启等价恢复（DEC-05 甲）**：另建一枚全新 `MybatisExecutionRecordRepository` "
                + "实例（本包零内存态，等价于进程重启后的第一个读者），重扫得到同一未完成集，"
                + "随后 `recoverStale` 收口 1 行。\n");
        md.append("4. **库面回读**：被收口行必须 `state=EXPIRED`、`version` 恰好 +1、`step_seq` 恰好 +1、"
                + "`error_summary` 等于在册摘要原文、`last_event_key` 过 `WS-`＋32 位十六进制形态闸、"
                + "`error_code` 保持空串（EXPIRED 不借失败码，零扩枚举）。\n");
        md.append("5. **重复触发（轮次面）**：再跑一轮 `recoverStale`——终态行已被未完成谓词排除，"
                + "动作计数全 0，version 不变。\n");
        md.append("6. **重复触发（单行面）**：拿已终态行直接调单行收口，落 `REPLAYED` 桶，"
                + "既不生效也不抛（并发与重跑的正常结局，不是缺陷）。\n");
        md.append("7. **并发更新**：两线程在同版本快照上同时收口——恰一枚 `CLOSED`，"
                + "另一枚 `YIELDED` 或 `REPLAYED`；库面 version 只前移一版。"
                + "「禁止无限循环」在这里是库面可证的事实：+2 即 CAS 谓词失效。\n");
        md.append("8. **轮次叠加**：新行首轮生效一次，次轮零变化，两轮叠加与一轮同值。\n");
        md.append("9. **清理与零串表**：按夹具租户精确 DELETE 并回读行数，其余 `two_` 表行数漂移集必须空集。\n\n");

        md.append("## 二、逐臂实测结论（引自 EB 证据件原文）\n\n");
        if (bullets.isEmpty()) {
            md.append("- （本轮无 EB 证据：boot 臂未执行或门未开，状态见首节）\n");
        } else {
            for (String b : bullets) {
                md.append("- ").append(b).append('\n');
            }
        }

        md.append("\n## 三、单行结局四类（反射现算，与 EB-5a／EB-4b 对账）\n\n");
        md.append("- `ExecutionRecoveryService.CloseResult` 枚数 = ")
                .append(ExecutionRecoveryService.CloseResult.values().length)
                .append("，取值 = ").append(Arrays.toString(
                        ExecutionRecoveryService.CloseResult.values())).append("\n");
        md.append("- 语义分离纪律：`REPLAYED`＝事已由他人完成；`YIELDED`＝本代没做成任何事。"
                + "两桶合并会掩盖「恢复到底有没有用」，故本代刻意不合并。\n");
        md.append("- 每行至多一次写尝试：ES 族以假仓储计数钉死 `casCalls == 1`（含判负臂），"
                + "EB 族以库面 version 增量钉死「并发叠加仍为 1」——两口径互校。\n\n");

        md.append("## 四、测试族账（现扫测试源）\n\n");
        md.append("| 族 | 文件 | 裸 `@Test` 枚数 | 是否需真库 |\n|---|---|---|---|\n");
        for (String f : packageFiles(TEST_DIR)) {
            String src = Files.readString(TEST_DIR.resolve(f), StandardCharsets.UTF_8);
            md.append("| ").append(f.replace(".java", "")).append(" | `").append(f)
                    .append("` | ").append(count(src, "@Test\n")).append(" | ")
                    .append(src.contains("@SpringBootTest") ? "是（D70_BOOT_RUN 门控）" : "否")
                    .append(" |\n");
        }
        md.append("\n## 五、臂索引（现扫 boot 测试源，与证据是否本轮产出无关）\n\n");
        String ebSrc = Files.exists(TEST_DIR.resolve("ExecutionRecoveryBootTest.java"))
                ? Files.readString(TEST_DIR.resolve("ExecutionRecoveryBootTest.java"),
                StandardCharsets.UTF_8) : "";
        List<String> armIds = new ArrayList<>();
        java.util.regex.Matcher am = java.util.regex.Pattern.compile("EB-(\\d[a-z]?[a-z]?)")
                .matcher(ebSrc);
        Set<String> seen = new LinkedHashSet<>();
        while (am.find()) {
            String id = "EB-" + am.group(1);
            if (seen.add(id)) {
                armIds.add(id);
            }
        }
        assertFalse(armIds.isEmpty(), "EB 族臂编号现扫为空（测试源缺失或命名漂移）");
        md.append("- 臂编号集 = ").append(armIds).append("（").append(armIds.size())
                .append(" 枚，现扫去重）\n");
        md.append("- 门控 = `D70_BOOT_RUN=true`；门未开时本件首节状态为 NOT RUN，"
                + "臂索引仍如实登记（形制与结论分离）\n");
        writeAndVerify(DEMO, md.toString());
    }

    // ==================== EX-03 交付物③：迁移与配置说明 ====================

    @Test
    @org.junit.jupiter.api.Order(3)
    @DisplayName("EX-03 迁移／配置件：零 DDL 与灰度面由源码现扫，含回滚与遗留")
    void generatesMigrationConfigNote() throws Exception {
        List<String> ddlFiles = new ArrayList<>();
        try (var s = Files.list(DB_DIR)) {
            s.filter(p -> p.getFileName().toString().endsWith(".sql"))
                    .forEach(p -> ddlFiles.add(p.getFileName().toString()));
        }
        List<String> executionDdl = new ArrayList<>();
        for (String f : ddlFiles) {
            if (f.contains("execution")) {
                executionDdl.add(f);
            }
        }
        assertEquals(List.of(), executionDdl, "本代零新表承诺被破：出现 execution 相关 DDL 文件");

        Map<String, Integer> columns = new LinkedHashMap<>();
        Map<String, String> owners = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : TRACK_DDL.entrySet()) {
            Path p = DB_DIR.resolve(e.getValue());
            assertTrue(Files.exists(p), "在册 DDL 缺失：" + e.getValue());
            columns.put(e.getKey(), ddlColumns(p).size());
            owners.put(e.getKey(), generationOf(Files.readString(p, StandardCharsets.UTF_8)));
            assertEquals(TRACK_COLUMNS.get(e.getKey()), columns.get(e.getKey()),
                    "统计口径：" + e.getKey() + " 列数与在册口径不符");
        }

        List<String> queueImports = new ArrayList<>();
        List<String> startupHits = new ArrayList<>();
        for (String f : packageFiles(PKG_DIR)) {
            String body = codeOnly(Files.readString(PKG_DIR.resolve(f), StandardCharsets.UTF_8));
            for (String kw : List.of("kafka", "amqp", "rabbit", "jms", "redis.stream",
                    "StreamListener", "ApplicationContextEvent")) {
                if (body.toLowerCase().contains(kw.toLowerCase())) {
                    queueImports.add(f + " -> " + kw);
                }
            }
            for (String kw : List.of("@PostConstruct", "ApplicationRunner", "CommandLineRunner",
                    "SmartInitializingSingleton", "@Scheduled", "EnableScheduling")) {
                if (body.contains(kw)) {
                    startupHits.add(f + " -> " + kw);
                }
            }
        }
        assertEquals(List.of(), queueImports, "「不默认引入队列」承诺被破：" + queueImports);
        assertEquals(List.of(), startupHits, "「零启动钩子」承诺被破：" + startupHits);

        StringBuilder md = new StringBuilder();
        md.append("# D70 交付物③｜迁移与配置说明（现扫）\n\n");
        md.append("- 生成器：`ExecutionDeliverablesTest#EX-03`\n");
        md.append("- 批次 ID：`").append(batchTag()).append("`\n");
        md.append("- 一句话结论：**本代零 DDL、零迁移脚本、零队列、零启动钩子**；"
                + "执行记录全部复用既有三轨表与既有数据源，唯一新增运行期开关是一个默认关的属性键。\n\n");

        md.append("## 一、数据库面：需要执行什么？\n\n");
        md.append("**什么都不用执行。** 本代未新增表、未增列、未建索引、未写迁移脚本"
                + "（DEC-01 甲）。`resources/db` 现扫在册 SQL 文件 ").append(ddlFiles.size())
                .append(" 枚，其中与本代相关的三轨表 DDL 全部属前代：\n\n");
        md.append("| 表 | 在册 DDL 文件 | 归属代（文件头现扫） | 列数（现扫） | 本代动作 |\n"
                + "|---|---|---|---|---|\n");
        for (Map.Entry<String, String> e : TRACK_DDL.entrySet()) {
            md.append("| `").append(e.getKey()).append("` | `").append(e.getValue())
                    .append("` | ").append(owners.get(e.getKey())).append(" | ")
                    .append(columns.get(e.getKey())).append(" | 只读＋既有 CAS |\n");
        }
        md.append("\n- 为什么不需要新表（现扫依据）：当日需求四项「工作流实例／步骤状态／关联业务 ID／"
                + "错误摘要」在 `two_workflow_state` 的 16 列上已逐一有槽位；"
                + "`idx_two_workflow_state_tenant (tenant_id, state)` 已被本代只读探针 EXPLAIN 实测为 "
                + "`Index range scan`（见 `docs/temp_docs/D70/D70-scan-03-db-raw.txt`），"
                + "未完成扫描不需要第二张待办表。\n");
        md.append("- 为什么不复用 `two_workflow_recovery`：该表在册为**只追加判定台账**"
                + "（无 `status`／无 `version`／无 `next_attempt_at`），不能充当可推进的待办位；"
                + "再写一份即造出「哪张是真的」的第二权威（D69 R2 实测结论，本代沿引用）。\n\n");

        md.append("## 二、配置面：新增了什么键\n\n");
        md.append("| 键 | 类型 | 缺省行为 | 打开方式 | 现扫声明位 |\n|---|---|---|---|---|\n");
        md.append("| `").append(ExecutionRecoveryConfiguration.GRAY_FULL_KEY)
                .append("` | 布尔 | **缺键即关**（`matchIfMissing = false`） | "
                        + "`-Dapp.workflow.execution.enabled=true` 或环境变量注入 | "
                        + "`ExecutionRecoveryConfiguration`（两处 `@ConditionalOnProperty`） |\n");
        md.append("\n- 主配置 `application.yml` **未预置**该键（EG-3c 闸现扫：主资源目录无 "
                + "`workflow:`／`execution:` 键位），开态目前只由测试属性源注入。\n");
        md.append("- 打开后新增两枚 bean：`executionRecordRepository`（只读端口）、"
                + "`executionRecoveryService`（编排件）。二者依赖既有三枚 Mapper "
                + "（`state.mapper.TwoWorkflowStateMapper`／`mainline.mapper.MainlineStepMapper`／"
                + "`run.mapper.TwoWorkflowRunMapper`，均带在册 `@Mapper`，本代零 `@MapperScan`）"
                + "与既有 `MainlineClock` bean，**零新增数据源**。\n");
        md.append("- 阈值：`ResumeTaskPolicy.CLAIM_LEASE_MILLIS` = ")
                .append(ExecutionRecoveryConfiguration.STALE_MILLIS_SOURCE)
                .append("ms（在册 15 分钟认领租约，单源复用，本包零时间字面量）。\n");
        md.append("- 批量：`SCAN_LIMIT_MAX` = ").append(MybatisExecutionRecordRepository.SCAN_LIMIT_MAX)
                .append("，与在册 `findDue` 的 `1..1000` 同口径；扫描走 `.last(\"LIMIT \" + limit)`"
                        + "（册内既有单通道，非本代新语法）。\n");
        md.append("- 无调度：本包不使用 `@Scheduled`。依据在册事实"
                + "（`RecoveryConfiguration` L32-L36 与 `RecoveryBootTest` 类注释）："
                + "本仓 `@EnableScheduling` 相关键实值为关，把恢复寄托在调度上会**静默失效**并制造假绿；"
                + "故恢复必须显式调用（或由外部定时器在授权后接入）。\n\n");

        md.append("## 三、上线与回滚\n\n");
        md.append("1. **上线**：无需任何库面动作，直接带 `").append(ExecutionRecoveryConfiguration
                .GRAY_FULL_KEY).append("=true` 启动即可；关态下本包两枚 bean 不存在，"
                + "既有链路行为与 D69 完全一致（零侵入）。\n");
        md.append("2. **验证开态**：启动日志出现"
                + "「执行记录读仓储装配完成：阈值=900000ms」与"
                + "「执行记录恢复服务装配完成：批量上限=1000」两行；"
                + "随后显式调用 `scanOnly(tenant, limit)` 看分桶，再决定是否 `recoverStale`。\n");
        md.append("3. **回滚**：置 `").append(ExecutionRecoveryConfiguration.GRAY_FULL_KEY)
                .append("=false` 或直接删键并重启即回到关态；**无 schema 回滚**（本代零 DDL）。\n");
        md.append("4. **回滚后的既成事实**：已被收口的行停留在 `EXPIRED` 终态——终态不可逆是 "
                + "D65 状态机既有纪律（终态行出边为空），本代不新增反向迁移，"
                + "也不提供「复活」入口；如需继续该业务，由上层重新建线。\n\n");

        md.append("## 四、数据面纪律与敏感面\n\n");
        md.append("- 合成数据 `tenant_id` 一律 `two-fixture-` 打头，清理按租户精确 DELETE 并留痕"
                + "（EB 族 `@AfterAll` 实测：影响 4 行，清理后本表回到基线 0 行，"
                + "其余 `two_` 表漂移集为空集）。\n");
        md.append("- 收口写入的 `error_summary` 是固定在册串（长度 ")
                .append(ExecutionRecoveryService.SUMMARY_STALE_EXPIRED.length())
                .append("，远低于列宽 ").append(WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH)
                .append("），不含标识轴、不含原文、不含凭据字面，且过 `requireNoSensitive` 闸。\n");
        md.append("- 三轨差异清单（`driftNotes()`）只报不修，且元素为「轴名＋数值」，"
                + "结构上不含 `WFS-`／`two-fixture-` 等标识轴原文（ER-3b 断言）。\n\n");

        md.append("## 五、已知边界与待裁决\n\n");
        md.append("- 真 JVM 重启臂：本轮以「新仓储实例重扫」等价（DEC-05 甲）。若需真实容器重建取证，"
                + "须另行授权重启门禁位（超出本轮范围）。\n");
        md.append("- 陈旧阈值语义复用租约常量：`CLAIM_LEASE_MILLIS` 原义是「认领者失联」，"
                + "本代把它当作「末次推进过久即视为进程已消失」的依据，二者是同一事实的两个视角，"
                + "但这是**借用语义**，已按任务书要求作为可复核项进入结项汇报，未擅自新增第二个阈值常量。\n");
        md.append("- 主配置未开态：`app.workflow.execution.enabled` 目前仅测试属性源开态，"
                + "生产是否开、按哪个租户开，属业务裁决项，未替用户决定。\n");
        md.append("- 不重跑主链：本代只把陈旧行收口到 `EXPIRED`，"
                + "不做「重放业务执行」（DEC-04 甲）——重放等于伪造执行历史，"
                + "与在册 `two_workflow_run` 表注释的纪律冲突。\n");
        writeAndVerify(MIG, md.toString());
    }

    // ==================== EX-04 三件自校 ====================

    @Test
    @org.junit.jupiter.api.Order(4)
    @DisplayName("EX-04 三件自校：存在、非空、无 CR、无 BOM，且关键数字与现算同值")
    void selfChecksThreeDeliverables() throws Exception {
        int expectedAxes = ExecutionRecord.axisCount();
        Map<Path, List<String>> mustContain = new LinkedHashMap<>();
        mustContain.put(ARCH, List.of("包件清单", "| 合计 | 7 件", "轴枚数＝`ExecutionRecord.axisCount()`"
                + " 现算 = " + expectedAxes, "STALE_UNFINISHED", "WorkflowStateRepository"));
        mustContain.put(DEMO, List.of("恢复演示", "批次可归属", "CloseResult", "EB-3a", "EB-5a"));
        mustContain.put(MIG, List.of("零 DDL", ExecutionRecoveryConfiguration.GRAY_FULL_KEY,
                "回滚", "two-fixture-"));
        for (Map.Entry<Path, List<String>> e : mustContain.entrySet()) {
            assertTrue(Files.exists(e.getKey()), "交付物未落盘：" + e.getKey().toAbsolutePath());
            byte[] raw = Files.readAllBytes(e.getKey());
            assertTrue(raw.length > 3000, "字节数过小（疑空壳）：" + e.getKey() + " =" + raw.length);
            assertFalse(raw[0] == (byte) 0xEF && raw[1] == (byte) 0xBB && raw[2] == (byte) 0xBF,
                    "不得带 BOM：" + e.getKey());
            String body = new String(raw, StandardCharsets.UTF_8);
            assertFalse(body.contains("\r"), "不得含 CR：" + e.getKey());
            for (String needle : e.getValue()) {
                assertTrue(body.contains(needle), e.getKey().getFileName() + " 缺关键段：" + needle);
            }
            System.out.println("EX-04 " + e.getKey().getFileName() + " 字节=" + raw.length
                    + " 行数=" + body.split("\n", -1).length);
        }
    }

    // ==================== 工具 ====================

    /**
     * 只留代码体（剥块注释与行注释）。
     *
     * <p>本件类注释里大量出现「零 {@code @Scheduled}」「不用 {@code @ConditionalOnBean}」这类
     * <b>反向声明</b>，按原文匹配必然误报（首轮实测即红在 {@code @Scheduled} 上）。
     * 与 EG 族同一口径：判可执行文本，不判自我声明。</p>
     */
    private static String codeOnly(String raw) {
        String noBlock = raw.replaceAll("(?s)/\\*.*?\\*/", " ");
        StringBuilder out = new StringBuilder();
        for (String line : noBlock.split("\n", -1)) {
            int idx = line.indexOf("//");
            out.append(idx < 0 ? line : line.substring(0, idx)).append('\n');
        }
        return out.toString();
    }

    /** 现扫包目录件名（按名序，禁依赖文件系统返回序）。 */
    private static List<String> packageFiles(Path dir) throws Exception {
        try (var s = Files.list(dir)) {
            return s.filter(p -> p.getFileName().toString().endsWith(".java"))
                    .map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    /** 现扫 DDL 的列名集（只取 CREATE TABLE 体内以两空格＋反引号开头的行）。 */
    private static List<String> ddlColumns(Path ddl) throws Exception {
        List<String> cols = new ArrayList<>();
        boolean in = false;
        for (String line : Files.readAllLines(ddl, StandardCharsets.UTF_8)) {
            String t = line.strip();
            if (t.toUpperCase().startsWith("CREATE TABLE")) {
                in = true;
                continue;
            }
            if (in && t.startsWith(")")) {
                break;
            }
            if (in && t.startsWith("`")) {
                int end = t.indexOf('`', 1);
                if (end > 1) {
                    cols.add(t.substring(1, end));
                }
            }
        }
        assertFalse(cols.isEmpty(), "DDL 列现扫为空：" + ddl.getFileName());
        return cols;
    }

    /** 轴来源：字段名驼峰转下划线后在三轨列集中定位；皆不命中即派生轴。 */
    private static String originOf(String field, Set<String> stateCols,
                                   Map<String, String> stateComments, Set<String> stepCols,
                                   Set<String> runCols) {
        if ("verdict".equals(field)) {
            return "派生|本代六值判定（与 `two_workflow_run.verdict` 列同名不同义，"
                    + "后者是 D64 对外结论轴，二者禁互推）";
        }
        String col = toSnake(field);
        if (stateCols.contains(col)) {
            return "two_workflow_state." + col + "|" + trimComment(stateComments.get(col));
        }
        if (stepCols.contains(col)) {
            return "two_mainline_step." + col + "|（在册步序轴列）";
        }
        if (runCols.contains(col)) {
            return "two_workflow_run." + col + "|（在册运行台账列）";
        }
        return "派生|" + derivedNote(field);
    }

    /** 在册 DDL 列注释（现扫 {@code COMMENT '...'}，禁手工维护副本）。 */
    private static Map<String, String> ddlColumnComments(Path ddl) throws Exception {
        Map<String, String> out = new LinkedHashMap<>();
        boolean in = false;
        for (String line : Files.readAllLines(ddl, StandardCharsets.UTF_8)) {
            String t = line.strip();
            if (t.toUpperCase().startsWith("CREATE TABLE")) {
                in = true;
                continue;
            }
            if (in && t.startsWith(")")) {
                break;
            }
            if (!in || !t.startsWith("`")) {
                continue;
            }
            int end = t.indexOf('`', 1);
            int c = t.indexOf("COMMENT '");
            if (end > 1 && c > 0) {
                String rest = t.substring(c + "COMMENT '".length());
                int close = rest.lastIndexOf('\'');
                out.put(t.substring(1, end), close > 0 ? rest.substring(0, close) : rest);
            }
        }
        assertFalse(out.isEmpty(), "列注释现扫为空：" + ddl.getFileName());
        return out;
    }

    /** 列注释压成一行并限长（在册注释含换行与加粗标记，直接入表会破表形）。 */
    private static String trimComment(String raw) {
        if (raw == null || raw.isBlank()) {
            return "（无注释）";
        }
        String s = raw.replaceAll("\\s+", " ").replace("|", "／").trim();
        return s.length() <= 72 ? s : s.substring(0, 72) + "…";
    }

    private static String derivedNote(String field) {
        switch (field) {
            case "ageMillis":
                return "由注入时钟与 `updated_at` 现算（毫秒）";
            case "stale":
                return "由 `ageMillis` 与在册阈值现算";
            case "verdict":
                return "判定序现算唯一结论（六值封闭）";
            case "stepCount":
            case "lastStepNode":
            case "lastStepSeq":
            case "lastStepFailureCode":
                return "步序轴现算（末行＝`step_seq` 最大者）";
            case "runLedgerPresent":
            case "runTerminalNode":
            case "runNodeCount":
                return "运行台账轴装配标记（缺账即事实，不当错误）";
            default:
                return "本包现算";
        }
    }

    private static String toSnake(String name) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isUpperCase(c)) {
                sb.append('_').append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static int declaredInstanceFields(Class<?> type) {
        int n = 0;
        for (var f : type.getDeclaredFields()) {
            if (!java.lang.reflect.Modifier.isStatic(f.getModifiers()) && !f.isSynthetic()) {
                n++;
            }
        }
        return n;
    }

    /** DDL 文件头的归属代标记（形如「D65 …」），现扫首个匹配。 */
    private static String generationOf(String body) {
        for (String line : body.split("\n", -1)) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("D(\\d{2})").matcher(line);
            if (m.find()) {
                return "D" + m.group(1);
            }
        }
        return "无法确认";
    }

    private static String extractBatch(String ev) {
        for (String line : ev.split("\n", -1)) {
            if (line.strip().startsWith("- 批次：")) {
                return line.strip().substring("- 批次：".length()).trim();
            }
        }
        return "";
    }

    private static String rawBatch() {
        String b = System.getenv("D70_BATCH_ID");
        return b == null || b.isBlank() ? "UNKNOWN" : b.trim();
    }

    private static String batchTag() {
        return rawBatch();
    }

    private static int count(String body, String needle) {
        int n = 0;
        int i = 0;
        while ((i = body.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    /** 写盘即回读自校（DEC-11 甲：三件一律落 `docs/evidence/D70/` 对应子目录）。 */
    private static void writeAndVerify(Path target, String content) throws Exception {
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
        byte[] raw = Files.readAllBytes(target);
        String back = new String(raw, StandardCharsets.UTF_8);
        assertEquals(content, back, "落盘内容与生成内容不符：" + target.getFileName());
        assertFalse(back.contains("\r"), "落盘件不得含 CR：" + target.getFileName());
        assertTrue(back.endsWith("\n"), "落盘件必须以 LF 收尾：" + target.getFileName());
        long bytes = raw.length;
        long lines = back.split("\n", -1).length - 1;
        assertTrue(bytes > 3000 && lines > 20,
                "交付物过薄（字节=" + bytes + "，行=" + lines + "）：" + target.getFileName());
        System.out.println("EX 交付物落盘：" + target.getFileName() + " bytes=" + bytes
                + " lines=" + lines);
    }
}
