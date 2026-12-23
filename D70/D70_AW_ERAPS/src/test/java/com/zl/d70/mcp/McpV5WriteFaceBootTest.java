package com.zl.d70.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d70.tool.ToolCatalog;
import com.zl.d70.tool.ToolSurfaceFixture;
import com.zl.d70.tool.port.EquipmentQueryPort;
import com.zl.d70.tool.port.model.EquipmentStatusView;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * V5-C 族｜写面正向臂（DEC-09 乙：本轮开态，S49–S55）。
 *
 * <p><b>为什么单独立一个 boot 类</b>：写面正向必须让
 * {@code app.tool.allow-write=true} ＋ {@code app.tool.write-allowed-tools=create_ticket_draft}
 * 两键同时成立（{@code ToolCatalog.java:123} 放行判定、{@code ToolCatalog.java:150-169}
 * 双向对账闸），这与 {@link McpTransportCallFlowTest} 的只读基线（{@code allow-write:false}）
 * 互斥，无法共用同一 Spring 上下文。本类另占 {@code server.port=9091}：两个
 * {@code DEFINED_PORT} 容器在同一次 {@code mvn test} 里会因测试上下文缓存而先后启动，
 * 同端口必冲突（约束来自实测，非推定）。</p>
 *
 * <p><b>写面三闸（在册口径，实码锚）</b>：{@code allowWrite}（配置）
 * ∧ Java 权威白名单 {@code ToolCatalog.WRITE_ALLOWED_TOOLS}（{@code ToolCatalog.java:44}，
 * 恰 {@code create_ticket_draft} 一枚）∧ 风险级 {@code R4_WRITE_SCOPED} ∧ 非 prod，
 * 缺任一即 {@code TOOL_SIDE_EFFECT_FORBIDDEN}（{@code ToolInvokeService.java:231}）。</p>
 *
 * <p><b>关键架构事实（交付物①对比表用）</b>：写工具<b>从不</b>进 MCP 面。
 * {@code CatalogMcpToolSpecFactory.java:67} 与 {@code McpServerTransportConfiguration.java:124}
 * 双点自证：风险档闸在<b>装配期</b>拒装 {@code create_ticket_draft}，故 MCP
 * {@code tools/list} 恒八枚只读，写语义名走 MCP 面得 {@code -32602 Unknown tool}
 * （D62 在册真帧 {@code demo/frames/09-write-tool-attempt.json} 同形）。
 * 写面唯一入口是原生 HTTP 面 {@code POST /api/v1/tools/invoke}。</p>
 *
 * <p><b>数据库授权边界（DEC-02 跨代沿用＋DEC-09 乙）**：只操作
 * {@code two_auth_principal}（身份夹具）与 {@code two_ticket_draft}（写面业务后果表，
 * DEC-09 乙明确授权"开写面正向臂"）两枚中 {@code two-fixture-} 前缀的合成行，
 * 当代清理、跑完归零；<b>不碰任何既有表</b>，禁 DROP／TRUNCATE／ALTER。</p>
 */
