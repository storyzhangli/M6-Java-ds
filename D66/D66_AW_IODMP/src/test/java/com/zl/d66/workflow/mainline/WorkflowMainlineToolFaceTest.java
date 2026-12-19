package com.zl.d66.workflow.mainline;

import com.fasterxml.jackson.databind.JsonNode;
import com.zl.d66.access.AuthContext;
import com.zl.d66.access.AuthContextHolder;
import com.zl.d66.mcp.CatalogMcpToolSpecFactory;
import com.zl.d66.tool.ToolCallContext;
import com.zl.d66.tool.ToolCatalog;
import com.zl.d66.tool.ToolDefinitionSpec;
import com.zl.d66.tool.ToolReasonCode;
import com.zl.d66.tool.ToolSurfaceFixture;
import com.zl.d66.tool.adapter.CatalogMainlineQueryAdapter;
import com.zl.d66.tool.port.MainlineQueryPort;
import com.zl.d66.tool.port.model.MainlineQueryArgs;
import com.zl.d66.tool.port.model.MainlineQueryView;
import com.zl.d66.tool.port.model.MainlineStepView;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ML-11 族｜第 9 枚目录工具 {@code query_workflow_mainline}（DEC-13 乙，非 boot）。
 *
 * <p><b>本族存在的理由</b>：DEC-13 乙 把"主链台账"从只落证据件升为对外可读面，
 * 而扩工具面是本仓最容易留下<b>静默不一致</b>的动作——契约（catalog）、权限矩阵、schema 原文、
 * MCP 暴露集、注解面五处必须同时改，任何一处漏改都不会编译失败，只会在运行期表现为
 * "装配期拒装"或"模型看到一张不存在的工具"。因此本族一律<b>从装载结果反查声明</b>：
 * 判据取 {@link ToolCatalog} 与 {@link ToolCatalog#matrixNode()} 的现读值，
 * 禁把 catalog 里的数字抄进断言（抄了就等于没对账）。</p>
 *
 * <p>行为臂用内存桩仓储（{@link StubRepository}）而非真库：本族证的是端口面语义
 * （截断、哨兵、租户门、会话对账），真库臂在 {@code WorkflowMainlineBootTest}（ML-B）与
 * {@code McpTransportCallFlowTest}（S42 真传输正向臂）各自在册，不在此重复。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
@DisplayName("ML-11 族｜第 9 枚只读工具的五面对账与端口语义")
class WorkflowMainlineToolFaceTest {

    private static final String TOOL = "query_workflow_mainline";

    private static final ToolCatalog CATALOG = ToolSurfaceFixture.loadCatalog();

    @AfterEach
    void signOut() {
        AuthContextHolder.clear();
    }

    // ==== 契约面 ====

    @Test
    @DisplayName("ML-11-1 catalog 装载现读＝9 枚且本枚在册，档位与副作用为只读零副作用")
    void toolIsRegisteredInLoadedCatalog() {
        assertEquals(9, CATALOG.names().size(),
                "统计口径：catalog.names() 现扫枚数（DEC-13 乙 后在册 9），实=" + CATALOG.names());
        ToolDefinitionSpec spec = CATALOG.get(TOOL);
        assertNotNull(spec, "本枚必须真被装载（只加 JSON 不改装配会在启动期炸，这里先静态钉）");
        assertEquals("MainlineQueryPort", spec.backingPort(), "端口名与适配器实现接口必须逐字一致");
        assertEquals(com.zl.d66.tool.ToolRiskLevel.R1_READONLY_STATIC, spec.riskLevel(),
                "R3/R4 会被 MCP 风险档闸在装配期拒装（CatalogMcpToolSpecFactory#supports）");
        assertEquals(com.zl.d66.tool.ToolSideEffect.NONE, spec.sideEffect());
        assertEquals(1, spec.maxResultItems(), "出参恒单枚视图");
        assertEquals(List.of("runId"), spec.requiredFields());
        assertEquals(List.of("runId", "sessionId", "limit"), spec.allowedFields());
        assertEquals(3000, spec.timeoutMillis());
        assertEquals("invoke." + TOOL, spec.auditAction());
        // 写面事实不受扩枚影响（在册唯一写面仍是 create_ticket_draft）
        assertEquals(Set.of("create_ticket_draft"), new java.util.HashSet<>(CATALOG.WRITE_ALLOWED_TOOLS));
        assertFalse(CATALOG.isWriteAdmitted(TOOL), "只读枚永不被判为写放行");
    }

    @Test
    @DisplayName("ML-11-2 可能码封闭：possibleReasonCodes 逐枚在 ToolReasonCode 值域内，且零越权档")
    void declaredReasonCodesAreOnAxis() {
        ToolDefinitionSpec spec = CATALOG.get(TOOL);
        List<ToolReasonCode> codes = spec.possibleReasonCodes();
        assertFalse(codes.isEmpty(), "本枚必须登记可达码（空登记＝虚账）");
        Set<String> universe = new LinkedHashSet<>();
        for (ToolReasonCode c : ToolReasonCode.values()) {
            universe.add(c.name());
        }
        for (ToolReasonCode c : codes) {
            assertTrue(universe.contains(c.name()), "登记了值域外码 " + c);
        }
        // 本枚无角色门、无写语义、同进程零外呼：三档结构上不可达，登记即虚账（同 assess 的在册口径）
        assertFalse(codes.contains(ToolReasonCode.TOOL_DENIED_ROLE), "本枚无 requireAdmin");
        assertFalse(codes.contains(ToolReasonCode.TOOL_SIDE_EFFECT_FORBIDDEN), "只读枚不得登记写拒码");
        assertFalse(codes.contains(ToolReasonCode.TOOL_TIMEOUT), "同进程单表读不登记超时码");
        assertFalse(codes.contains(ToolReasonCode.TOOL_UNKNOWN), "被调名固定为自身");
        assertEquals(Set.of("TOOL_OK", "TOOL_EMPTY", "TOOL_ARGS_INVALID", "TOOL_DENIED_SCOPE",
                "TOOL_DATA_UNAVAILABLE"),
                codes.stream().map(Enum::name).collect(java.util.stream.Collectors.toCollection(
                        LinkedHashSet::new)),
                "在册可达码集漂移，实=" + codes);
    }

    // ==== schema 面 ====

    @Test
    @DisplayName("ML-11-3 schema 原文：键集等入参白名单、additionalProperties=false、limit 上限等主链步数")
    void schemaMatchesContractFields() {
        JsonNode schema = CATALOG.schemaOf(TOOL);
        assertNotNull(schema, "classpath schema 必须可装载（ToolCatalogLoader 逐件计 sha，缺件即装载期炸）");
        assertFalse(schema.get("additionalProperties").asBoolean(),
                "白名单外字段必须被 schema 拒（否则身份注入走这里进来）");
        assertEquals("runId", schema.get("required").get(0).asText());
        assertEquals(1, schema.get("required").size());
        Set<String> props = new TreeSet<>();
        schema.get("properties").fieldNames().forEachRemaining(props::add);
        assertEquals(new TreeSet<>(CATALOG.get(TOOL).allowedFields()), props,
                "schema 属性集必须等入参白名单（在册不变量，禁两处各写一份）");
        assertEquals(8, schema.get("properties").get("limit").get("maximum").asInt(),
                "limit 上限必须等主链最大步数（8 节点），否则截断口径与账不一致");
        assertEquals(1, schema.get("properties").get("limit").get("minimum").asInt());
        assertEquals("^[A-Za-z0-9._:-]{1,64}$",
                schema.get("properties").get("runId").get("pattern").asText(),
                "runId 字符集必须与 MainlineRequest.newRunId 的 WFS- 形态兼容（含短横线）");
        // 版本轴由装载结果实读，禁硬编码字面量
        assertEquals(CATALOG.catalogVersion(), TOOL_VERSION_FROM_CATALOG(),
                "catalog 根版本与条目版本必须同源");
    }

    private static String TOOL_VERSION_FROM_CATALOG() {
        return CATALOG.get(TOOL).catalogVersion();
    }

    @Test
    @DisplayName("ML-11-4 描述三处逐字：@Tool 常量＝catalog 条目＝schema description（在册纪律）")
    void descriptionIsVerbatimInThreePlaces() {
        String fromCatalog = CATALOG.get(TOOL).description();
        assertEquals(CatalogMainlineQueryAdapter.DESCRIPTION, fromCatalog,
                "@Tool 面与契约面描述漂移＝模型看到的说明与真实行为脱钩");
        assertEquals(CatalogMainlineQueryAdapter.DESCRIPTION,
                CATALOG.schemaOf(TOOL).get("description").asText(),
                "schema 描述与契约面漂移");
        assertTrue(fromCatalog.contains("何时用") && fromCatalog.contains("何时不该用"),
                "在册描述形制必须含双向时机说明（同八枚前代口径）");
        assertTrue(fromCatalog.contains("不返回任何提示词原文"),
                "R6 承诺必须写进对外描述，而不只写在实现注释里");
    }

    // ==== 权限矩阵面 ====

    @Test
    @DisplayName("ML-11-5 矩阵行在册且行数等 catalog 枚数；allowed/forbidden 码集互斥且全在值域")
    void matrixRowIsConsistent() {
        JsonNode matrix = CATALOG.matrixNode();
        assertNotNull(matrix, "矩阵不可装载则本例无意义");
        JsonNode rows = matrix.get("rows");
        assertEquals(CATALOG.names().size(), rows.size(),
                "统计口径：矩阵行数必须等 catalog 枚数（现读对账），实 rows=" + rows.size()
                        + " names=" + CATALOG.names().size());
        JsonNode row = null;
        for (JsonNode r : rows) {
            if (TOOL.equals(r.get("toolName").asText())) {
                row = r;
                break;
            }
        }
        assertNotNull(row, "矩阵缺本枚行＝权限面与契约面分家");
        assertEquals("R1_READONLY_STATIC", row.get("riskLevel").asText());
        assertEquals("NONE", row.get("sideEffect").asText());
        Set<String> allowed = new LinkedHashSet<>();
        row.get("allowedResultCodes").forEach(n -> allowed.add(n.asText()));
        Set<String> forbidden = new LinkedHashSet<>();
        row.get("forbiddenResultCodes").forEach(n -> forbidden.add(n.asText()));
        assertTrue(java.util.Collections.disjoint(allowed, forbidden),
                "同码既 allowed 又 forbidden＝矩阵自相矛盾：" + allowed + " / " + forbidden);
        Set<String> universe = new LinkedHashSet<>();
        for (ToolReasonCode c : ToolReasonCode.values()) {
            universe.add(c.name());
        }
        assertTrue(universe.containsAll(allowed), "矩阵登记了值域外码");
        assertTrue(universe.containsAll(forbidden), "矩阵登记了值域外禁码");
        // 本枚确有行侧数据：矩阵必须声明租户轴，禁沿用 assess 的「无数据轴」文案
        String scopeAxes = row.get("scopeAxes").asText();
        assertTrue(scopeAxes.contains("tenant_id"), "本枚必须声明租户轴，实=" + scopeAxes);
        // 判据取 assess 行的独有表述而非泛化词：行侧读面若抄成「不参与判定」，等于声明零裁剪轴
        assertFalse(scopeAxes.contains("不参与判定"),
                "行侧读面不得沿用 assess 的「三轴均不参与判定」文案（那是对全局契约面的声明）");
        assertTrue(row.get("crossTenantHandling").asText().contains("TOOL_DENIED_SCOPE"),
                "跨租户处置必须写明落码（在册映射 AUTH_FORBIDDEN→TOOL_DENIED_SCOPE）");
        // 禁字段列必须含身份自述位与内容位（防入参注入身份/防把内容读出来）
        Set<String> forbiddenFields = new LinkedHashSet<>();
        row.get("forbiddenFields").forEach(n -> forbiddenFields.add(n.asText()));
        assertTrue(forbiddenFields.containsAll(List.of("tenantId", "userId", "role", "prompt")),
                "禁字段集缺项，实=" + forbiddenFields);
    }

    // ==== MCP 暴露面 ====

    @Test
    @DisplayName("ML-11-6 MCP 暴露集封闭：8 枚含本枚、零写面、且每枚都在 catalog 在册")
    void mcpExposureSurfaceIsClosed() {
        Set<String> exposed = CatalogMcpToolSpecFactory.EXPOSED_TOOLS;
        assertEquals(8, exposed.size(),
                "统计口径：EXPOSED_TOOLS 现读枚数（DEC-09 乙 第 7 枚＋DEC-13 乙 第 8 枚），实=" + exposed);
        assertTrue(exposed.contains(TOOL), "本枚必须进 MCP 面，否则 DEC-13 乙 落空");
        assertFalse(exposed.contains("create_ticket_draft"), "写面绝不可出现在 MCP 面");
        for (String name : exposed) {
            assertNotNull(CATALOG.get(name), "MCP 暴露了 catalog 里没有的名字：" + name);
        }
        assertEquals(new TreeSet<>(List.of("assess_request_risk", "get_device_status",
                        "get_spare_part_stock", "get_ticket_detail", "query_spare_part",
                        "query_ticket", "query_workflow_mainline", "search_fault_manual")),
                new TreeSet<>(exposed), "MCP 暴露名集与在册判定集不符");
    }

    // ==== 端口行为面（内存桩仓储）====

    @Test
    @DisplayName("ML-11-7 正向映射：8 步行逐列搬运，三轴原样透传且步序升序")
    void happyPathMapsColumnsWithoutJudgement() {
        StubRepository repo = new StubRepository(rows("t-d66-a", 8));
        CatalogMainlineQueryAdapter port = new CatalogMainlineQueryAdapter(repo);
        MainlineQueryView v = only(port.queryMainline(new MainlineQueryArgs("WFS-abc", null, null),
                ctx("t-d66-a")));
        assertEquals("WFS-abc", v.runId());
        assertEquals(8, v.stepCount());
        assertEquals(8, v.returnedCount());
        assertFalse(v.truncated());
        for (int i = 0; i < v.steps().size(); i++) {
            MainlineStepView s = v.steps().get(i);
            assertEquals(i + 1, s.stepSeq(), "步序必须 1 起升序（账侧 uk run_seq 同口径）");
            assertEquals("N" + (i + 1), s.nodeCode(), "节点码必须原样透传，禁在端口重算");
            assertEquals("VALIDATE", s.phaseCode());
            assertEquals("ANSWERED", s.stageCode());
            assertEquals("ANSWER", s.verdictCode());
            assertEquals("", s.failureCode(), "无失败必须落空串（与库默认值同口径，禁伪成码）");
            assertEquals(10 + i, s.inputChars());
            assertEquals(5L, s.elapsedMillis(), "startedAt/finishedAt 齐备时按差值现算");
        }
        assertEquals(1, repo.findCalls, "端口面只允许调 findByRunId 一次（无 N+1 读）");
        assertEquals(0, repo.appendCalls + repo.countCalls, "只读端口不得触写面与计数面");
    }

    @Test
    @DisplayName("ML-11-8 截断与哨兵：limit 截断置 truncated，缺时间戳落 ELAPSED_UNKNOWN 而非 0")
    void truncationAndSentinels() {
        StubRepository repo = new StubRepository(rows("t-d66-a", 8));
        CatalogMainlineQueryAdapter port = new CatalogMainlineQueryAdapter(repo);
        MainlineQueryView v = only(port.queryMainline(new MainlineQueryArgs("WFS-abc", null, 3),
                ctx("t-d66-a")));
        assertEquals(8, v.stepCount(), "总步数必须是账上全量，不得被 limit 改写");
        assertEquals(3, v.returnedCount());
        assertTrue(v.truncated(), "total>returned 必须置截断位（否则调用方无法区分短链与截断）");

        List<MainlineStepPO> noEnd = new ArrayList<>();
        MainlineStepPO po = row(1, "t-d66-a", "s-1");
        po.setFinishedAt(null);
        noEnd.add(po);
        MainlineQueryView v2 = only(new CatalogMainlineQueryAdapter(new StubRepository(noEnd))
                .queryMainline(new MainlineQueryArgs("WFS-abc", null, null), ctx("t-d66-a")));
        assertEquals(MainlineStepView.ELAPSED_UNKNOWN, v2.steps().get(0).elapsedMillis(),
                "缺时间戳落未知哨兵，落 0 会被读成瞬时完成");
        assertEquals(1, v2.stepCount());
        assertFalse(v2.truncated());
    }

    @Test
    @DisplayName("ML-11-9 空账三形制：未登记 run、空白 runId、会话对账不一致均返回 stepCount=0 单枚")
    void emptyViewsAreSingleAndHonest() {
        CatalogMainlineQueryAdapter port = new CatalogMainlineQueryAdapter(
                new StubRepository(rows("t-d66-a", 4)));
        MainlineQueryView unknown = only(port.queryMainline(
                new MainlineQueryArgs("WFS-never-written", null, null), ctx("t-d66-a")));
        assertEquals(0, unknown.stepCount());
        assertEquals(0, unknown.returnedCount());
        assertFalse(unknown.truncated());
        assertNull(unknown.sessionMatched(), "未报 sessionId 时必须为 null（伪成 true 即谎报对账通过）");

        List<MainlineQueryView> blank = port.queryMainline(new MainlineQueryArgs("   ", null, null),
                ctx("t-d66-a"));
        assertEquals(1, blank.size(), "空白入参也必须返回单枚空视图（禁返回空列表——会被判 TOOL_EMPTY 混淆）");
        assertEquals(0, blank.get(0).stepCount());

        MainlineQueryView mismatched = only(port.queryMainline(
                new MainlineQueryArgs("WFS-abc", "other-session", null), ctx("t-d66-a")));
        assertEquals(0, mismatched.stepCount(), "会话对账不一致必须整链丢弃");
        assertEquals(Boolean.FALSE, mismatched.sessionMatched());
    }

    @Test
    @DisplayName("ML-11-10 租户硬边界：异租户抛 AUTH_FORBIDDEN（service 映射 TOOL_DENIED_SCOPE），同租户放行")
    void tenantBoundaryIsEnforced() {
        StubRepository repo = new StubRepository(rows("t-d66-a", 2));
        CatalogMainlineQueryAdapter port = new CatalogMainlineQueryAdapter(repo);
        com.zl.d66.knowledge.retrieval.RetrievalException ex =
                assertThrows(com.zl.d66.knowledge.retrieval.RetrievalException.class,
                        () -> port.queryMainline(new MainlineQueryArgs("WFS-abc", null, null),
                                ctx("t-d66-b")),
                        "跨租户读别人的链必须拒");
        assertEquals("AUTH_FORBIDDEN", ex.getErrorCode(),
                "错误码必须是 service 在册映射位（映射到 TOOL_DENIED_SCOPE），禁自造");
        // 无 ctx（app.access.enabled=false 的本地形态）不核验：唯一边界是 run_id 随机性，逐字登记在矩阵
        MainlineQueryView noCtx = only(port.queryMainline(new MainlineQueryArgs("WFS-abc", null, null),
                null));
        assertEquals(2, noCtx.stepCount(), "ctx 缺席时不改判（在册处置），本例同时钉住该行为不外溢");
        // @Tool 平铺面走 ThreadLocal 快照：未登录即等价 ctx 缺席臂
        MainlineQueryView viaTool = port.queryWorkflowMainlineTool("WFS-abc", null, null).get(0);
        assertEquals(2, viaTool.stepCount());
        // 登录后走 ctx 面：同租户必须放行
        AuthContextHolder.restore(new AuthContext("u-1", "t-d66-a", "d-1", Set.of(), "ADMIN"));
        assertEquals(2, port.queryWorkflowMainlineTool("WFS-abc", null, null).get(0).stepCount());
        AuthContextHolder.clear();
        AuthContextHolder.restore(new AuthContext("u-2", "t-d66-b", "d-2", Set.of(), "ADMIN"));
        assertThrows(com.zl.d66.knowledge.retrieval.RetrievalException.class,
                () -> port.queryWorkflowMainlineTool("WFS-abc", null, null),
                "平铺面必须与双参面同判（否则 @Tool 直调成为越权旁路）");
    }

    @Test
    @DisplayName("ML-11-11 端口零判定分支：源码只调 findByRunId，SQL 面零出现，结论轴不重算")
    void adapterSourceHasNoSecondAuthority() {
        String src = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d66/tool/adapter/CatalogMainlineQueryAdapter.java");
        String code = src.replaceAll("(?s)/\\*.*?\\*/", " ");
        List<String> lines = new ArrayList<>();
        for (String line : code.split("\n", -1)) {
            int idx = line.indexOf("//");
            lines.add(idx >= 0 ? line.substring(0, idx) : line);
        }
        String flat = String.join("\n", lines);
        assertEquals(1, ToolSurfaceFixture.count(flat, "repository\\.findByRunId\\("),
                "端口必须只经 findByRunId 单点取账（调 countBy* 即另开判定路径）");
        assertEquals(0, ToolSurfaceFixture.count(flat, "repository\\.(append|countBy)"),
                "只读端口零写面零计数面调用");
        for (String sql : List.of("SELECT", "INSERT", "UPDATE", "DELETE", "two_mainline_step")) {
            assertEquals(0, ToolSurfaceFixture.count(flat.toUpperCase(Locale.ROOT), sql),
                    "端口出现 SQL 或表名＝绕过仓储抽象：" + sql);
        }
        // 判定分支唯一（租户门）：其它位置不得再出现 stage/verdict 的判定
        assertEquals(0, ToolSurfaceFixture.count(flat, "MainlineOutcome"),
                "端口不得引用结果轴（读账面重算结论即第二套权威）");
        assertEquals(0, ToolSurfaceFixture.count(flat, "WorkflowStateMachine"),
                "端口不得推进状态轴（只读承诺的源码级证明）");
        assertTrue(flat.contains("MainlineStepPO"), "端口必须逐列搬运 PO，而不是重取其它数据源");
        assertTrue(flat.contains("implements MainlineQueryPort")
                        || MainlineQueryPort.class.isAssignableFrom(CatalogMainlineQueryAdapter.class),
                "端口接口实现关系必须在册（装配 executors 依赖具体类型）");
    }

    @Test
    @DisplayName("ML-11-12 视图不变量自证：三恒等式违反即抛，敏感列名零出现")
    void viewInvariantsRejectInconsistentShapes() {
        IllegalStateException off = assertThrows(IllegalStateException.class,
                () -> new MainlineQueryView("WFS-abc", 8, 3, false, steps(3), null),
                "total=8 returned=3 却未置截断位，必须拒（否则短链与截断不可分）");
        assertTrue(off.getMessage().startsWith("ML_VIEW_TRUNCATED_OFF_AXIS"), off.getMessage());

        IllegalStateException off2 = assertThrows(IllegalStateException.class,
                () -> new MainlineQueryView("WFS-abc", 8, 4, true, steps(3), null),
                "returnedCount 与 steps 长度不符即视图自证失效");
        assertTrue(off2.getMessage().startsWith("ML_VIEW_RETURNED_COUNT_OFF"), off2.getMessage());
        IllegalStateException off3 = assertThrows(IllegalStateException.class,
                () -> new MainlineQueryView("WFS-abc", 1, 2, false, steps(2), null),
                "total < returned 是不可能形状，必须抛");
        assertTrue(off3.getMessage().startsWith("ML_VIEW_COUNT_INVERSE"), off3.getMessage());

        // 出参字段名＝敏感面最后一道闸：禁内容位
        List<String> fieldNames = new ArrayList<>();
        for (var c : MainlineStepView.class.getRecordComponents()) {
            fieldNames.add(c.getName().toLowerCase(Locale.ROOT));
        }
        for (String deny : List.of("prompt", "question", "answer", "content", "token", "secret")) {
            for (String f : fieldNames) {
                assertFalse(f.contains(deny), "出参出现敏感槽位 " + deny + "（列＝" + f + "）");
            }
        }
        assertTrue(fieldNames.contains("inputchars"), "输入只允许以字符数承载（R6 正证）");
        assertEquals(8, MainlineStepView.class.getRecordComponents().length,
                "统计口径：单步行出参组件数在册 8，现算防无声加列");
    }

    private static void assertNull(Object value, String message) {
        org.junit.jupiter.api.Assertions.assertNull(value, message);
    }

    // ==== 支撑 ====

    private static MainlineQueryView only(List<MainlineQueryView> out) {
        assertEquals(1, out.size(), "出参恒单枚（maxResultItems=1），实=" + out.size());
        return out.get(0);
    }

    private static List<MainlineStepView> steps(int n) {
        List<MainlineStepView> out = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            out.add(new MainlineStepView(i, "N" + i, "VALIDATE", "ANSWERED", "ANSWER", "", 1, 1L));
        }
        return out;
    }

    private static ToolCallContext ctx(String tenantId) {
        return new ToolCallContext("trace-1", "u-1", tenantId, "USER",
                null, "req-1", Instant.now());
    }

    /** 造 n 步账：步序 1 起，节点码 N{i}，阶段/结论/裁决三轴固定，耗时恒 5ms。 */
    private static List<MainlineStepPO> rows(String tenant, int n) {
        List<MainlineStepPO> out = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            MainlineStepPO po = row(i, tenant, "two-fixture-session");
            po.setNodeCode("N" + i);
            out.add(po);
        }
        return out;
    }

    private static MainlineStepPO row(int seq, String tenant, String session) {
        MainlineStepPO po = new MainlineStepPO();
        po.setId((long) seq);
        po.setRunId("WFS-abc");
        po.setTenantId(tenant);
        po.setSessionId(session);
        po.setTraceId("trace-1");
        po.setStepSeq(seq);
        po.setNodeCode("N" + seq);
        po.setPhaseCode("VALIDATE");
        po.setStageCode("ANSWERED");
        po.setVerdictCode("ANSWER");
        po.setFailureCode("");
        po.setInputChars(10 + seq - 1);
        po.setStartedAt(LocalDateTime.of(2026, 12, 19, 10, 0, 0));
        po.setFinishedAt(LocalDateTime.of(2026, 12, 19, 10, 0, 0, 5_000_000));
        return po;
    }

    /** 端口面桩仓储：只实现接口四法，并计数被调面（零 Mockito，同 ML-9 纪律）。 */
    private static final class StubRepository implements MainlineStepRepository {
        private final List<MainlineStepPO> rows;
        private int findCalls;
        private int appendCalls;
        private int countCalls;

        StubRepository(List<MainlineStepPO> rows) {
            this.rows = rows;
        }

        @Override
        public int append(MainlineStepPO row) {
            appendCalls++;
            return 1;
        }

        @Override
        public List<MainlineStepPO> findByRunId(String runId) {
            findCalls++;
            List<MainlineStepPO> out = new ArrayList<>();
            for (MainlineStepPO po : rows) {
                if (po.getRunId().equals(runId)) {
                    out.add(po);
                }
            }
            return out;
        }

        @Override
        public long countByRunId(String runId) {
            countCalls++;
            return rows.size();
        }

        @Override
        public long countByTenant(String tenantId) {
            countCalls++;
            return rows.size();
        }
    }
}
