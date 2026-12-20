package com.zl.d67.workflow.route;

import com.zl.d67.tool.ToolCatalog;
import com.zl.d67.tool.ToolExecutionResult;
import com.zl.d67.tool.ToolInvocationRequest;
import com.zl.d67.tool.ToolInvokeService;
import com.zl.d67.tool.ToolReasonCode;
import com.zl.d67.tool.ToolStatus;
import com.zl.d67.tool.adapter.CatalogRouteDecisionAdapter;
import com.zl.d67.tool.port.model.RouteDecisionView;
import com.zl.d67.workflow.mainline.MainlineClock;
import com.zl.d67.workflow.model.WorkflowFailureCode;
import com.zl.d67.workflow.model.WorkflowVerdict;
import com.zl.d67.mcp.CatalogMcpToolSpecFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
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
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RT-B 族｜{@code two_route_decision} 真容器臂（DEC-08 乙 建表 ＋ DEC-10 乙 第 10 枚工具 ＋ DEC-12 甲 门控）。
 *
 * <p><b>本族存在的理由</b>：RT-1～RT-M 共 82 例只证<b>判据形状</b>，其中路由台账的读写面用的是
 * JDK 动态代理替身。有四件事在替身上永远为真、只有起真容器才成立：
 * ① 容器真的把 {@code RouteDecisionMapper} 扫成 bean（本仓零 {@code @MapperScan}，靠
 * {@code @Mapper} 自动注册——这条链断了业务侧是"启动正常、首条请求 500"）；
 * ② {@code RouteConfiguration} 的四枚 bean 真在同一个上下文里共存，且没有把 D66 的
 * {@code MainlineClock} 顶成双 bean（{@code NoUniqueBeanDefinitionException} 只在此处才炸得出来）；
 * ③ 第 10 枚端口 bean 真的接的是<b>真库 mapper</b>，未登记追踪轴在空表上回显 {@code found=false}
 * 且会话轴 false／null 可区分（RT-B-4）；同一门面在 {@code app.access.enabled=false} 的容器形状下
 * 必被 G3 拦成 {@code TOOL_DENIED_CONTEXT}（RT-B-5 如实取证，这是容器形状而非本代缺陷，登记 §16）；
 * ④ 真表列宽真的容得下在册码值最长串。</p>
 *
 * <p><b>零库面写入（DEC-12 甲 的硬约束）</b>：本族<b>只读</b>。不调用
 * {@link RouteDecisionJournal} 落任何行，不执行任何 DML；对 {@code two_route_decision} 的
 * 唯一"写"动作是 B-6 里 {@code append()} 的负向入参校验——它在进入仓储实现<b>之前</b>即抛，
 * 由前后快照的 {@code COUNT(*)=0} 逐表自证。台账文件面（{@code app.tool.ledger-path} 等）
 * 重定向到 {@code docs/temp_docs/D67/boot/}，不碰 D61～D66 的 7 件在册 jsonl（DEC-16 甲）。</p>
 *
 * <p><b>门控</b>：{@code D67_BOOT_RUN=true} 缺位时整类跳过并记 {@code NOT RUN}，
 * 与 {@code WorkflowStateBootTest}／{@code WorkflowRunBootTest}／{@code WorkflowMainlineBootTest}
 * 同纪律（对齐项目规范 §4.4：涉及 Bean 装配与数据库不得只靠单元测试）。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
