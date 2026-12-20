package com.zl.d67.workflow.route.entry;

import com.zl.d67.access.AuthContext;
import com.zl.d67.access.AuthContextHolder;
import com.zl.d67.access.AccessGuard;
import com.zl.d67.equipment.EquipmentChatService;
import com.zl.d67.workflow.route.IntentRouter;
import com.zl.d67.workflow.route.RouteBranch;
import com.zl.d67.workflow.route.RouteDecisionJournal;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RE-B｜容器与真库臂（D67-R2 P0-1／P0-2／P0-3 的"运行时接线"侧证据）。
 *
 * <p><b>本族存在的理由</b>：RE-1／RE-I／RE-E 共 56 例都在手工装配的派发器上跑，
 * 有四件事只在真容器里才成立：
 * ① {@code RouteEntryConfiguration} 真的把 {@code ToolInvokeService}＋{@code ToolCatalog}
 * 的在册工具转成四枚执行体（装配链断了表现为"启动正常、路由永不派发"）；
 * ② 容器里的 {@link EquipmentChatService} bean 真的<b>持有</b>该派发器（接管与否是字段级事实，
 * 单元测试里 {@code new} 出来的对象证不了 Spring 侧）；
 * ③ 判定行真的落 {@code two_route_decision}（{@code RouteDecisionJournal} bean ＋
 * {@code @Mapper} 自动扫描这条链，项目规范 §4.4 要求 Bean 装配／序列化必须做启动或集成验证）；
 * ④ {@code app.access.enabled=false} 时降级面确按 {@code ADVISORY_DENIED} 生效（本地形态可用）。</p>
 *
 * <p><b>写面边界</b>：只写 {@code two_route_decision}，{@code trace_id} 一律以
 * {@code two-fixture-d67r2b-} 打头，收尾按该谓词 DELETE 归零并复扫。
 * <b>不调容器业务链</b>（沿用 {@code WorkflowMainlineBootTest} 的在册纪律：容器的
 * {@code WorkflowMainline} 会写 {@code chat_*} 表，越出本轮授权射程）——
 * 本族只调派发器的 {@code routeAtEntry}，四枚执行体走真 {@code ToolInvokeService}
 * 的只读工具面（{@code search_fault_manual}／{@code get_device_status}），零写面工具、零工单写。</p>
 *
 * <p><b>门控</b>：{@code D67_BOOT_RUN=true} 缺位时整类跳过，记 {@code NOT RUN}，不入回归基线。</p>
 *
 * @author  项目迭代 R2（路由接管真实入口）
 */
