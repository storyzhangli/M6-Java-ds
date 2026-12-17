package com.zl.d64.workflow.run;

import com.zl.d64.workflow.WorkflowEngine;
import com.zl.d64.workflow.model.WorkflowFailureCode;
import com.zl.d64.workflow.model.WorkflowNode;
import com.zl.d64.workflow.model.WorkflowStage;
import com.zl.d64.workflow.model.WorkflowVerdict;
import com.zl.d64.workflow.run.mapper.TwoWorkflowRunMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代次归属：新增测试类（任务书 §5.2 WF-4 族／S105–S110；判据＝§15-15「轨迹入账件纯映射、
 * 只追加纪律在类型面成立，且本代新建件符合线级编码纪律」）。
 *
 * <p><b>本族零真库</b>（DEC-01 甲／DEC-11 乙）：映射件与接口面约束是纯内存断言；
 * 真库前后对账只在 boot 验证件（{@code McpV5WriteFaceBootTest} 同门控
 * {@code D64_BOOT_RUN}）里做，本族未跑即不得宣称库面结论（结果口径 {@code NOT RUN}）。</p>
 */
@DisplayName("D64 WF-4｜轨迹映射件、只追加纪律与本代件编码自检（S105–S110，6 例）")
class WorkflowRunRecorderTest {