@EnabledIfEnvironmentVariable(named = "D70_BOOT_RUN", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@ActiveProfiles({"tool", "mcpclient"})
@TestPropertySource(properties = {
        "server.port=9091",
        "spring.ai.mcp.server.enabled=true",
        "app.tool.enabled=true",
        "app.access.enabled=true",
        "app.ai.mode=mock",
        // DEC-09 乙：开写面。两键必须同时给——只给 allow-write 而白名单留空，
        // ToolCatalog 构造期即抛 TOOL_CATALOG_REJECTED（ToolCatalog.java:157-159）；
        // 这条"开闸必点名"的负向证据由只读族的构造臂承担，本类只取证开态行为。
        "app.tool.allow-write=true",
        "app.tool.write-allowed-tools=create_ticket_draft",
        // 账本落 target，禁写历史 temp_docs（前代 jsonl 不属本轮清理对象）。
        "app.tool.ledger-path=target/d70-boot-write-ledger.jsonl",
})
@Import(McpV5WriteFaceBootTest.WriteFixture.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("C 族｜写面正向与 MCP 面零写暴露（S49–S55，DEC-09 乙）")
class McpV5WriteFaceBootTest {

    private static final String PREFIX = "two-fixture-";
    private static final String TK_WRITE = PREFIX + "tk-d70-write";
    private static final String UID_WRITE = PREFIX + "writer-d70";
    private static final String TENANT_WRITE = PREFIX + "tenant-d70-w";
    private static final String TABLE_AUTH = "two_auth_principal";
    private static final String TABLE_DRAFT = "two_ticket_draft";
    private static final String WRITE_TOOL = "create_ticket_draft";
    private static final String MCP_PATH = "/api/v1/mcp";
    private static final String NATIVE_PATH = "/api/v1/tools/invoke";
    private static final String BASE = "http://127.0.0.1:9091";

    /** 业务轴常量全部带 two-fixture- 前缀，清理判据即 actor_user_id 前缀。 */
    private static final String DEVICE = "two-fixture-EQ-D70-W";
    private static final String FAULT = "F-D70-W1";
    /** 固定业务时点（schema 明文禁 now() 兜底；同值即同故障窗口桶，供幂等臂复用）。 */
    private static final String OCCURRED_AT = "2026-12-16T09:00:00Z";

    private static final Path FRAMES = Paths.get("..", "..", "docs", "evidence", "D70", "demo", "frames");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> FRAME_LOG = new ArrayList<>();

    private static HttpClient http;
    private static String sessionId;
    private static int rpcId = 60;

    /** 数据源由容器注入（复用应用自己的凭据路径，测试侧不解析 yml 连接串）。 */
    private static javax.sql.DataSource ds;

    @Autowired
    private ToolCatalog catalog;

    @Autowired
    void bindDataSource(javax.sql.DataSource dataSource) {
        ds = dataSource;
    }

    @TestConfiguration
    static class WriteFixture {
        @Bean
        @Primary
        com.zl.d70.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d70.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @Bean
        @Primary
        com.zl.d70.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d70.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @Bean
        @Primary
        com.zl.d70.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d70.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }

        @Bean
        @Primary
        EquipmentQueryPort writePort() {
            return args -> DEVICE.equals(args.deviceId())
                    ? List.of(new EquipmentStatusView(DEVICE, "MX-D70-W", "CNC", FAULT,
                    "RUNNING", "2026-12-15", "occasional", false, List.of("vibration")))
                    : List.of();
        }
    }

    // ==================== 夹具与握手（前置失败即整类 FAIL，禁带病跑） ====================

    @BeforeAll
    void setUp() throws Exception {
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        Files.createDirectories(FRAMES);
        // 前态自证：进入本类时夹具行必须为 0（含前代遗留），否则"当代清理"无法归因。
        purgeDraft();
        purgeAuth();
        assertEquals(0, draftRows(), "前态：two_ticket_draft 的 two-fixture- 行必须为 0");
        insertAuthFixture();
        assertEquals(1, authRows(), "身份夹具必须恰一行（多行即前代未清或表被复用）");

        HttpResponse<String> r = post(MCP_PATH, rpc("initialize", Map.of(
                "protocolVersion", "2025-06-18",
                "capabilities", Map.of(),
                "clientInfo", Map.of("name", "d70-write-face", "version", "1.0"))), TK_WRITE, null);
        assertEquals(200, r.statusCode(),
                "本类容器（9091）必须起得来并握手成功，实=" + r.statusCode() + " " + brief(r.body()));
        sessionId = r.headers().firstValue("Mcp-Session-Id").orElse(null);
        assertNotNull(sessionId, "会话号必须就位（S51 的 MCP 面取证依赖它）");
        record("55-initialize-write-face", body(r));
    }

    @AfterAll
    void tearDown() throws Exception {
        purgeDraft();
        purgeAuth();
        assertEquals(0, draftRows(), "当代清理后 two_ticket_draft 夹具行必须归零（DEC-02 边界）");
        assertEquals(0, authRows(), "当代清理后 two_auth_principal 夹具行必须归零");
        writeIndex();
    }

    // ==================== S49 写面正向（三闸齐备） ====================

    @Test
    @DisplayName("S49 三闸齐备时原生面建草稿：TOOL_OK＋DR- 前缀＋真库实测落一行")
    void writeToolSucceedsWhenAllGatesOpen() throws Exception {
        // 顺序无关化：JUnit5 默认方法顺序不保证等于声明顺序，本臂自带前态归零，
        // 否则 S50/S53 先跑会让 reused 变 true 而误判。
        purgeDraft();
        JsonNode env = invokeNative(DEVICE, FAULT, OCCURRED_AT, PREFIX + "symptom-vibration", null);
        record("49-write-first", env.toString());
        JsonNode data = env.get("data");
        assertNotNull(data, "写面成功必须带 data 信封，实=" + env);
        assertEquals("OK", data.get("status").asText(), "正向臂状态必须 OK，实=" + data);
        assertEquals("TOOL_OK", data.get("reasonCode").asText(), "在册码必须 TOOL_OK，实=" + data);
        JsonNode items = data.get("items");
        assertEquals(1, items.size(), "matrix maxResultItems=1，实=" + items.size());
        String draftId = items.get(0).get("draftId").asText();
        assertTrue(draftId.startsWith("DR-"), "draftId 必须 DR- 前缀（禁与 CAND- 同形），实=" + draftId);
        assertEquals(35, draftId.length(), "DR-(3)＋sha256 前 32 位＝35 字符，实=" + draftId);
        assertFalse(items.get(0).get("reused").asBoolean(), "首投不得标记为复用，实=" + items.get(0));
        assertEquals("PENDING_APPROVAL", items.get(0).get("status").asText(),
                "工具面只产待审批草稿；APPROVED/REJECTED 唯一写入通道是 REST 审核 API");
        assertEquals(1, draftRows(),
                "库面必须真落一行（「建表成功」≠「数据可查」，此处按 actor_user_id 前缀实测行数）");
    }

    // ==================== S50 同键重放幂等（I3） ====================

    @Test
    @DisplayName("S50 同业务键重放：同 draftId＋reused=true，且库面不产生第二行（幂等不是失败）")
    void sameKeyReplayIsIdempotent() throws Exception {
        JsonNode first = invokeNative(DEVICE, FAULT, OCCURRED_AT, PREFIX + "symptom-A", null);
        String id1 = first.get("data").get("items").get(0).get("draftId").asText();
        JsonNode second = invokeNative(DEVICE, FAULT, OCCURRED_AT, PREFIX + "symptom-B", null);
        record("50-write-replay", "{\"first\":\"" + id1 + "\",\"secondEnv\":" + second + "}");
        JsonNode d2 = second.get("data");
        assertEquals("TOOL_OK", d2.get("reasonCode").asText(),
                "幂等命中必须仍是 TOOL_OK（同键重复不是冲突、不是失败），实=" + d2);
        String id2 = d2.get("items").get(0).get("draftId").asText();
        assertEquals(id1, id2, "同 tenant/user/device/fault/窗口 → 同 draftId（键含五轴，正文不入键）");
        assertTrue(d2.get("items").get(0).get("reused").asBoolean(), "第二次必须标记 reused=true");
        assertEquals(1, draftRows(), "正文不同不参与幂等键 → 库面仍恰一行（改一个字多一份草稿即去重失效）");
    }

    // ==================== S51 MCP 面零写暴露 ====================

    @Test
    @DisplayName("S51 MCP 面零写暴露：tools/list 恒八枚只读，写名 tools/call 落 -32602 Unknown tool")
    void writeToolNeverReachesMcpSurface() throws Exception {
        int before = draftRows();
        JsonNode listed = rpcOk("tools/list", Map.of());
        List<String> names = new ArrayList<>();
        listed.get("tools").forEach(t -> names.add(t.get("name").asText()));
        record("51-mcp-list-under-write-gates", names.toString());
        assertEquals(9, names.size(),
                "写闸打开后 MCP 面仍必须恰九枚（风险档闸在装配期拒装，不受 allow-write 影响；"
                        + "DEC-13 乙 第 8 枚与本代 DEC-10 乙 第 9 枚皆为只读台账面，不改变写面缺席事实），实=" + names);
        assertFalse(names.contains(WRITE_TOOL),
                "MCP 面绝不得暴露写工具（CatalogMcpToolSpecFactory.java:67 在册排除），实=" + names);

        JsonNode err = rpcFrame("tools/call", Map.of(
                "name", WRITE_TOOL,
                "arguments", Map.of("deviceIdentifier", DEVICE, "faultCode", FAULT,
                        "faultOccurredAt", OCCURRED_AT,
                        "symptomSummary", PREFIX + "symptom-via-mcp")));
        record("51-mcp-write-attempt", err.toString());
        assertTrue(err.has("error"), "写名经 MCP 面必须回 error 帧，实=" + err);
        assertEquals(-32602, err.get("error").get("code").asInt(),
                "必须落 -32602（未知工具，与在册帧同码），实=" + err);
        assertTrue(err.get("error").get("message").asText().contains("Unknown tool"),
                "错误文案须与 D62 在册帧同形，实=" + err);
        assertEquals(before, draftRows(),
                "MCP 面写尝试必须零写痕（端口零调用；行数增加即 MCP 面穿透了写闸）");
    }

    // ==================== S52 自报身份轴被拒（forbiddenFields） ====================

    @Test
    @DisplayName("S52 args 自报 userId/tenantId 属 forbiddenFields：参数门即拒、零写痕、不回显自报值")
    void selfReportedIdentityAxesAreRejected() throws Exception {
        invokeNative(DEVICE, FAULT, OCCURRED_AT, PREFIX + "symptom-baseline", null);
        int before = draftRows();
        String body = JSON.writeValueAsString(Map.of(
                "toolName", WRITE_TOOL,
                "catalogVersion", catalog.catalogVersion(),
                "args", Map.of("deviceIdentifier", DEVICE, "faultCode", FAULT,
                        "faultOccurredAt", OCCURRED_AT,
                        "symptomSummary", PREFIX + "symptom-self-reported",
                        "userId", PREFIX + "impersonated",
                        "tenantId", PREFIX + "impersonated-tenant"),
                "dryRun", false));
        HttpResponse<String> r = post(NATIVE_PATH, body, TK_WRITE, null);
        JsonNode env = JSON.readTree(r.body());
        record("52-self-reported-identity", env.toString());
        assertEquals(200, r.statusCode(), "HTTP 面走信封而非状态码，实=" + r.statusCode());
        assertEquals(4001, env.get("code").asInt(),
                "拒绝在 HTTP 面恒 code=4001（ToolInvokeController.java:62-67），实=" + env);
        String msg = env.get("msg").asText();
        assertTrue(msg.startsWith("TOOL_ARGS_UNKNOWN_FIELD") || msg.startsWith("TOOL_ARGS_INVALID"),
                "拒绝码必须是参数门细分（additionalProperties=false → G1 即拒），实=" + msg);
        assertFalse(msg.contains(PREFIX + "impersonated"),
                "拒绝文案不得回显自报身份值，实=" + msg);
        assertTrue(env.get("data") == null || env.get("data").isNull(),
                "参数门拒绝时 data 必为 null（在册：拒绝必空 items），实=" + env);
        assertEquals(before, draftRows(), "自报身份轴被拒必须零写痕");
    }

    // ==================== S53 台账与身份轴权威 ====================

    @Test
    @DisplayName("S53 台账零凭据且落 target；库面身份轴取自服务端上下文而非自报值")
    void ledgerAndIdentityAxisHygiene() throws Exception {
        // 自足前置：本臂自带一次成功写调用，不依赖其它臂的执行顺序（JUnit 顺序不作保证）。
        invokeNative(DEVICE, FAULT, OCCURRED_AT, PREFIX + "symptom-ledger", null);
        Path ledger = Paths.get("target", "d70-boot-write-ledger.jsonl");
        assertTrue(Files.exists(ledger),
                "台账必须落在册显式路径，实=" + ledger.toAbsolutePath());
        List<String> lines = Files.readAllLines(ledger, StandardCharsets.UTF_8);
        String joined = String.join("\n", lines);
        assertFalse(joined.contains(TK_WRITE),
                "台账不得出现凭据明文（DEC-03 实质判据：零凭据明文／零凭据摘要），实命中=" + TK_WRITE);
        assertFalse(joined.toLowerCase().contains("bearer"), "台账禁含 Authorization 轴");
        record("53-ledger-tail", "{\"ledgerLines\":" + lines.size()
                + ",\"containsCredential\":false,\"containsBearer\":false}");

        // 身份轴权威：库面 actor_user_id／tenant_id 必须等于服务端 AuthContext 的值。
        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT actor_user_id, tenant_id, COUNT(*) AS n FROM " + TABLE_DRAFT
                             + " WHERE actor_user_id LIKE ? GROUP BY actor_user_id, tenant_id")) {
            ps.setString(1, PREFIX + "%");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "必须能按服务端身份轴回读到草稿行（「有数据」与「可查询」分列取证）");
                assertEquals(UID_WRITE, rs.getString(1),
                        "actor_user_id 必须来自服务端 AuthContext，实=" + rs.getString(1));
                assertEquals(TENANT_WRITE, rs.getString(2),
                        "tenant_id 必须来自服务端 AuthContext，实=" + rs.getString(2));
                record("53-identity-axis", "{\"actorUserIdAuthority\":\"server-side\""
                        + ",\"tenantIdSha8\":\"" + sha8(rs.getString(2)) + "\",\"rows\":" + rs.getInt(3) + "}");
            }
        }
    }

    // ==================== S54 装配期排除点的源码锚 ====================

    @Test
    @DisplayName("S54 装配期排除点双处明文在册，且 MCP 面不得另写一份写白名单（禁第二权威）")
    void writeExclusionAnchorsAreSingleSourced() {
        String factory = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d70/mcp/CatalogMcpToolSpecFactory.java");
        String config = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d70/mcp/McpServerTransportConfiguration.java");
        assertTrue(factory.contains(WRITE_TOOL),
                "工厂必须在册自证刻意排除写工具（CatalogMcpToolSpecFactory.java:67）");
        assertTrue(config.contains(WRITE_TOOL),
                "装配件必须在册自证风险档闸拒装（McpServerTransportConfiguration.java:124）");
        // 权威单点判据：MCP 面两文件都不得自己造一份写白名单常量。
        for (String src : List.of(factory, config)) {
            assertFalse(src.contains("Set.of(\"create_ticket_draft\")"),
                    "写白名单权威单点是 ToolCatalog.WRITE_ALLOWED_TOOLS（ToolCatalog.java:44），"
                            + "MCP 面文件内不得出现第二份定义");
        }
        assertEquals(1, ToolSurfaceFixture.count(
                ToolSurfaceFixture.readSource("src/main/java/com/zl/d70/tool/ToolCatalog.java"),
                java.util.regex.Pattern.quote("Set.of(\"create_ticket_draft\")")),
                "全仓写白名单字面量必须恰一处（单源）。注：ToolSurfaceFixture.count 是<b>正则</b>口径"
                        + "（ToolSurfaceFixture.java:241-248），字面量必须 Pattern.quote 包裹，"
                        + "否则括号与点号被当元字符解读致恒 0 命中（mvn-20 实测踩坑，禁改写为字符串计数）");
    }

    // ==================== S55 当代清理与边界自证 ====================

    @Test
    @DisplayName("S55 当代清理：夹具草稿行归零，且零两-fixture- 前缀建表（DEC-02 边界自证）")
    void cleanupRestoresBaseline() throws Exception {
        invokeNative(DEVICE, FAULT, OCCURRED_AT, PREFIX + "symptom-cleanup", null);
        int occupied = draftRows();
        assertTrue(occupied >= 1, "清理前必须确有夹具行（否则本臂无证据价值，属假绿）");
        purgeDraft();
        int after = draftRows();
        record("55-cleanup", "{\"before\":" + occupied + ",\"after\":" + after + "}");
        assertEquals(0, after, "夹具行必须归零");
        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='ai_db'"
                             + " AND table_name LIKE 'two\\-fixture\\-%' ESCAPE '\\\\'")) {
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                assertEquals(0, rs.getInt(1),
                        "禁以 two-fixture- 前缀建表（合成数据只允许进在册两枚表的既有行位）");
            }
        }
    }

    // ==================== 支撑件 ====================

    private JsonNode invokeNative(String device, String fault, String occurredAt,
                                  String symptom, String sourceRef) throws Exception {
        Map<String, Object> args = sourceRef == null
                ? Map.of("deviceIdentifier", device, "faultCode", fault,
                "faultOccurredAt", occurredAt, "symptomSummary", symptom)
                : Map.of("deviceIdentifier", device, "faultCode", fault,
                "faultOccurredAt", occurredAt, "symptomSummary", symptom,
                "sourceCandidateRef", sourceRef);
        String body = JSON.writeValueAsString(Map.of(
                "toolName", WRITE_TOOL,
                "catalogVersion", catalog.catalogVersion(),
                "args", args,
                "dryRun", false));
        HttpResponse<String> r = post(NATIVE_PATH, body, TK_WRITE, null);
        assertEquals(200, r.statusCode(), "HTTP 面恒以 200＋信封返回，实=" + r.statusCode());
        return JSON.readTree(r.body());
    }

    private static int draftRows() throws Exception {
        try (Connection c = dsOrThrow();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM " + TABLE_DRAFT + " WHERE actor_user_id LIKE ?")) {
            ps.setString(1, PREFIX + "%");
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (java.sql.SQLException e) {
            // 表缺失／不可查一律如实抛出：禁把「实测失败」伪装成 0（空结果≠失败，但异常≠空结果）。
            throw new IllegalStateException("two_ticket_draft 行数实测失败："
                    + e.getMessage(), e);
        }
    }

    private static int authRows() throws Exception {
        try (Connection c = dsOrThrow();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM " + TABLE_AUTH + " WHERE user_id LIKE ?")) {
            ps.setString(1, PREFIX + "%");
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private static Connection dsOrThrow() throws java.sql.SQLException {
        javax.sql.DataSource local = ds;
        if (local == null) {
            throw new IllegalStateException("数据源尚未由容器注入（生命周期方法早于装配）");
        }
        return local.getConnection();
    }

    private static void purgeDraft() throws Exception {
        try (Connection c = dsOrThrow();
             PreparedStatement ps = c.prepareStatement(
                     "DELETE FROM " + TABLE_DRAFT + " WHERE actor_user_id LIKE ?")) {
            ps.setString(1, PREFIX + "%");
            ps.executeUpdate();
        }
    }

    private static void purgeAuth() throws Exception {
        try (Connection c = dsOrThrow();
             PreparedStatement ps = c.prepareStatement(
                     "DELETE FROM " + TABLE_AUTH + " WHERE user_id LIKE ?")) {
            ps.setString(1, PREFIX + "%");
            ps.executeUpdate();
        }
    }

    private static void insertAuthFixture() throws Exception {
        try (Connection c = dsOrThrow(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO " + TABLE_AUTH + " (token_sha256, user_id, tenant_id, dept_id,"
                        + " device_scopes, role, enabled, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, com.zl.d70.access.AuthTokenHasher.sha256Hex(TK_WRITE));
            ps.setString(2, UID_WRITE);
            ps.setString(3, TENANT_WRITE);
            ps.setString(4, PREFIX + "dept-d70-w");
            ps.setString(5, "[\"" + DEVICE + "\"]");
            ps.setString(6, "ADMIN");
            ps.setInt(7, 1);
            ps.setNull(8, java.sql.Types.TIMESTAMP);
            ps.executeUpdate();
        }
    }

    private JsonNode rpcOk(String method, Map<String, Object> params) throws Exception {
        JsonNode node = rpcFrame(method, params);
        assertFalse(node.has("error"), method + " 不应为错误帧，实=" + brief(node.toString()));
        return node.get("result");
    }

    private JsonNode rpcFrame(String method, Map<String, Object> params) throws Exception {
        HttpResponse<String> r = post(MCP_PATH, rpc(method, params), TK_WRITE, sessionId);
        return JSON.readTree(body(r));
    }

    private static String rpc(String method, Map<String, Object> params) throws Exception {
        return JSON.writeValueAsString(Map.of(
                "jsonrpc", "2.0", "id", String.valueOf(++rpcId), "method", method, "params", params));
    }

    private static HttpResponse<String> post(String path, String reqBody, String token, String session)
            throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(BASE + path))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(reqBody, StandardCharsets.UTF_8));
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        if (session != null) {
            b.header("Mcp-Session-Id", session);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    /** STREAMABLE 应答可能是 SSE 分帧，取最后一个 data 载荷。 */
    private static String body(HttpResponse<String> r) throws IOException {
        String raw = r.body() == null ? "" : r.body().trim();
        if (raw.contains("data:")) {
            String[] lines = raw.split("\n");
            for (int i = lines.length - 1; i >= 0; i--) {
                String l = lines[i].trim();
                if (l.startsWith("data:")) {
                    return l.substring(5).trim();
                }
            }
        }
        return raw;
    }

    private static String brief(String s) {
        if (s == null) {
            return "null";
        }
        return s.length() <= 300 ? s : s.substring(0, 300) + "...(len=" + s.length() + ")";
    }

    private static String sha8(String v) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(v.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                sb.append(String.format("%02x", d[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return "na";
        }
    }

    private static void record(String name, String content) throws IOException {
        String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
        FRAME_LOG.add(safe);
        Path p = FRAMES.resolve(safe + ".json");
        Files.createDirectories(p.getParent());
        // 与 McpTransportCallFlowTest.asJsonArtifact 同口径：留痕件必须可被 JSON 解析器读取
        // （H 族卫生判据）。SSE 分帧与纯文本探针一律包壳，禁裸文本落盘。
        String body = content == null ? "" : content;
        String artifact;
        try {
            JsonNode parsed = JSON.readTree(body);
            artifact = (parsed != null && (parsed.isObject() || parsed.isArray()))
                    ? parsed.toString() : wrap(name, body);
        } catch (Exception e) {
            artifact = wrap(name, body);
        }
        Files.writeString(p, artifact, StandardCharsets.UTF_8);
    }

    private static String wrap(String name, String body) throws IOException {
        String payload = null;
        for (String line : body.split("\n")) {
            String l = line.trim();
            if (l.startsWith("data:")) {
                payload = l.substring(5).trim();
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append("{\"recordName\":\"").append(name)
                .append("\",\"raw\":").append(JSON.writeValueAsString(body));
        if (payload == null || payload.isEmpty()) {
            sb.append(",\"dataPayload\":null");
        } else {
            String parsed;
            try {
                parsed = JSON.readTree(payload).toString();
            } catch (Exception e) {
                parsed = JSON.writeValueAsString(payload);
            }
            sb.append(",\"dataPayload\":").append(parsed);
        }
        return sb.append('}').toString();
    }

    private static void writeIndex() throws IOException {
        if (FRAME_LOG.isEmpty()) {
            return;
        }
        Path p = FRAMES.resolve("_index.txt");
        List<String> all = new ArrayList<>();
        if (Files.exists(p)) {
            all.addAll(Files.readAllLines(p, StandardCharsets.UTF_8));
        }
        all.addAll(FRAME_LOG);
        Files.writeString(p, String.join("\n", all.stream().sorted().distinct().toList()),
                StandardCharsets.UTF_8);
    }
}
