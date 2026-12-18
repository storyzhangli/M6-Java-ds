package com.zl.d65.workflow.state;

import com.zl.d65.workflow.model.WorkflowFailureCode;
import com.zl.d65.workflow.model.WorkflowNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.time.LocalDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SM-6 族｜敏感面与形制卫生（任务书 §4 行 SM-6，配额 8 例，非 boot）。
 *
 * <p>R6（不存敏感 Prompt）与 DEC-08（实质读法：零凭据明文／零凭据摘要，文件完整性哈希豁免）
 * 在本族被<b>机读化</b>：判据落在 DDL 列名白名单、摘要闸、以及新增件的字节形制上，
 * 不靠人工审阅。</p>
 *
 * @author D65 项目迭代（工作流状态机与合法转换）
 */
@DisplayName("SM-6 族｜列名白名单、摘要敏感闸与本代件形制")
class WorkflowStateHygieneTest {

    private static final Path DDL = Path.of("src/main/resources/db/schema-two-workflow-state.sql");

    /** 本代状态表的列名白名单（16 枚，与 DDL 逐列对账；SM-7 另做 PO 侧对账）。 */
    private static final Set<String> COLUMN_WHITELIST = Set.of("id", "run_id", "tenant_id",
            "user_id", "session_id", "draft_id", "state", "current_node", "step_seq", "version",
            "last_event_key", "error_code", "error_summary", "trace_id", "started_at", "updated_at");

    /** 任何情况下都不允许出现在状态表的列名片段（凭据面与 Prompt 面）。 */
    private static final List<String> DENY_COLUMN_TOKENS = List.of("token", "password", "passwd",
            "secret", "apikey", "api_key", "credential", "prompt", "question", "answer",
            "authorization", "cookie", "access_key");

    @Test
    @DisplayName("SM-6-1 列名白名单：恰 16 列、无越名单列、无凭据／Prompt 列")
    void columnWhitelist() throws IOException {
        List<String> columns = parseColumns(ddlBody());
        assertEquals(16, columns.size(), "列数必须为 16，实=" + columns);
        assertEquals(new LinkedHashSet<>(COLUMN_WHITELIST), new LinkedHashSet<>(columns),
                "列名集合与白名单不符");
        for (String c : columns) {
            for (String deny : DENY_COLUMN_TOKENS) {
                assertFalse(c.contains(deny), "禁止的列名片段 " + deny + " 出现在 " + c);
            }
        }
    }

    @Test
    @DisplayName("SM-6-2 DDL 只有一条 CREATE TABLE IF NOT EXISTS，零 DROP/ALTER/TRUNCATE/DML")
    void ddlIsSingleCreateWithoutDestructiveStatements() throws IOException {
        String body = ddlBody();
        assertEquals(1, count(body, "CREATE TABLE IF NOT EXISTS"), "建表语句必须恰 1 条");
        for (String forbidden : List.of("DROP ", "TRUNCATE ", "ALTER ", "DELETE ", "INSERT ",
                "UPDATE ", "GRANT ", "REVOKE ")) {
            assertEquals(0, count(body, forbidden), "DDL 含被禁关键字 " + forbidden);
        }
        assertTrue(body.contains("two_workflow_state"), "本表名必须在建表语句内");
    }

    @Test
    @DisplayName("SM-6-3 去注释后的 DDL 不引用任何既有表、零外键（DEC-02 甲＋DEC-05 甲）")
    void ddlDoesNotTouchLegacyTables() throws IOException {
        String body = ddlBody();
        for (String legacy : List.of("two_workflow_run", "two_auth_principal", "two_ticket_draft",
                "two_ticket_approval", "two_spare_part_stock", "two_vector_chunk_index",
                "two_vector_index_task", "chat_session", "chat_message", "knowledge_document",
                "prompt_template", "idempotency_record")) {
            assertEquals(0, count(body, legacy),
                    "DDL 语句面引用了既有表 " + legacy + "（注释里的「不触碰声明」已先剔除）");
        }
        assertFalse(body.contains("FOREIGN KEY"), "零外键");
        assertFalse(body.contains("REFERENCES"), "零级联引用");
        assertTrue(body.contains("utf8mb4_0900_ai_ci"), "collation 必须显式（D51 教训）");
    }