    /** 一条已收口的 8 步 run（复用引擎产出，避免手写 RunResult 造成"测我自己造的数"）。 */
    private static WorkflowEngine.RunResult happy() {
        return WorkflowEngine.run("WFR-test-happy", (node, prev, history) -> switch (node) {
            case EMIT -> WorkflowEngine.Decision.proceed(WorkflowVerdict.DEFER_TO_HUMAN,
                    WorkflowStage.PENDING_APPROVAL);
            case APPROVAL -> WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER,
                    WorkflowStage.APPROVED);
            default -> WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
        });
    }

    @Test
    @DisplayName("S105 正向映射：逐字段与引擎结果同源，failureCode 空串、audited 恒 1")
    void mapsEveryFieldFromEngineResult() {
        WorkflowEngine.RunResult r = happy();
        LocalDateTime start = LocalDateTime.of(2026, 12, 17, 9, 0, 0);
        TwoWorkflowRunPO po = WorkflowRunRecorder.toPO(r, "two-fixture-t-d64", "two-fixture-u-d64",
                "trace-d64-wf-01", start, start.plusSeconds(3));

        assertEquals(r.runId(), po.getRunId());
        assertEquals(r.path(), po.getNodePath());
        assertEquals(r.size(), po.getNodeCount().intValue());
        assertEquals("AUTHZ", po.getEntryNode());
        assertEquals("AUDIT", po.getTerminalNode());
        assertEquals(r.businessVerdict().name(), po.getVerdict());
        assertEquals(r.businessStage().name(), po.getFinalStage());
        assertEquals("ANSWER", po.getVerdict(), "统计口径：happy() 的业务结论＝审批后放行");
        assertEquals("APPROVED", po.getFinalStage(),
                "final_stage 必须取业务轴（AUDIT 步的 TOOL_OK 只表收口态，不得覆盖业务终值）");
        assertEquals(WorkflowStage.TOOL_OK, r.finalStage(), "对照：收口轴仍是审计步阶段");
        assertEquals(WorkflowRunRecorder.NO_FAILURE, po.getFailureCode(),
                "无失败必须落空串（对齐 approval.comment 纪律，禁 NA／无）");
        assertEquals(Boolean.TRUE, po.getAudited());
        assertEquals("trace-d64-wf-01", po.getTraceId());
        assertEquals(start, po.getStartedAt());
        assertEquals(start.plusSeconds(3), po.getFinishedAt());
        assertNullLike(po.getId(), "入库前主键必须为 null（AUTO 由库侧给）");
        assertTrue(po.getNodePath().contains(WorkflowNode.APPROVAL.name()),
                "全链轨迹必须含审批节点");
        assertEquals(8, po.getNodePath().split(">").length);
    }

    @Test
    @DisplayName("S106 拒绝态①：result null 与未收口结果均拒入账（禁半条链进台账）")
    void rejectsUnauditedResult() {
        IllegalArgumentException npe = assertThrows(IllegalArgumentException.class,
                () -> WorkflowRunRecorder.toPO(null, "t", "u", "trace", LocalDateTime.now()));
        assertTrue(npe.getMessage().startsWith("WF_RUN_REJECT_RESULT_NULL"), npe.getMessage());

        WorkflowEngine.RunResult half = new WorkflowEngine.RunResult("WFR-test-half",
                List.of(new WorkflowEngine.Step(WorkflowNode.AUTHZ,
                        WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK), 0)),
                WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK, null, false);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WorkflowRunRecorder.toPO(half, "t", "u", "trace", LocalDateTime.now()));
        assertTrue(ex.getMessage().startsWith("WF_RUN_REJECT_AUDITED_FALSE"), ex.getMessage());
    }

    @Test
    @DisplayName("S107 拒绝态②：身份三轴空白与时钟倒序均拒（禁匿名轨迹、禁回填）")
    void rejectsBlankIdentityAndClockBackfill() {
        WorkflowEngine.RunResult r = happy();
        LocalDateTime now = LocalDateTime.of(2026, 12, 17, 10, 0, 0);

        assertTrue(assertThrows(IllegalArgumentException.class, () -> WorkflowRunRecorder.toPO(
                r, "", "u", "trace", now)).getMessage().contains("WF_RUN_REJECT_IDENTITY_BLANK"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> WorkflowRunRecorder.toPO(
                r, "t", "   ", "trace", now)).getMessage().contains("WF_RUN_REJECT_IDENTITY_BLANK"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> WorkflowRunRecorder.toPO(
                r, "t", "u", null, now)).getMessage().contains("WF_RUN_REJECT_IDENTITY_BLANK"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> WorkflowRunRecorder.toPO(
                r, "t", "u", "trace", now, now.minusSeconds(1)))
                .getMessage().startsWith("WF_RUN_REJECT_CLOCK_ORDER"));
    }

    @Test
    @DisplayName("S108 拒绝态③：空路径／首末节点错位／业务结论缺失均拒（超列宽与步数两臂 NOT RUN：结构不可达）")
    void rejectsMalformedPathAndTerminals() {
        LocalDateTime now = LocalDateTime.now();
        WorkflowEngine.Step authz = new WorkflowEngine.Step(WorkflowNode.AUTHZ,
                WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK), 0);
        WorkflowEngine.Step audit = new WorkflowEngine.Step(WorkflowNode.AUDIT,
                WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK), 1);

        // 空 steps（path 为空）
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> WorkflowRunRecorder.toPO(new WorkflowEngine.RunResult("WFR-t-empty", List.of(),
                        WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK, null, true),
                        "t", "u", "trace", now)).getMessage().startsWith("WF_RUN_REJECT_PATH_BLANK"));

        // 末节点非 AUDIT
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> WorkflowRunRecorder.toPO(new WorkflowEngine.RunResult("WFR-t-term",
                        List.of(authz), WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK, null, true),
                        "t", "u", "trace", now)).getMessage().startsWith("WF_RUN_REJECT_TERMINAL_NOT_AUDIT"));

        // 首节点非 AUTHZ
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> WorkflowRunRecorder.toPO(new WorkflowEngine.RunResult("WFR-t-entry",
                        List.of(audit, audit), WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK, null, true),
                        "t", "u", "trace", now)).getMessage().startsWith("WF_RUN_REJECT_ENTRY_NOT_AUTHZ"));

        // 业务结论缺失（直接 new 绕过引擎：首末节点形制正确，业务步 verdict 为 null）
        WorkflowEngine.Step noVerdict = new WorkflowEngine.Step(WorkflowNode.RISK_GATE,
                new WorkflowEngine.Decision(null, WorkflowStage.DENIED, null), 1);
        WorkflowEngine.Step audit2 = new WorkflowEngine.Step(WorkflowNode.AUDIT,
                WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK), 2);
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> WorkflowRunRecorder.toPO(new WorkflowEngine.RunResult("WFR-t-null",
                        List.of(authz, noVerdict, audit2), WorkflowVerdict.ANSWER,
                        WorkflowStage.TOOL_OK, null, true),
                        "t", "u", "trace", now)).getMessage().startsWith("WF_RUN_REJECT_VERDICT_OR_STAGE_NULL"));

        // 超列宽与「步数≠分段数」两道闸在本代<b>结构不可达</b>：path() 与 size() 同源于 steps 列表，
        // 且节点名最长 12 字符（CONTEXT_LOAD）×8＋分隔符 7＝103＜列宽 256。故此处只登记为纵深防御，
        // 断言其前提成立；该两臂的结果口径为 NOT RUN（拒绝态未能执行），不得宣称已实测拒绝。
        WorkflowEngine.RunResult r = happy();
        assertEquals(r.size(), r.path().split(">").length,
                "两道闸的前提：步数与路径分段数同源（改此即图↔台账口径断裂）");
        assertTrue(r.path().length() <= MybatisWorkflowRunRepository.MAX_PATH_CHARS,
                "全链路径必须容得下 node_path 列宽");
    }

    @Test
    @DisplayName("S109 只追加纪律在类型面成立：接口零 update/delete、Mapper 零自定义方法、实现零原生 SQL 句柄")
    void appendOnlyIsStructurallyEnforced() throws IOException {
        Set<String> iface = new TreeSet<>();
        for (Method m : WorkflowRunRepository.class.getDeclaredMethods()) {
            iface.add(m.getName());
        }
        assertEquals(Set.of("append", "findByRunId", "countByTenant"), iface,
                "接口面方法集必须恰为这三枚（新增写侧方法即破坏只追加）");
        for (String banned : List.of("update", "delete", "truncate", "merge", "execute")) {
            for (String name : iface) {
                assertFalse(name.toLowerCase(Locale.ROOT).contains(banned),
                        "接口面出现写侧方法：" + name);
            }
        }

        Method[] mapperMethods = TwoWorkflowRunMapper.class.getDeclaredMethods();
        assertEquals(0, mapperMethods.length,
                "Mapper 必须零自定义方法（含 @Select/@Insert 族），实=" + Arrays.toString(mapperMethods));

        String src = stripComments(Files.readString(Path.of("src/main/java/com/zl/d64/workflow/run/"
                + "MybatisWorkflowRunRepository.java"), StandardCharsets.UTF_8));
        // 本类 javadoc 里出现「零 JdbcTemplate／Statement 引用」的自证文字，未剥注释直接扫串必假红
        // （本轮 mvn-07 实测 FAIL），故判据只作用在语句区。
        for (String needle : List.of("JdbcTemplate", "Statement", "Connection", "PreparedStatement",
                "@Select", "@Update", "@Delete", "UPDATE ", "DELETE ", "TRUNCATE")) {
            assertFalse(src.contains(needle), "实现面出现原生 SQL 句柄或改写关键字：" + needle);
        }
        // PO 无 updatedAt 列（只追加载体形制）
        Set<String> accessors = new TreeSet<>();
        for (Method m : TwoWorkflowRunPO.class.getDeclaredMethods()) {
            if (Modifier.isPublic(m.getModifiers())) {
                accessors.add(m.getName());
            }
        }
        assertFalse(accessors.contains("setUpdatedAt"), "只追加表禁 updatedAt 字段");
        assertTrue(accessors.containsAll(List.of("setRunId", "setNodePath", "setFailureCode",
                "setAudited", "setTraceId")), "15 列形制的关键访问器必须齐备");
    }

    @Test
    @DisplayName("S110 本代新建件自检：文件存在、UTF-8 无 BOM、LF 换行、Java 件带 javadoc 头；DDL 仅一条 CREATE")
    void generatedFilesMeetCodingDiscipline() throws IOException {
        List<String> javaFiles = List.of(
                "src/main/java/com/zl/d64/workflow/model/WorkflowNode.java",
                "src/main/java/com/zl/d64/workflow/model/WorkflowStage.java",
                "src/main/java/com/zl/d64/workflow/model/WorkflowVerdict.java",
                "src/main/java/com/zl/d64/workflow/model/WorkflowFailureCode.java",
                "src/main/java/com/zl/d64/workflow/contract/WorkflowNodeContract.java",
                "src/main/java/com/zl/d64/workflow/contract/WorkflowContracts.java",
                "src/main/java/com/zl/d64/workflow/WorkflowDefinition.java",
                "src/main/java/com/zl/d64/workflow/WorkflowEngine.java",
                "src/main/java/com/zl/d64/workflow/risk/WorkflowRiskAdvisory.java",
                "src/main/java/com/zl/d64/workflow/run/TwoWorkflowRunPO.java",
                "src/main/java/com/zl/d64/workflow/run/WorkflowRunRepository.java",
                "src/main/java/com/zl/d64/workflow/run/MybatisWorkflowRunRepository.java",
                "src/main/java/com/zl/d64/workflow/run/WorkflowRunRecorder.java",
                "src/main/java/com/zl/d64/workflow/run/mapper/TwoWorkflowRunMapper.java",
                "src/main/java/com/zl/d64/tool/port/RequestRiskPort.java",
                "src/main/java/com/zl/d64/tool/port/model/RiskAssessArgs.java",
                "src/main/java/com/zl/d64/tool/port/model/RiskAssessView.java",
                "src/main/java/com/zl/d64/tool/adapter/CatalogRiskAdvisoryAdapter.java");
        List<String> bad = new ArrayList<>();
        for (String rel : javaFiles) {
            Path p = Path.of(rel);
            if (!Files.isRegularFile(p)) {
                bad.add(rel + " 缺失");
                continue;
            }
            byte[] b = Files.readAllBytes(p);
            String t = new String(b, StandardCharsets.UTF_8);
            if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) {
                bad.add(rel + " 带 BOM");
            }
            if (t.indexOf('\r') >= 0) {
                bad.add(rel + " 含 CR");
            }
            if (!t.contains("/**")) {
                bad.add(rel + " 缺 javadoc 头");
            }
        }
        assertEquals(List.of(), bad, "本代新建件编码纪律（线级 AGENTS.md §6：UTF-8 无 BOM＋LF）");
        assertEquals(18, javaFiles.size(), "统计口径：本代 main 侧新增 Java 件枚数");

        Path ddl = Path.of("src/main/resources/db/schema-two-workflow-run.sql");
        assertTrue(Files.isRegularFile(ddl), "建表脚本必须落位 src/main/resources/db/");
        String sql = Files.readString(ddl, StandardCharsets.UTF_8);
        assertFalse(sql.indexOf('\r') >= 0, "SQL 件同样须 LF");
        // 注释区含「无 DROP／TRUNCATE…」的自证文字，必须先剥注释再判语句区
        StringBuilder body = new StringBuilder();
        for (String line : sql.split("\n")) {
            String t = line.trim();
            if (t.startsWith("--")) {
                continue;
            }
            body.append(t).append('\n');
        }
        String upper = body.toString().toUpperCase(Locale.ROOT);
        for (String banned : List.of("DROP ", "TRUNCATE ", "ALTER ", "DELETE ", "UPDATE ",
                "INSERT ", "GRANT ", "CREATE INDEX")) {
            assertFalse(upper.contains(banned), "DDL 语句区含越界语句：" + banned);
        }
        assertEquals(1, countOccurrences(upper, "CREATE TABLE IF NOT EXISTS"),
                "本文件只许一条建表语句");
        assertTrue(sql.contains("utf8mb4_0900_ai_ci"), "collation 必须显式对齐在册基准");
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS `two_workflow_run`"),
                "表名必须走 two_ 前缀且无代次号");

        // 标识符（反引号内）禁带代次号；凭据列与摘要列禁现
        List<String> idents = new ArrayList<>();
        java.util.regex.Matcher mt = java.util.regex.Pattern.compile("`([^`]+)`").matcher(sql);
        while (mt.find()) {
            idents.add(mt.group(1));
        }
        assertFalse(idents.isEmpty(), "DDL 未出现任何反引号标识符，形制异常");
        for (String id : idents) {
            String low = id.toLowerCase(Locale.ROOT);
            assertFalse(low.matches(".*d6[0-9].*"), "标识符带代次号：" + id);
            for (String cred : List.of("password", "token", "secret", "api_key", "apikey",
                    "sha256", "hash", "bearer", "credential")) {
                assertFalse(low.contains(cred), "本表禁凭据列／摘要列：" + id);
            }
        }
        assertTrue(idents.containsAll(List.of("run_id", "node_path", "failure_code", "audited",
                        "trace_id")),
                "轨迹关键列必须存在（统计口径：反引号标识符 " + idents.size() + " 枚）");
    }

    /** 粗剥块注释与行注释（判据只作用在语句区，防 javadoc 自证文字造成假红）。 */
    private static String stripComments(String src) {
        String noBlock = src.replaceAll("(?s)/\\*.*?\\*/", " ");
        StringBuilder sb = new StringBuilder();
        for (String line : noBlock.split("\n")) {
            int idx = line.indexOf("//");
            sb.append(idx >= 0 ? line.substring(0, idx) : line).append('\n');
        }
        return sb.toString();
    }

    private static int countOccurrences(String haystack, String needle) {
        int idx = 0;
        int n = 0;
        while ((idx = haystack.indexOf(needle, idx)) >= 0) {
            n++;
            idx += needle.length();
        }
        return n;
    }

    private static void assertNullLike(Object v, String message) {
        assertTrue(v == null, message);
    }
}