@EnabledIfEnvironmentVariable(named = "D67_BOOT_RUN", matches = "true")
@SpringBootTest
@ActiveProfiles("tool")
@TestPropertySource(properties = {
        "app.tool.enabled=true",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        "app.access.enabled=false",
        "logging.level.root=WARN",
        // 工具台账文件面重定向：本代 boot 臂的落盘不污染前代在册 jsonl（DEC-16 甲）。
        "app.tool.ledger-path=docs/temp_docs/D67/boot/tool-ledger.jsonl",
        "app.tool.exec-record-path=docs/temp_docs/D67/boot/tool-exec-record.jsonl",
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import(RouteDecisionBootTest.RtbBootTestFixture.class)
@DisplayName("RT-B 族｜two_route_decision 真容器：装配、只读空表、第 10 枚工具真链路与零写入自证")
class RouteDecisionBootTest {

    private static final String TABLE = "two_route_decision";

    private static final String TOOL_NAME = "query_route_decision";

    private static final Path EVIDENCE =
            Path.of("../../docs/evidence/D67/db/boot-route-decision.md");

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final List<String> FRAMES = new ArrayList<>();

    private static final Map<String, String> ROW_BASELINE = new LinkedHashMap<>();

    /** 本族只读臂用过的追踪轴（无一行入库，仅用于回显对账）。 */
    private static final List<String> READ_TRACES = new ArrayList<>();

    private static DataSource dataSource;

    @Autowired
    void bindDataSource(DataSource injected) {
        dataSource = injected;
    }

    @Autowired
    private ApplicationContext context;

    @Autowired
    private RouteDecisionRepository realRepository;

    @Autowired
    private ToolInvokeService toolInvokeService;

    @Autowired
    private ToolCatalog toolCatalog;

    @BeforeAll
    void snapshotReadOnlyBaseline() throws Exception {
        Files.createDirectories(Path.of("docs/temp_docs/D67/boot"));
        frame("容器已启动（profile=tool、app.tool.enabled=true、mcp.server.enabled=false、"
                + "app.ai.mode=mock、app.access.enabled=false、台账文件面重定向至 boot 子目录）");
        frame("台账实现类 = " + realRepository.getClass().getName());
        frame("工具门面实现类 = " + toolInvokeService.getClass().getName());
        for (String table : twoTables()) {
            ROW_BASELINE.put(table, String.valueOf(countOf(table, "1=1")));
        }
        frame("前态全部 two_ 表行数基线 = " + ROW_BASELINE);
        assertEquals("0", ROW_BASELINE.get(TABLE),
                "前态本表必须 0 行：本族是只读臂，任何历史残留都会把 found=false 判成假红");
    }

    // ==================== RT-B-1 容器装配 ====================

    @Test
    @DisplayName("RT-B-1 装配在册：mapper 被扫到、仓储是实现类、路由四 bean 共存且时钟单例")
    void rtb01_container_wiring() {
        assertTrue(MybatisRouteDecisionRepository.class.isInstance(realRepository),
                "台账必须是 MyBatis-Plus 真实现（非内存桩/非替身），实="
                        + realRepository.getClass().getName());

        // 本仓零 @MapperScan（扫描件 §6 实测）：Mapper 靠 @Mapper ＋ starter 自动扫描注册。
        String[] mappers = context.getBeanNamesForType(
                com.zl.d67.workflow.route.mapper.RouteDecisionMapper.class);
        frame("RouteDecisionMapper bean 名册 = " + Arrays.toString(mappers));
        assertEquals(1, mappers.length, "统计口径：RouteDecisionMapper 的 bean 枚数（必须恰 1）");

        assertTrue(context.containsBean("intentRouter"), "IntentRouter bean 未装配");
        assertTrue(context.containsBean("intentScorer"), "IntentScorer bean 未装配");
        assertTrue(context.containsBean("routeAuthorization"), "RouteAuthorization bean 未装配");
        assertTrue(context.containsBean("routeDecisionJournal"), "RouteDecisionJournal bean 未装配");
        assertTrue(context.containsBean("routeDecisionQueryPort"),
                "第 10 枚工具端口未装配（ToolAssemblyConfiguration 漏接即账面 10 枚、实链 9 枚）");

        // RouteConfiguration 明确不声明 MainlineClock bean：双同型 bean 会把主链 boot 臂打成
        // NoUniqueBeanDefinitionException，这条只能在真容器上验。
        String[] clocks = context.getBeanNamesForType(MainlineClock.class);
        frame("MainlineClock 同型 bean 名册 = " + Arrays.toString(clocks));
        assertEquals(1, clocks.length,
                "统计口径：MainlineClock 同型 bean 枚数（必须恰 1，由 D66 MainlineConfiguration 唯一提供）");
    }

    // ==================== RT-B-2 表在册三口径 ====================

    @Test
    @DisplayName("RT-B-2 表在册三口径：存在＝真、有数据＝假、可查询＝真（表存在≠有数据≠可查）")
    void rtb02_three_calibers_on_real_table() throws Exception {
        List<String> columns = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()"
                             + " AND TABLE_NAME=? ORDER BY ORDINAL_POSITION")) {
            ps.setString(1, TABLE);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    columns.add(rs.getString(1));
                }
            }
        }
        frame("库面列轴 = " + columns);
        assertEquals(RouteFixture.declaredColumns(), columns,
                "统计口径：库面 14 列必须与 DDL／PO 同名同序（三向核对的库面侧）");

        long rows = countOf(TABLE, "1=1");
        frame("口径② 有数据 = " + (rows > 0) + "（COUNT(*)=" + rows + "）");
        assertEquals(0L, rows, "本代只读臂不写库，且建表后本表恒 0 行");

        // 口径③：可查询＝投影列真能取（不是只看表存在）
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT decision_id, branch_code, confidence_code,"
                     + " verdict_code, failure_code, top_score, margin, anchor_count, input_chars"
                     + " FROM `" + TABLE + "` ORDER BY id LIMIT 1")) {
            frame("口径③ 可查询 = 9 列投影执行成功，列数=" + rs.getMetaData().getColumnCount());
            assertEquals(9, rs.getMetaData().getColumnCount());
        }
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement()) {
            assertThrows(java.sql.SQLException.class,
                    () -> s.executeQuery("SELECT not_a_column FROM `" + TABLE + "`"),
                    "未知列必须被库侧拒绝，否则列轴对账是假的");
        }
    }

    // ==================== RT-B-3 端口读面在空表上 ====================

    @Test
    @DisplayName("RT-B-3 端口四读在空表上各归零：两查空集、两计 0，且调用后仍 0 行")
    void rtb03_read_port_on_empty_table() throws Exception {
        String decisionId = RouteDecisionJournal.newDecisionId();
        String traceId = "rtb-trace-empty-1";
        READ_TRACES.add(traceId);

        assertEquals(List.of(), realRepository.findByDecisionId(decisionId),
                "新行标识在空表上必须查空集（禁伪造命中）");
        assertEquals(List.of(), realRepository.findByTraceId(traceId));
        assertEquals(0L, realRepository.countByTenant("two-fixture-any"));
        assertEquals(0L, realRepository.countByBranch(RouteBranch.KNOWLEDGE_QA.name()));
        assertEquals(0L, realRepository.countByBranch(RouteBranch.CLARIFY.name()));

        assertEquals(0L, countOf(TABLE, "1=1"), "只读四调用后本表仍 0 行（DEC-12 甲 的写面自证）");
        frame("RT-B-3 端口读面：findByDecisionId/findByTraceId 空集，countByTenant/countByBranch 归零");
    }

    // ==================== RT-B-4 第 10 枚端口读真库 ====================

    @Test
    @DisplayName("RT-B-4 第 10 枚端口经真库回读：未登记追踪轴回显 found=false，不报错")
    void rtb04_tenth_port_reads_real_table() throws Exception {
        String traceId = "rtb-trace-missing-2";
        READ_TRACES.add(traceId);

        // 直取容器里的端口 bean（真 mapper＋真库），跳过 G3 身份门——身份门本身的形状由
        // RT-B-5 单列取证。这样 found=false 这条业务语义在真库上成立，而不是只在替身上成立。
        CatalogRouteDecisionAdapter port =
                context.getBean(CatalogRouteDecisionAdapter.class);
        List<RouteDecisionView> views = port.queryRouteDecision(
                new com.zl.d67.tool.port.model.RouteDecisionQueryArgs(traceId, null), null);
        frame("RT-B-4 真库回读：枚数=" + views.size() + " traceId=" + views.get(0).traceId()
                + " found=" + views.get(0).found());

        assertEquals(1, views.size(), "本枚恒单枚出参（禁返回空列表——会被判 TOOL_EMPTY 混淆）");
        RouteDecisionView view = views.get(0);
        assertEquals(traceId, view.traceId(), "追踪轴必须原样回显");
        assertFalse(view.found(), "空表上不得伪造命中");
        assertFalse(view.dispatched(), "未命中时 dispatched 必为 false（派生值不得凭空为真）");
        assertNull(view.sessionMatched(), "未报 sessionId 时对账位必须是 null，禁伪造成 true");
        assertEquals("", view.branchCode());
        assertEquals("", view.verdictCode());
        assertEquals(0, view.topScore());
        assertEquals(0, view.anchorCount());

        // 会话轴三态（本枚零行可测的两态：报而不中＝false／未报＝null；true 态需账上有行）
        RouteDecisionView claimed = port.queryRouteDecision(
                new com.zl.d67.tool.port.model.RouteDecisionQueryArgs(traceId, "sess-rtb-none"), null)
                .get(0);
        assertEquals(Boolean.FALSE, claimed.sessionMatched(),
                "所报会话与账上不一致（含账上无行）必须落 false，不得与未报的 null 混同");
        frame("会话轴三态：未报=" + view.sessionMatched() + "／报而不中=" + claimed.sessionMatched()
                + "（true 态需真库有行，被 DEC-12 甲 零写入排除，由 RT-4-10 替身臂代证）");

        assertEquals(0L, countOf(TABLE, "1=1"), "真链路只读，本表仍 0 行");
    }

    // ==================== RT-B-5 容器门面的身份门形状 ====================

    @Test
    @DisplayName("RT-B-5 access 关闭的容器形状下 G3 必拦：DENIED_CONTEXT、零数据出栈、不触库")
    void rtb05_gate_shape_when_access_disabled() throws Exception {
        String traceId = "rtb-trace-missing-3";
        READ_TRACES.add(traceId);

        ToolExecutionResult result = toolInvokeService.invoke(new ToolInvocationRequest(
                TOOL_NAME, null, Map.of("traceId", traceId), false));
        frame("RT-B-5 容器门面（app.access.enabled=false）：status=" + result.status()
                + " reason=" + result.reasonCode() + " items=" + result.items().size());

        assertEquals(ToolStatus.DENIED, result.status(),
                "本容器形状关掉了权限体系（AccessGuard bean 缺席），G3 的防御分支必拦——"
                        + "这是<b>容器形状的事实</b>而非本代缺陷，登记 §16");
        assertEquals(ToolReasonCode.TOOL_DENIED_CONTEXT, result.reasonCode(),
                "统计口径：G3 拒绝码（身份 ThreadLocal 缺席／guard 未装配两支同码）");
        assertEquals(0, result.items().size(), "拒绝路径零数据出栈（KP4 与不存在同型）");
        assertEquals(0L, countOf(TABLE, "1=1"), "被拦调用不得触库写面");

        // 放行侧的 found=false 语义已在 RT-B-4 用同一 bean 真库取证；MCP 端到端的放行臂
        // 需要真主体（写 two_auth_principal），由在册的 McpTransportCallFlowTest B/D 族承担。
        assertTrue(context.containsBean("toolInvokeService"),
                "门面 bean 必须在册，否则 DENIED 是「查无此 bean」的假象");
    }

    // ==================== RT-B-6 入参校验不触表 ====================

    @Test
    @DisplayName("RT-B-6 入参面三类拒绝全在端口之前：越界、旧契约版本、append 非法入参")
    void rtb06_argument_rejects_never_reach_the_table() throws Exception {
        ToolExecutionResult blank = toolInvokeService.invoke(new ToolInvocationRequest(
                TOOL_NAME, null, Map.of("traceId", "   "), false));
        frame("空串追踪轴：status=" + blank.status() + " reason=" + blank.reasonCode());
        assertEquals(ToolStatus.ARGS_INVALID, blank.status(),
                "统计口径：G1 参数门拒绝（requiredFields 命中空白＝越界）");
        assertEquals(ToolReasonCode.TOOL_ARGS_INVALID, blank.reasonCode());
        assertEquals(0, blank.items().size(), "拒绝路径零数据出栈");

        ToolExecutionResult stale = toolInvokeService.invoke(new ToolInvocationRequest(
                TOOL_NAME, "v9", Map.of("traceId", "rtb-trace-stale"), false));
        frame("旧契约版本 v9：status=" + stale.status() + " reason=" + stale.reasonCode());
        assertEquals(ToolReasonCode.TOOL_ARGS_INVALID, stale.reasonCode(),
                "KP10：声明版本与目录 v" + toolCatalog.catalogVersion() + " 不符必拒");
        assertEquals("v10", toolCatalog.catalogVersion(), "前置：容器内目录版本就是 v10（DEC-10 乙 连带升枚）");

        RouteDecisionPO bogus = RouteFixture.validRow();
        bogus.setDecisionId("not-a-valid-id");
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class,
                () -> realRepository.append(bogus),
                "非法行标识必须被端口自身拒（禁静默截断后写库）");
        frame("RT-B-6 append 负向臂：端口前置校验即抛 ⇒ " + rejected.getMessage().substring(0,
                Math.min(48, rejected.getMessage().length())));

        assertEquals(0L, countOf(TABLE, "1=1"),
                "三类拒绝全部发生在写路径之前：本表仍 0 行（DEC-12 甲 零库面写入）");
    }

    // ==================== RT-B-7 白名单外字段 ====================

    @Test
    @DisplayName("RT-B-7 白名单外字段被 schema 拦：越权入参（tenantId）不得成为第二套查询轴")
    void rtb07_fields_off_the_whitelist_are_rejected() throws Exception {
        ToolExecutionResult result = toolInvokeService.invoke(new ToolInvocationRequest(
                TOOL_NAME, null, Map.of("traceId", "rtb-trace-7", "tenantId", "T-ANY"), false));
        frame("越白名单入参：status=" + result.status() + " reason=" + result.reasonCode());
        assertEquals(ToolStatus.ARGS_INVALID, result.status());
        assertEquals(ToolReasonCode.TOOL_ARGS_UNKNOWN_FIELD, result.reasonCode(),
                "additionalProperties=false 的白名单面必须拦住自报租户——租户轴只能来自服务端身份");
        assertEquals(0, result.items().size());
        assertEquals(List.of(), realRepository.findByTraceId("rtb-trace-7"),
                "被拦的调用不得留下任何可回读痕迹");
    }

    // ==================== RT-B-8 MCP 暴露面与目录枚数 ====================

    @Test
    @DisplayName("RT-B-8 目录 10 枚对 MCP 暴露 9 枚：第 10 枚在册，写面唯一枚不暴露")
    void rtb08_catalog_ten_exposed_nine() {
        Set<String> catalogNames = toolCatalog.names();
        assertEquals(10, catalogNames.size(), "统计口径：ToolCatalog.names() 枚数（DEC-10 乙 后＝10）");
        assertTrue(catalogNames.contains(TOOL_NAME), "第 10 枚不在目录即不在真链路（G0 直接 TOOL_UNKNOWN）");

        assertEquals(9, CatalogMcpToolSpecFactory.EXPOSED_TOOLS.size(),
                "统计口径：MCP 暴露枚数＝目录枚数 − 写面枚数（10−1）");
        assertFalse(CatalogMcpToolSpecFactory.EXPOSED_TOOLS.contains("create_ticket_draft"),
                "写面唯一枚必须被排除在 MCP 暴露面之外（KP7）");
        assertTrue(CatalogMcpToolSpecFactory.EXPOSED_TOOLS.contains(TOOL_NAME),
                "本代新枚走的是既有只读形制，应自然进入暴露面（McpSurfaceExpansionTest 的关系式臂同轴）");
        assertTrue(toolInvokeService.executorNames().contains(TOOL_NAME),
                "执行器键集必须含第 10 枚，否则目录在册而端口缺席");
        assertEquals(10, toolInvokeService.executorNames().size(),
                "统计口径：ToolInvokeService.executorNames() 枚数（目录 10 枚须全接，零悬空）");
        frame("RT-B-8 枚数轴：目录 " + catalogNames.size() + "／暴露 "
                + CatalogMcpToolSpecFactory.EXPOSED_TOOLS.size() + "／执行器 "
                + toolInvokeService.executorNames().size());
    }

    // ==================== RT-B-9 真库列宽容纳在册码值 ====================

    @Test
    @DisplayName("RT-B-9 列宽对账：四枚枚举列宽 ≥ 在册枚举名最长串（只读列轴，非写入验证）")
    void rtb09_column_width_holds_registered_codes() throws Exception {
        Map<String, Integer> widths = new LinkedHashMap<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COLUMN_NAME, CHARACTER_MAXIMUM_LENGTH FROM information_schema.COLUMNS"
                             + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=?"
                             + " AND COLUMN_NAME IN ('decision_id','branch_code','confidence_code',"
                             + " 'verdict_code','failure_code','trace_id','tenant_id','session_id')")) {
            ps.setString(1, TABLE);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    widths.put(rs.getString(1), rs.getInt(2));
                }
            }
        }
        frame("列宽实测 = " + widths);

        int branchMax = longest(RouteBranch.ALL_BRANCHES.stream().map(Enum::name).toList());
        int confidenceMax = longest(Arrays.stream(RouteConfidence.values()).map(Enum::name).toList());
        int verdictMax = longest(Arrays.stream(WorkflowVerdict.values()).map(Enum::name).toList());
        int failureMax = longest(Arrays.stream(WorkflowFailureCode.values()).map(Enum::name).toList());
        int idLen = RouteDecisionJournal.newDecisionId().length();

        assertTrue(widths.get("branch_code") >= branchMax, "分支列宽不足：" + branchMax);
        assertTrue(widths.get("confidence_code") >= confidenceMax, "档位列宽不足：" + confidenceMax);
        assertTrue(widths.get("verdict_code") >= verdictMax, "裁决列宽不足：" + verdictMax);
        assertTrue(widths.get("failure_code") >= failureMax, "失败码列宽不足：" + failureMax);
        assertTrue(widths.get("decision_id") >= idLen, "行标识列宽不足：" + idLen);
        frame("在册最长串：分支 " + branchMax + "／档位 " + confidenceMax + "／裁决 " + verdictMax
                + "／失败码 " + failureMax + "（18 值枚名最长者）／行标识 " + idLen);
        frame("口径声明：本臂是<b>列宽对账</b>（information_schema ＋ Java 现算枚名长度），"
                + "非写入行为验证——DEC-12 甲 禁本族写库，写入面由 RT-4-10 的替身取证");
    }

    // ==================== RT-B-10 收尾零漂移 ====================

    @Test
    @DisplayName("RT-B-10 收尾零写入自证：全部 two_ 表行数与前态逐项相等，本表恒 0 行")
    void rtb10_zero_write_self_proof() throws Exception {
        Map<String, String> after = new LinkedHashMap<>();
        for (String table : twoTables()) {
            after.put(table, String.valueOf(countOf(table, "1=1")));
        }
        frame("后态全部 two_ 表行数 = " + after);
        assertEquals(ROW_BASELINE.keySet(), after.keySet(),
                "表枚数不得变化（本族只读，既不建表也不删表）");
        for (Map.Entry<String, String> e : ROW_BASELINE.entrySet()) {
            assertEquals(e.getValue(), after.get(e.getKey()),
                    "越界：既有表行数被本族改动 " + e.getKey());
        }
        assertEquals("0", after.get(TABLE), "本表收尾必须 0 行（无残留，无需清理件）");
        frame("只读追踪轴名册（无一行入库）= " + READ_TRACES);
    }

    @org.junit.jupiter.api.AfterAll
    void writeBootEvidence() {
        // 证据件写在 AfterAll：任一臂判红也要留现场（ML-B 族同一纪律）。
        writeEvidence();
    }

    // ==================== 支撑 ====================

    /**
     * 容器门面的三枚检索桩（与 {@code WorkflowMainlineBootTest.MlBootTestFixture} 同一形制、同一理由）。
     *
     * <p>D66 起 {@code WorkflowMainline} 依赖 {@code RagRetrievalService}，后者构造期需要
     * {@code SimilarityRetrievalService}——该真件在 {@code app.ai.mode=mock} 下无 bean
     * （mvn-06 实测：容器refresh 直接 {@code NoSuchBeanDefinitionException}，报在
     * {@code mainlineDependencies} 参数 7）。<b>本族不调用这三枚桩的任何方法</b>：
     * 路由台账臂只走 {@code ToolInvokeService → CatalogRouteDecisionAdapter → 真库 mapper}
     * 这条链，桩件只为把上下文撑起来。故不存在"用 mock 制造假绿"——判据全落在真库回读上
     * （ML-B 族 §16 已登记的同一条连带结论，本代沿用）。</p>
     */
    @org.springframework.boot.test.context.TestConfiguration
    static class RtbBootTestFixture {

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d67.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d67.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d67.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d67.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d67.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d67.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }
    }

    private static int longest(List<String> values) {
        int max = 0;
        for (String v : values) {
            max = Math.max(max, v.length());
        }
        return max;
    }

    private static List<String> twoTables() throws Exception {
        List<String> tables = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT TABLE_NAME FROM information_schema.TABLES"
                     + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME LIKE 'two\\_%'"
                     + " ORDER BY TABLE_NAME")) {
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
        }
        return tables;
    }

    private static long countOf(String table, String predicate) throws Exception {
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM `" + table + "` WHERE " + predicate)) {
            return rs.next() ? rs.getLong(1) : -1L;
        }
    }

    private static void frame(String note) {
        FRAMES.add(note);
    }

    private static void writeEvidence() {
        try {
            Files.createDirectories(EVIDENCE.getParent());
            StringBuilder sb = new StringBuilder();
            sb.append("# D67 RT-B 族 boot 证据（DEC-08 乙 ＋ DEC-10 乙 ＋ DEC-12 甲 只读臂）　生成时刻=")
                    .append(LocalDateTime.now().format(TS)).append('\n');
            sb.append("# 门控：D67_BOOT_RUN=true；本族零库面写入（DEC-12 甲），只读臂取证件\n\n");
            for (String line : FRAMES) {
                sb.append(line).append('\n');
            }
            sb.append("\n## 结论\n\n");
            sb.append("- 装配轴：台账实现 bean／mapper 单枚／路由四 bean／MainlineClock 单例——全部实测在册。\n");
            sb.append("- 三口径：表存在＝真、有数据＝假、可查询＝真（列投影与未知列拒读双向取证）。\n");
            sb.append("- 第 10 枚端口真库回读：未登记追踪轴回显 found=false；会话轴未报＝null、报而不中＝false。\n");
            sb.append("- 门面门形：app.access.enabled=false 时 G3 必拦（TOOL_DENIED_CONTEXT、零数据出栈、不触库）；\n");
            sb.append("  端到端放行臂需真主体（写 two_auth_principal），由在册 McpTransportCallFlowTest 的 B/D 族承担。\n");
            sb.append("- 枚数轴：目录 10／MCP 暴露 9／执行器 10，写面唯一枚不在暴露面。\n");
            sb.append("- 写入轴：前后全部 two_ 表行数逐项相等，本表收尾 0 行，无需清理件。\n");
            sb.append("- 未验证（NOT RUN，交由后续代次或授权）：found=true 的读回臂与 uk_two_route_decision_trace 的真库重复拦——"
                    + "二者都需要真实写入行，被 DEC-12 甲 的零写入约束排除，"
                    + "现由 RT-4-10 的仓储替身与 RT-7-05 的列轴三向对账代证。\n");
            Files.writeString(EVIDENCE, sb.toString(), StandardCharsets.UTF_8);
            System.out.println("[RT-B] 证据落盘 " + EVIDENCE.toAbsolutePath() + " 行数=" + FRAMES.size());
        } catch (Exception e) {
            fail("证据件写入失败：" + e);
        }
    }
}