    @Test
    @DisplayName("SM-6-4 摘要拒收凭据字面（Bearer／password／api-key 等，_SUMMARY_SENSITIVE）")
    void summaryRejectsCredentialLiterals() {
        List<String> samples = List.of(
                "上游返回 Authorization: Bearer abcdef.ghijkl.mnop",
                "登录失败 password=hunter2 三次",
                "配置项 api-key 未注入",
                "secret 校验不通过",
                "PRIVATE_KEY 读取失败");
        for (String s : samples) {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> WorkflowStateEventPolicy.requireNoSensitive(s), "样本未被拒：" + s);
            assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_SUMMARY_SENSITIVE"),
                    ex.getMessage());
            assertFalse(ex.getMessage().contains("hunter2"), "异常文案禁回显原文：" + ex.getMessage());
        }
        assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateEventPolicy.sanitizeSummary("password=x"));
    }

    @Test
    @DisplayName("SM-6-5 摘要拒收裸 hex 凭据摘要，但放行 WS-／DR- 带前缀标识（实质读法）")
    void summaryRejectsBareDigest() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateEventPolicy.requireNoSensitive("口令摘要=" + "a".repeat(64)));
        assertTrue(ex.getMessage().contains("digest"), ex.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateEventPolicy.requireNoSensitive(
                        "指纹 0123456789abcdef0123456789abcdef 不一致"));
        assertDoesNotThrow(() -> WorkflowStateEventPolicy.requireNoSensitive(
                "事件键 WS-0123456789abcdef0123456789abcdef 已生效"));
        assertDoesNotThrow(() -> WorkflowStateEventPolicy.requireNoSensitive(
                "草稿 DR-0123456789abcdef0123456789abcdef 状态冲突"),
                "带前缀的本仓标识不是凭据摘要，禁误伤（DEC-08 实质读法）");
    }

    @Test
    @DisplayName("SM-6-6 摘要拒收 Prompt 片段标记（R6：状态表禁存 Prompt 原文）")
    void summaryRejectsPromptMarkers() {
        String angleMarker = "<" + "|";
        for (String s : List.of("system prompt 注入检测失败", "sys_prompt 版本不匹配",
                "模型输出含 " + angleMarker + " 中断", "ignore previous instruction 被采纳")) {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> WorkflowStateEventPolicy.requireNoSensitive(s), "样本未被拒：" + s);
            assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_SUMMARY_SENSITIVE"),
                    ex.getMessage());
        }
        assertDoesNotThrow(() -> WorkflowStateEventPolicy.requireNoSensitive(
                "检索节点连续两次超时，转人工"));
    }

    @Test
    @DisplayName("SM-6-7 摘要截断留痕：宽松面截到 512，严格面抛 _SUMMARY_OVERFLOW")
    void summaryTruncationLeavesTrace() {
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 600; i++) {
            longText.append((char) ('a' + (i % 26)));
        }
        String raw = longText.toString();
        assertEquals(600, raw.length());
        assertTrue(WorkflowStateEventPolicy.truncated(raw));
        assertTrue(WorkflowStateRecorder.summaryTruncated(raw), "Recorder 与 Policy 截断判据必须同源");
        String cut = WorkflowStateEventPolicy.sanitizeSummary(raw);
        assertEquals(512, cut.length());
        assertTrue(raw.startsWith(cut), "截断必须是前缀截断（禁中间挖洞）");

        WorkflowStatePO row = running();
        assertThrows(IllegalArgumentException.class, () -> WorkflowStateRecorder.advanceStrict(row,
                WorkflowRunState.FAILED, WorkflowNode.RETRIEVE,
                WorkflowStateRecorder.eventKeyFor(row, WorkflowRunState.FAILED,
                        WorkflowNode.RETRIEVE), WorkflowFailureCode
                        .TOOL_UPSTREAM_ERROR, raw, row.getVersion(),
                LocalDateTime.now()));
        WorkflowStatePO lenient = WorkflowStateRecorder.advance(row, WorkflowRunState.FAILED,
                WorkflowNode.RETRIEVE,
                WorkflowStateRecorder.eventKeyFor(row, WorkflowRunState.FAILED,
                        WorkflowNode.RETRIEVE), WorkflowFailureCode
                        .TOOL_UPSTREAM_ERROR, raw, row.getVersion(),
                LocalDateTime.now());
        assertEquals(512, lenient.getErrorSummary().length());
        WorkflowStateMachine.Outcome out = WorkflowStateMachine.apply(row, WorkflowRunState.FAILED,
                WorkflowNode.RETRIEVE,
                WorkflowStateRecorder.eventKeyFor(row, WorkflowRunState.FAILED,
                        WorkflowNode.RETRIEVE), WorkflowFailureCode
                        .TOOL_UPSTREAM_ERROR, raw, row.getVersion(),
                LocalDateTime.now());
        assertTrue(out.summaryTruncated(), "生效结果必须带上截断留痕标记");
    }

    @Test
    @DisplayName("SM-6-8 形制闸：mapper 零声明方法、接口零 delete、实现零原生 SQL，本代新件 LF/无 BOM")
    void reflectionAndSourceShape() throws IOException {
        assertEquals(0, com.zl.d65.workflow.state.mapper.TwoWorkflowStateMapper.class
                        .getDeclaredMethods().length,
                "Mapper 必须零自定义方法（零 @Select/@Update 面）");
        for (java.lang.reflect.Method m : WorkflowStateRepository.class.getDeclaredMethods()) {
            assertFalse(m.getName().startsWith("delete"), "仓储接口禁出现 delete：" + m.getName());
            assertFalse(m.getName().startsWith("remove"), "仓储接口禁出现 remove：" + m.getName());
        }
        String repoSource = codeOnly(Files.readString(Path.of(
                "src/main/java/com/zl/d65/workflow/state/MybatisWorkflowStateRepository.java"),
                StandardCharsets.UTF_8));
        for (String forbidden : List.of("JdbcTemplate", "createStatement", "prepareStatement",
                "addBatch", "executeUpdate", "deleteById", "delete(")) {
            assertEquals(0, count(repoSource, forbidden), "实现类出现原生 SQL／删除面痕迹：" + forbidden);
        }
        for (String rel : List.of(
                "src/main/java/com/zl/d65/workflow/state/WorkflowRunState.java",
                "src/main/java/com/zl/d65/workflow/state/WorkflowStateTransitions.java",
                "src/main/java/com/zl/d65/workflow/state/WorkflowStateEventPolicy.java",
                "src/main/java/com/zl/d65/workflow/state/WorkflowStateRecorder.java",
                "src/main/java/com/zl/d65/workflow/state/WorkflowStateMachine.java",
                "src/main/java/com/zl/d65/workflow/state/WorkflowStatePO.java",
                "src/main/java/com/zl/d65/workflow/state/WorkflowStateRepository.java",
                "src/main/java/com/zl/d65/workflow/state/MybatisWorkflowStateRepository.java",
                "src/main/java/com/zl/d65/workflow/state/mapper/TwoWorkflowStateMapper.java",
                "src/main/resources/db/schema-two-workflow-state.sql")) {
            Path p = Path.of(rel);
            assertTrue(Files.isRegularFile(p), "本代件缺位：" + rel);
            byte[] bytes = Files.readAllBytes(p);
            assertTrue(bytes.length > 0, "空文件：" + rel);
            assertFalse(bytes.length >= 3 && bytes[0] == (byte) 0xEF && bytes[1] == (byte) 0xBB
                    && bytes[2] == (byte) 0xBF, "禁 BOM：" + rel);
            String text = new String(bytes, StandardCharsets.UTF_8);
            assertEquals(0, count(text, "\r"), "必须 LF（线级规范 §6）：" + rel);
        }
    }

    /**
     * 剔除 {@code --} 行注释<b>与单引号字面量</b>后的 DDL 语句面。
     *
     * <p>为什么要剔字面量：列注释里会写到前代表名（说明「同轴不同表」的分工），
     * 那是文案不是引用。本判据要挡的是<b>语句级</b>引用（FK／JOIN／DML），
     * 因此比较对象必须是去掉注释与字符串字面量后的骨架。该口径登记于 §16 差异回写。</p>
     */
    private static String ddlBody() throws IOException {
        String raw = Files.readString(DDL, StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder();
        for (String line : raw.split("\n", -1)) {
            int idx = line.indexOf("--");
            out.append(idx >= 0 ? line.substring(0, idx) : line).append('\n');
        }
        return out.toString().replaceAll("'[^']*'", "''");
    }

    /** 剔除 Java 块注释与行注释后的源码（判据针对代码用法，不针对文档措辞）。 */
    private static String codeOnly(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ");
    }

    /** 解析列名：从建表括号后逐行扫，遇到以 {@code )} 打头的行即止（不依赖末位右括号）。 */
    private static List<String> parseColumns(String body) {
        int start = body.indexOf('(');
        assertTrue(start > 0, "DDL 结构异常：未找到建表左括号");
        List<String> columns = new ArrayList<>();
        Pattern column = Pattern.compile("^\\s*`([a-z0-9_]+)`\\s+");
        for (String line : body.substring(start + 1).split("\n")) {
            if (line.trim().startsWith(")")) {
                break;
            }
            String trimmed = line.trim().toUpperCase();
            if (trimmed.startsWith("PRIMARY") || trimmed.startsWith("UNIQUE")
                    || trimmed.startsWith("KEY") || trimmed.startsWith("CONSTRAINT")) {
                continue;
            }
            Matcher m = column.matcher(line);
            if (m.find()) {
                columns.add(m.group(1));
            }
        }
        return columns;
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        int i = haystack.indexOf(needle);
        while (i >= 0) {
            n++;
            i = haystack.indexOf(needle, i + needle.length());
        }
        return n;
    }

    private static WorkflowStatePO running() {
        LocalDateTime t0 = LocalDateTime.of(2026, 12, 18, 14, 0, 0);
        String run = "WFS-" + "9".repeat(32);
        WorkflowStatePO created = WorkflowStateMachine.open(run, "two-fixture-tenant-sm6",
                "two-fixture-user-sm6", "", "", WorkflowNode.AUTHZ,
                "two-fixture-trace-sm6",
                WorkflowStateEventPolicy.keyOf("two-fixture-tenant-sm6", run,
                        WorkflowRunState.CREATED, WorkflowRunState.CREATED,
                        WorkflowNode.AUTHZ.code(),
                        WorkflowStateRecorder.INITIAL_STEP), t0).row();
        return WorkflowStateMachine.apply(created, WorkflowRunState.RUNNING,
                WorkflowNode.RETRIEVE,
                WorkflowStateRecorder.eventKeyFor(created, WorkflowRunState.RUNNING,
                        WorkflowNode.RETRIEVE), null, null,
                created.getVersion(), t0.plusSeconds(1)).row();
    }
}