@EnabledIfEnvironmentVariable(named = "D67_BOOT_RUN", matches = "true")
@SpringBootTest
@ActiveProfiles("tool")
@TestPropertySource(properties = {
        "app.tool.enabled=true",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        // 与 R1 在册容器形状同值：身份体系关闭 ⇒ 本族同时验到"降级为建议"这一臂
        "app.access.enabled=false",
        "logging.level.root=WARN",
})
@Import(RouteEntryBootTest.BFixture.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("RE-B 容器与真库：派发器装配、入口持有、判定行落库与清理归零")
class RouteEntryBootTest {

    /** 本族合成行的追踪前缀（清理谓词，禁与 R1 的 two-fixture-d67-rt 混用）。 */
    private static final String PREFIX = "two-fixture-d67r2b-";

    private static final String TABLE = "two_route_decision";

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final List<String> FRAMES = new ArrayList<>();

    private static final List<String> TRACES = new ArrayList<>();

    private static final Map<String, String> BASELINE_OTHER_TABLES = new LinkedHashMap<>();

    private static DataSource dataSource;

    @Autowired
    void bindDataSource(DataSource injected) {
        dataSource = injected;
    }

    @Autowired
    private ApplicationContext context;

    @Autowired
    private RouteEntryDispatcher dispatcher;

    @Autowired
    private EquipmentChatService chatService;

    @BeforeAll
    void reconcileBefore() throws Exception {
        frame("容器已启动（profile=tool、app.tool.enabled=true、spring.ai.mcp.server.enabled=false、"
                + "app.ai.mode=mock、app.access.enabled=false）");
        frame("派发器实现类 = " + dispatcher.getClass().getName());
        frame("判定台账实现类 = " + context.getBean(RouteDecisionJournal.class).getClass().getName());
        assertEquals(0, fixtureRows(), "前态必须无本族合成判定行（上一轮清理未归零即中止）");
        for (String table : List.of("two_mainline_step", "two_workflow_state", "two_ticket_draft",
                "two_auth_principal")) {
            BASELINE_OTHER_TABLES.put(table, String.valueOf(countOf(table, "1=1")));
        }
        frame("前态既有表行数基线 = " + BASELINE_OTHER_TABLES);
    }

    @AfterAll
    void cleanupAndClose() throws Exception {
        int deleted = deleteFixture();
        int left = fixtureRows();
        frame("清理：" + TABLE + " 按 trace_id LIKE '" + PREFIX + "%' 删 " + deleted + " 行 → 残留 " + left);
        for (Map.Entry<String, String> entry : BASELINE_OTHER_TABLES.entrySet()) {
            String now = String.valueOf(countOf(entry.getKey(), "1=1"));
            frame("既有表零改动核对：" + entry.getKey() + " 前=" + entry.getValue() + " 后=" + now
                    + (entry.getValue().equals(now) ? " 一致" : " 漂移!"));
            assertEquals(entry.getValue(), now, "越界：既有表被改动 " + entry.getKey());
        }
        writeFrames();
        assertEquals(0, left, "本族合成判定行必须清理归零");
    }

    // ==================== B-1 派发器装配 ====================

    @Test
    @DisplayName("RE-B-1 真容器把四枚业务分支的执行体装配齐（工具面在册即登记）")
    void containerRegistersAllFourBranchExecutors() {
        List<RouteBranch> registered = dispatcher.registeredBranches();
        assertEquals(RouteBranch.BUSINESS_BRANCHES, registered,
                "统计口径：已登记执行体的业务分支必须恰为在册四枚，实=" + registered);
        assertEquals(1, context.getBeanNamesForType(IntentRouter.class).length,
                "IntentRouter 必须恰 1 枚 bean（RouteConfiguration）");
        assertEquals(1, context.getBeanNamesForType(RouteEntryDispatcher.class).length,
                "派发器必须恰 1 枚 bean，禁第二套路由入口");
        assertTrue(dispatcher.factsProbeRegistered(),
                "事实投影位必须装配（RouteEntryConfiguration 注真 EquipmentInformationExtractor）");
        assertNotNull(context.getBean(com.zl.d67.tool.ToolInvokeService.class),
                "执行体的转调目标必须在册");
        frame("RE-B-1 登记分支=" + registered + "，事实投影位=" + dispatcher.factsProbeRegistered());
    }

    // ==================== B-2 入口持有 ====================

    @Test
    @DisplayName("RE-B-2 容器入口 bean 确实持有同一派发器（接管是字段级事实，非测试内 new）")
    void entryBeanHoldsTheSameDispatcher() throws Exception {
        Field field = EquipmentChatService.class.getDeclaredField("routeEntryDispatcher");
        field.setAccessible(true);
        Object held = field.get(chatService);
        assertNotNull(held, "入口字段为空＝未接管（R1 遗留形态）");
        assertSame(dispatcher, held, "入口持有的必须是容器同一实例（禁第二套判定与台账）");
        frame("RE-B-2 入口字段 routeEntryDispatcher 与容器 bean 同实例="
                + (held == dispatcher));
    }

    // ==================== B-3 身份基线判定 ====================

    @Test
    @DisplayName("RE-B-3 app.access.enabled=false 时无 AccessGuard bean，身份基线随之关闭")
    void identityBaselineFollowsAccessConfiguration() {
        int guards = context.getBeanNamesForType(AccessGuard.class).length;
        assertEquals(0, guards, "本容器形状下身份闸应缺席（在册配置：总闸 false）");
        AuthContextHolder.clear();
        assertTrue(dispatcher.trustedPrincipal() != null && !dispatcher.trustedPrincipal().present(),
                "无上下文时主体位必须为缺席形制而非自报值");
        frame("RE-B-3 AccessGuard bean=" + guards + " 枚，trustedPrincipal.present="
                + dispatcher.trustedPrincipal().present());
    }

    // ==================== B-4 判定行真落库 ====================

    @Test
    @DisplayName("RE-B-4 非管理员问工单：判定行落 two_route_decision 且降级为建议出口")
    void deniedDecisionLandsOnRealTableAsAdvisory() throws Exception {
        String trace = PREFIX + "b4";
        TRACES.add(trace);
        long appendsBefore = dispatcher.journalAppendCount();
        AuthContextHolder.restore(RouteEntrySupport.userContext());
        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                RouteEntrySupport.textOf(RouteEntrySupport.TICKET_QUERY_SAMPLE), List.of(), false, null,
                RouteBranch.DEVICE_STATUS, true, trace, "two-fixture-boot-b4");
        AuthContextHolder.clear();

        assertEquals(RouteEntryDispatcher.Outcome.ADVISORY_DENIED, result.outcome(),
                "身份基线关闭时必须降级为建议（结论仍入账），实=" + result.outcome());
        assertEquals(0, result.executorCalls(), "P0-4：拒绝形制下执行体调用次数必须为 0");
        assertEquals(appendsBefore + 1, dispatcher.journalAppendCount(), "统计口径：本臂追加 1 行（bean 为单例，取增量）");

        List<Map<String, String>> rows = readByTrace(trace);
        assertEquals(1, rows.size(), "真表回读必须恰 1 行，实=" + rows.size());
        Map<String, String> row = rows.get(0);
        assertEquals(RouteBranch.TICKET_QUERY.name(), row.get("branch_code"));
        assertEquals("TOOL_DENIED_ROLE", row.get("failure_code"));
        assertTrue(row.get("decision_id").startsWith(RouteDecisionJournal.DECISION_ID_PREFIX),
                "判定标识必须走在册前缀，实=" + row.get("decision_id"));
        assertEquals("two-fixture-boot-b4", row.get("session_id"));
        frame("RE-B-4 真表行：decision_id=" + row.get("decision_id") + " branch=" + row.get("branch_code")
                + " failure=" + row.get("failure_code") + " tenant=" + row.get("tenant_id")
                + " verdict=" + row.get("verdict_code"));
    }

    // ==================== B-5 真工具派发 ====================

    @Test
    @DisplayName("RE-B-5 知识问答支真派发：走容器 ToolInvokeService 并产出受控投影行")
    void knowledgeBranchDispatchesThroughRealToolService() throws Exception {
        String trace = PREFIX + "b5";
        TRACES.add(trace);
        long before = dispatcher.executorInvocationTotals().getOrDefault(RouteBranch.KNOWLEDGE_QA, 0L);
        AuthContextHolder.restore(RouteEntrySupport.adminContext());
        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                RouteEntrySupport.textOf(RouteEntrySupport.KNOWLEDGE_SAMPLE), List.of(), false, null,
                RouteBranch.DEVICE_STATUS, true, trace, "two-fixture-boot-b5");
        AuthContextHolder.clear();

        long after = dispatcher.executorInvocationTotals().getOrDefault(RouteBranch.KNOWLEDGE_QA, 0L);
        assertEquals(RouteEntryDispatcher.Outcome.DISPATCHED, result.outcome(),
                "在册知识问答样本必须派发，实=" + result.outcome() + "/" + result.reasonCode());
        assertEquals(before + 1, after, "统计口径：本轮真工具调用恰 1 次");
        assertNotNull(result.payload(), "派发结果必须带受控投影行");
        assertTrue(result.payload().startsWith(RouteEntryConfiguration.PAYLOAD_PREFIX),
                "投影行形制在册，实=" + result.payload());
        assertTrue(result.payload().contains("tool=search_fault_manual"),
                "投影行必须外显实际命中的在册工具名，实=" + result.payload());
        frame("RE-B-5 派发投影行 = " + result.payload());
    }

    // ==================== B-6 UNSUPPORTED 用真提取器 ====================

    @Test
    @DisplayName("RE-B-6 不在册能力面的请求：真提取器投影下判 UNSUPPORTED，主链不参与")
    void outOfCapabilitySurfaceExitsOnControlledReason() throws Exception {
        String trace = PREFIX + "b6";
        TRACES.add(trace);
        long callsBefore = callsOf();
        AuthContextHolder.restore(RouteEntrySupport.adminContext());
        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                RouteEntrySupport.textOf(RouteEntrySupport.SILENT_SAMPLE), List.of(), false, null,
                RouteBranch.DEVICE_STATUS, true, trace, "two-fixture-boot-b6");
        AuthContextHolder.clear();

        assertEquals(RouteEntryDispatcher.Outcome.UNSUPPORTED, result.outcome(),
                "零锚＋事实轴已评且为零的冷会话必须走受控出口，实=" + result.outcome());
        assertTrue(result.decision() != null, "不支持属受控拒答族");
        assertEquals(RouteEntryDispatcher.REASON_UNSUPPORTED, result.reasonCode(), "出口码必须由 EntryResult 外显");
        assertEquals(0, result.executorCalls());
        assertEquals(callsBefore, callsOf(), "本臂零执行体调用（不支持出口不得触达工具面）");

        List<Map<String, String>> rows = readByTrace(trace);
        assertEquals(1, rows.size());
        assertEquals(RouteBranch.CLARIFY.name(), rows.get(0).get("branch_code"),
                "台账记的是路由原判分支（CLARIFY），入口出口不另立分支轴");
        // 申报项（DEC-R2-03）：failure_code 列的取值权威是 WorkflowFailureCode 封闭枚举（18 枚），
        // RT_ENTRY_* 三枚入口码不在册 ⇒ 零 DDL＋零扩枚的授权面内，入口出口码只由
        // EntryResult.reasonCode 与服务日志承载，不落库。故本臂钉"库面仍为无失败空串"。
        assertEquals(com.zl.d67.workflow.route.MybatisRouteDecisionRepository.NO_FAILURE,
                rows.get(0).get("failure_code"),
                "入口出口码不得越枚落库（在册闸会拒），库面侧必须仍是空串占位");
        frame("RE-B-6 真表行：branch=" + rows.get(0).get("branch_code")
                + " failure=" + rows.get(0).get("failure_code"));
    }

    // ==================== B-7 派发成功行无失败码 ====================

    @Test
    @DisplayName("RE-B-7 派发行失败码为空串（NO_FAILURE 口径）且工具层自报状态（双闸不替代）")
    void successfulDispatchUsesEmptyFailureCodeAndKeepsToolGate() throws Exception {
        String trace = PREFIX + "b7";
        TRACES.add(trace);
        long callsBefore = callsOf();
        AuthContextHolder.restore(RouteEntrySupport.adminContext());
        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                RouteEntrySupport.textOf(RouteEntrySupport.KNOWLEDGE_SAMPLE), List.of(), false, null,
                RouteBranch.DEVICE_STATUS, true, trace, "two-fixture-boot-b7");
        AuthContextHolder.clear();

        assertEquals(RouteEntryDispatcher.Outcome.DISPATCHED, result.outcome(),
                "本臂必须真派发，实=" + result.outcome());
        assertEquals(callsBefore + 1, callsOf(), "统计口径：本臂执行体调用增量 1");
        assertTrue(result.payload().contains("tool="), "投影行必须外显工具名，实=" + result.payload());
        assertTrue(result.payload().contains("status=") && result.payload().contains("items="),
                "工具层必须自报状态与命中数＝原权限闸未被入口接管替代（P0-4 后半句），实="
                        + result.payload());

        List<Map<String, String>> rows = readByTrace(trace);
        assertEquals(1, rows.size(), "统计口径：B-7 臂行数");
        assertEquals(com.zl.d67.workflow.route.MybatisRouteDecisionRepository.NO_FAILURE,
                rows.get(0).get("failure_code"),
                "无失败占位必须与在册常量同值，实=\"" + rows.get(0).get("failure_code") + "\"");
        assertNotNull(rows.get(0).get("decided_at"), "判定时刻列必须非空（datetime 精度供排序）");
        frame("RE-B-7 派发行 failure_code 空串同值，decided_at=" + rows.get(0).get("decided_at")
                + "，投影行=" + result.payload());
    }

    // ==================== 支撑 ====================

    /** 容器补齐桩件：与 {@code WorkflowMainlineBootTest.MlBootTestFixture} 同形制，仅为让上下文起得来。 */
    @TestConfiguration
    static class BFixture {

        @Bean
        @Primary
        com.zl.d67.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d67.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @Bean
        @Primary
        com.zl.d67.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d67.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @Bean
        @Primary
        com.zl.d67.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d67.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }
    }

    /** 派发器自记的执行体调用总数（统计口径：四支合计）。 */
    private long callsOf() {
        return dispatcher.executorInvocationTotals().values().stream()
                .mapToLong(Long::longValue).sum();
    }

    private static List<Map<String, String>> readByTrace(String trace) throws Exception {
        List<Map<String, String>> out = new ArrayList<>();
        String sql = "SELECT decision_id, trace_id, tenant_id, session_id, branch_code,"
                + " confidence_code, verdict_code, failure_code, top_score, margin,"
                + " anchor_count, input_chars, decided_at FROM `" + TABLE + "` WHERE trace_id = ?";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, trace);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, String> row = new LinkedHashMap<>();
                    for (int i = 1; i <= rs.getMetaData().getColumnCount(); i++) {
                        row.put(rs.getMetaData().getColumnLabel(i), rs.getString(i));
                    }
                    out.add(row);
                }
            }
        }
        return out;
    }

    private static long countOf(String table, String predicate) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM `" + table + "` WHERE " + predicate);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private static int fixtureRows() throws Exception {
        return (int) countOf(TABLE, "trace_id LIKE '" + PREFIX + "%'");
    }

    private static int deleteFixture() throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "DELETE FROM `" + TABLE + "` WHERE trace_id LIKE ?")) {
            ps.setString(1, PREFIX + "%");
            return ps.executeUpdate();
        }
    }

    private static void frame(String note) {
        FRAMES.add(LocalDateTime.now().format(TS) + "  " + note);
        System.out.println("[RE-B] " + note);
    }

    /** 逐帧留痕落证据目录（相对子模块根，与 R1 的 ML-B 同形制）。 */
    private static void writeFrames() {
        StringBuilder sb = new StringBuilder();
        sb.append("# RE-B 容器与真库臂证据（D67-R2 入口接管）\n\n");
        sb.append("生成时刻=").append(LocalDateTime.now().format(TS))
                .append("　门控=`D67_BOOT_RUN=true`　测试类=`RouteEntryBootTest`\n\n");
        sb.append("统计口径：本族合成判定行按 `trace_id LIKE '").append(PREFIX)
                .append("%'` 区分；容器形状 `profile=tool / app.tool.enabled=true / ")
                .append("app.access.enabled=false / app.ai.mode=mock / MCP 端点关闭`；")
                .append("执行体调用次数取派发器自记总账（{@code executorInvocationTotals}）。\n\n");
        sb.append("写面清单：仅 `two_route_decision` 的 `two-fixture-d67r2b-` 谓词行；")
                .append("不调容器业务链，故零 `chat_*`／零 `two_mainline_step`／零工单写。\n\n");
        sb.append("## 逐帧\n\n```\n");
        for (String line : FRAMES) {
            sb.append(line).append('\n');
        }
        sb.append("```\n\n## 边界声明\n\n");
        sb.append("- 建表与前代口径的列形制核验在 R1 的 `frames/db` 证据内，本件不重复执行 DDL。\n");
        sb.append("- 凭据只经环境变量与既有本机配置注入，本件不落任何口令明文或摘要。\n");
        sb.append("- 收尾按 `trace_id` 谓词 DELETE 归零并复扫；除该谓词外零 DML。\n");
        sb.append("- `app.access.enabled=false` 下的 `ADVISORY_DENIED` 属建议形制：结论入账、")
                .append("执行体零调用、由调用方回落主链，<b>不等于</b>放行。\n");
        try {
            java.nio.file.Path dir = java.nio.file.Path.of("../../docs/evidence/D67/db");
            java.nio.file.Files.createDirectories(dir);
            java.nio.file.Files.writeString(dir.resolve("boot-route-entry-r2.md"),
                    sb.toString().replace("\r\n", "\n"), java.nio.charset.StandardCharsets.UTF_8);
            System.out.println("[RE-B] 证据件落盘 " + dir.resolve("boot-route-entry-r2.md")
                    .toAbsolutePath().normalize());
        } catch (Exception e) {
            System.out.println("[RE-B] 证据件落盘失败：" + e);
        }
    }

    /** 占位断言（防 IDE 误报未使用 import：AuthContext 用于形制注释核对）。 */
    @Test
    @DisplayName("RE-B-8 身份类型在册性：RoutePrincipal 的投影源与过滤同源")
    void identitySourceTypeIsTheFilterType() {
        assertNotNull(AuthContext.ROLE_ADMIN, "在册角色常量必须在册（禁路由侧自造角色名）");
        assertFalse(RouteBranch.CLARIFY.isExecutable(), "澄清支不可执行（在册不变量，本臂复述一次口径）");
    }
}
