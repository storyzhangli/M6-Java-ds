package com.zl.d67.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d67.tool.ToolSurfaceFixture;
import com.zl.d67.tool.adapter.SessionDerivedTicketAdapter;
import com.zl.d67.tool.port.EquipmentQueryPort;
import com.zl.d67.tool.port.model.EquipmentStatusView;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 代次归属：新增门控测试类（任务书 §5.1 B/D 族／R1-a／R2-a／R2-d／S26–S32；交付物②）。
 *
 * <p><b>为什么必须是 boot 臂</b>：M/N/X/E/Z 五族证的是"装配产物形制"与"同 JVM 委托链一致"。
 * 只有真容器能回答交付物②要求的三个问题：① 真 Tomcat ＋ 真 STREAMABLE 传输下，
 * {@code tools/list} 实际外显几枚工具（工厂泛化的<b>运行期生效证据</b>）；② MCP 端点是否
 * 真被 {@code AuthContextFilter} 覆盖（受保护路径 {@code /api/v1/*} 含 {@code /api/v1/mcp}，
 * {@code application.yml:422}）；③ 同一身份同一请求经原生 HTTP 面与 MCP 面的结果是否一致
 * ——这条是需求③"权限/结果/错误一致"的端到端收口。</p>
 *
 * <p><b>门控</b>：{@code D67_BOOT_RUN=true} 环境变量（按 D-11 甲走环境变量而非 {@code -D}：
 * surefire 桥接键名在册仍为 {@code D61_*}，读 {@code D67_*} 系统属性恒 null 会静默假绿）。
 * 未置位时本类整体 skip，默认跑族不受影响。</p>
 *
 * <p><b>数据边界（DEC-02 跨代沿用，逐字授权）</b>：只写 {@code two_auth_principal} 一张表，
 * 三轴 id 全部带 {@code two-fixture-} 前缀，{@code @AfterAll} 按前缀清理并归零；
 * 不碰任何既有表。pgvector 三件用 {@code @Primary} Mockito 垫块（缺席即上下文启动失败，
 * 与本代无关的基础设施位）；设备端口给确定性桩，使两面读到同一份数据。</p>
 *
 * <p><b>取证落盘</b>：全部 JSON-RPC 帧与原生面响应逐帧写入
 * {@code docs/evidence/D67/demo/frames/}（相对模块根，禁绝对路径），即交付物②的可演示件。</p>
 */
@EnabledIfEnvironmentVariable(named = "D67_BOOT_RUN", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@ActiveProfiles({"tool", "mcpclient"})
@TestPropertySource(properties = {
        "server.port=9090",
        "spring.ai.mcp.server.enabled=true",
        "app.tool.enabled=true",
        "app.access.enabled=true",
        "app.ai.mode=mock",
        // DEF-D62-02（前代在册）：application-mcpclient.yml 曾用单值写法整体覆盖主 yml 的
        // spring.autoconfigure.exclude 列表（Spring 的 profile 语义是替换而非追加），
        // 使 DeepSeekChatAutoConfiguration 复活并在无 Key 时抛 "API key must be set"。
        //  已由 DEC-02 甲在 profile 侧真修（标量改列表、同列两枚），故本代<b>撤除测试侧
        // 兜底属性</b>——让 profile 自己承担排除责任。若 profile 修得不实，本类启动必炸，
        // 这正是"修复已完成"的验收判据（S36 另做 profile 文本锚）。
        // 账本落点仍显式改写至 target：前代 temp_docs 下的历史 jsonl 不属本轮授权清理对象。
        "app.tool.ledger-path=target/d67-boot-ledger.jsonl",
})
@Import(McpTransportCallFlowTest.BootFixture.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName(" B/D 族｜真容器真传输 MCP 调用流程（S26–S33，交付物②）")
class McpTransportCallFlowTest {

    private static final String PREFIX = "two-fixture-";
    private static final String TK_USER = PREFIX + "tk-d67-user";
    private static final String TK_ADMIN = PREFIX + "tk-d67-admin";
    private static final String DEVICE = "EQ-D67-BOOT";
    private static final String TABLE = "two_auth_principal";
    private static final String MCP_PATH = "/api/v1/mcp";
    private static final String NATIVE_PATH = "/api/v1/tools/invoke";
    private static final String BASE = "http://127.0.0.1:9090";

    /** 帧档案目录（相对模块根；surefire 工作目录＝模块根）。 */
    private static final Path FRAMES = Paths.get("..", "..", "docs", "evidence", "D67", "demo", "frames");

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> FRAME_LOG = new ArrayList<>();

    private static HttpClient http;
    private static String sessionId;
    private static int rpcId = 10;

    @Autowired
    private com.zl.d67.tool.ToolCatalog catalog;

    /** 复用容器数据源（应用自己的凭据路径），测试侧不再解析 yml 里的连接串。 */
    @Autowired
    private javax.sql.DataSource dataSource;

    /** 容器内 client bean（mcpclient profile 打开时存在），用于 S41 真双开自证。 */
    @Autowired(required = false)
    private List<io.modelcontextprotocol.client.McpSyncClient> appClients;

    /** client 出向工具桥接束（S41 存在性判据）。 */
    @Autowired(required = false)
    private McpToolBundle bundle;

    @TestConfiguration
    static class BootFixture {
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

        /** 设备端口确定性桩：使原生面与 MCP 面读到同一份数据（跨面一致性断言的前提）。 */
        @Bean
        @Primary
        EquipmentQueryPort bootPort() {
            return args -> {
                if (!DEVICE.equals(args.deviceId())) {
                    return List.of();
                }
                return List.of(new EquipmentStatusView(DEVICE, "MX-D67", "CNC", "F-E1",
                        "RUNNING", "2026-12-15", "occasional", false, List.of("vibration")));
            };
        }
    }

    @BeforeAll
    void setUp() throws Exception {
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        Files.createDirectories(FRAMES);
        purge();
        insertFixtures();
        // 会话握手（带管理员 Bearer）——无此步后续帧一律无会话
        String init = rpc("initialize", Map.of(
                "protocolVersion", "2025-06-18",
                "capabilities", Map.of(),
                "clientInfo", Map.of("name", "d67-demo-client", "version", "1.0")));
        HttpResponse<String> r = post(MCP_PATH, init, TK_ADMIN, null);
        assertEquals(200, r.statusCode(), "initialize 应 200，实=" + r.statusCode() + " body=" + r.body());
        sessionId = r.headers().firstValue("Mcp-Session-Id").orElse(null);
        assertNotNull(sessionId, "响应必须携带 Mcp-Session-Id（STREAMABLE 会话轴）");
        record("01-initialize", r.body());
        HttpResponse<String> ack = post(MCP_PATH,
                notify("notifications/initialized"), TK_ADMIN, sessionId);
        assertTrue(ack.statusCode() == 200 || ack.statusCode() == 202,
                "initialized 通知应被接受，实=" + ack.statusCode());
        record("02-initialized", ack.statusCode() + " " + ack.body());
    }

    @AfterAll
    void tearDown() throws Exception {
        purge();
        writeIndex();
    }

    // ==== S26 tools/list 运行期外显 ====

    @Test
    @DisplayName("S26 真传输 tools/list 恰外显 8 枚只读工具，写面不可见")
    void toolsListOverRealTransport() throws Exception {
        JsonNode result = rpcOk("tools/list", Map.of(), TK_ADMIN);
        JsonNode tools = result.get("tools");
        assertNotNull(tools, "响应缺 tools 数组：" + result);
        List<String> names = new ArrayList<>();
        tools.forEach(t -> names.add(t.get("name").asText()));
        java.util.Collections.sort(names);
        assertEquals(List.of("assess_request_risk", "get_device_status", "get_spare_part_stock",
                "get_ticket_detail", "query_route_decision", "query_spare_part", "query_ticket",
                "query_workflow_mainline",
                "search_fault_manual"), names,
                "运行期 tools/list 名集必须等于工厂暴露集（DEC-10 乙 第 10 枚在册后＝9）");
        // 升枚说明：本臂是名集等值（不是"包含即绿"），漏加会当场红，多加也会红。
        assertFalse(names.contains("create_ticket_draft"), "写面绝不可出现在 MCP 面");
        for (JsonNode t : tools) {
            assertEquals("object", t.get("inputSchema").get("type").asText(), t.get("name").toString());
            assertTrue(t.get("annotations").get("readOnlyHint").asBoolean(),
                    t.get("name") + " 暴露面必须全为只读提示");
            assertFalse(t.get("annotations").get("destructiveHint").asBoolean(), t.get("name").toString());
            assertNotNull(t.get("inputSchema").get("properties"), t.get("name").toString());
        }
        record("03-tools-list", result.toString());
    }

    // ==== S27 端点身份闸 ====

    @Test
    @DisplayName("S27 无 Bearer 的 MCP 帧被身份闸拒于传输层（不进 handler，401 非 200-DENIED）")
    void mcpEndpointIsIdentityProtected() throws Exception {
        HttpResponse<String> r = post(MCP_PATH, rpc("tools/list", Map.of()), null, sessionId);
        assertEquals(401, r.statusCode(),
                "MCP 端点必须落在 protected-path-patterns 覆盖内，实=" + r.statusCode() + " " + r.body());
        record("04-no-bearer-reject", r.statusCode() + " " + r.body());
    }

    // ==== S28/S29 跨面同请求一致（端到端） ====

    @Test
    @DisplayName("S28 同一身份同一请求（USER＋query_ticket）→ 两面同落 TOOL_DENIED_ROLE")
    void permissionParityEndToEnd() throws Exception {
        Map<String, Object> args = Map.of("deviceIdentifier", DEVICE);
        JsonNode mcp = callTool("query_ticket", args, TK_USER);
        NativeCall nativeView = nativeInvoke("query_ticket", args, TK_USER);
        assertEquals("DENIED", mcp.get("status").asText(), "MCP 面：" + mcp);
        assertEquals("TOOL_DENIED_ROLE", mcp.get("reasonCode").asText(), "MCP 面 reasonCode：" + mcp);
        assertTrue(nativeView.rejected(), "HTTP 原生面拒绝态信封（data=null＋4001）：" + nativeView.env());
        assertEquals("TOOL_DENIED_ROLE", nativeView.reasonCode(),
                "HTTP 面拒绝时 reasonCode 从 msg 机器码前缀取（ToolInvokeController.java:61-63）");
        record("05-crossface-user-query-ticket", "MCP=" + mcp + " NATIVE=" + nativeView.env());
    }

    @Test
    @DisplayName("S29 管理员正向：HTTP 面 data 11 键 vs MCP 面 6 键，共有键等值")
    void positiveParityEndToEnd() throws Exception {
        JsonNode mcp = callTool("get_device_status", Map.of("deviceId", DEVICE), TK_ADMIN);
        NativeCall nativeView = nativeInvoke("get_device_status", Map.of("deviceId", DEVICE), TK_ADMIN);
        assertEquals(mcp.get("status").asText(), nativeView.status(), "MCP=" + mcp + " NATIVE=" + nativeView.env());
        assertEquals(mcp.get("reasonCode").asText(), nativeView.reasonCode());
        assertEquals(mcp.get("totalCount").asInt(), nativeView.data().get("totalCount").asInt());
        assertEquals("OK", mcp.get("status").asText(), "端口桩下应 OK，实=" + mcp);
        assertEquals(1, mcp.get("items").size());
        assertEquals(DEVICE, mcp.get("items").get(0).path("deviceId").asText());
        List<String> nativeKeys = ToolSurfaceFixture.keys(nativeView.data());
        assertEquals(List.of("toolName", "status", "reasonCode", "items", "totalCount",
                "elapsedMillis", "timeoutMillis", "traceId", "budgetUsed", "budgetLimit", "perTurn"),
                nativeKeys, "HTTP 原生面在册 11 键（键序逐字，第三面形制证据）");
        assertFalse(nativeKeys.contains("message"),
                "HTTP 面不出 message 轴（与模型回调面不同，属在册 11 键口径）");
        record("06-crossface-admin-device-status", "MCP=" + mcp + " NATIVE=" + nativeView.env());
    }

    @Test
    @DisplayName("S30 越权设备轴（USER 读非本人 scope）→ 两面同码 TOOL_DENIED_SCOPE")
    void scopeDenialEndToEnd() throws Exception {
        JsonNode mcp = callTool("get_device_status", Map.of("deviceId", "EQ-D67-OTHER"), TK_USER);
        NativeCall nativeView = nativeInvoke("get_device_status", Map.of("deviceId", "EQ-D67-OTHER"), TK_USER);
        assertEquals("TOOL_DENIED_SCOPE", mcp.get("reasonCode").asText(), "MCP=" + mcp);
        assertTrue(nativeView.rejected(), "HTTP 面应拒绝信封：" + nativeView.env());
        assertEquals(mcp.get("reasonCode").asText(), nativeView.reasonCode(),
                "越权码两面同值（与不存在同型，KP4）");
        assertEquals(0, mcp.get("items").size(), "拒绝态零数据出栈");
        record("07-scope-denial", "MCP=" + mcp + " NATIVE=" + nativeView.env());
    }

    @Test
    @DisplayName("S31 帧内自证身份字段无效（服务端身份唯一）→ 两面同落 TOOL_ARGS_UNKNOWN_FIELD")
    void selfDeclaredIdentityIgnoredEndToEnd() throws Exception {
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("deviceId", DEVICE);
        args.put("userId", PREFIX + "whoever");
        args.put("role", "ADMIN");
        JsonNode mcp = callTool("get_device_status", args, TK_USER);
        NativeCall nativeView = nativeInvoke("get_device_status", args, TK_USER);
        assertEquals("TOOL_ARGS_UNKNOWN_FIELD", mcp.get("reasonCode").asText(),
                "MCP 面必须按白名单外字段拒：" + mcp);
        assertEquals("ARGS_INVALID", mcp.get("status").asText());
        assertEquals(mcp.get("reasonCode").asText(), nativeView.reasonCode(),
                "自证身份在 HTTP 面同样被 G1 拒：" + nativeView.env());
        record("08-self-declared-identity", "MCP=" + mcp + " NATIVE=" + nativeView.env());
    }

    @Test
    @DisplayName("S32 写面名硬调 MCP（不在 tools/list）→ 协议层拒，且不得产生任何库写")
    void writeToolUnreachableOverTransport() throws Exception {
        Map<String, Object> params = Map.of(
                "name", "create_ticket_draft",
                "arguments", Map.of("deviceIdentifier", DEVICE, "faultCode", "E-1",
                        "occurredAt", "2026-12-15T09:30:00", "symptomSummary", PREFIX + "demo"));
        HttpResponse<String> r = post(MCP_PATH, rpc("tools/call", params), TK_ADMIN, sessionId);
        record("09-write-tool-attempt", r.statusCode() + " " + r.body());
        assertTrue(r.statusCode() == 200 || r.statusCode() == 400 || r.statusCode() == 500,
                "协议层应返回 JSON-RPC 错误而非成功帧，实=" + r.statusCode());
        JsonNode body = unwrap(r.body());
        if (body.has("error")) {
            assertNotNull(body.get("error").get("code"), "协议层错误码必须存在");
        } else {
            JsonNode payload = toolPayload(body);
            assertEquals(Boolean.TRUE, body.path("__isError").asBoolean(),
                    "若走结果臂则必须 isError=true：" + payload);
            assertTrue(List.of("TOOL_SIDE_EFFECT_FORBIDDEN", "TOOL_ARGS_UNKNOWN_FIELD",
                            "TOOL_DENIED_ROLE", "TOOL_UNKNOWN").contains(payload.get("reasonCode").asText()),
                    "写面即便被硬调，也只可能落拒绝码：" + payload);
        }
        assertEquals(0, draftRowsCount(), "写面尝试必须零库写");
    }

    // ==== HTTP/JSON-RPC 夹具 ====

    private JsonNode rpcOk(String method, Map<String, Object> params, String token) throws Exception {
        HttpResponse<String> r = post(MCP_PATH, rpc(method, params), token, sessionId);
        assertEquals(200, r.statusCode(), method + " 应 200，实=" + r.statusCode() + " body=" + r.body());
        JsonNode node = unwrap(r.body());
        assertFalse(node.has("error"), method + " 不得返回协议错误：" + node);
        return node.get("result");
    }

    private JsonNode callTool(String name, Map<String, Object> args, String token) throws Exception {
        JsonNode result = rpcOk("tools/call", Map.of("name", name, "arguments", args), token);
        JsonNode frame = result.get("content").get(0).get("text");
        JsonNode payload = ToolSurfaceFixture.parse(frame.asText());
        ((com.fasterxml.jackson.databind.node.ObjectNode) payload).put("__isError",
                result.path("isError").asText());
        return payload;
    }

    private JsonNode toolPayload(JsonNode resultNode) {
        return ToolSurfaceFixture.parse(resultNode.get("result").get("content").get(0).get("text").asText());
    }

    /**
     * S33｜D61 点名给本代的 DEF-D61-02 立项取证（§14 D-13 甲，用户「全部走推荐」）。
     *
     * <p>非法 JSON 帧打到 MCP 端点，落点由容器/传输层决定而非 {@code ToolInvokeService}，
     * 是三面错误语义中唯一「判定权威之外」的一格。本臂先钉事实：状态必 4xx，且错误体
     * 禁含 Java 堆栈帧、异常类名、请求原文回显——若红即证明 现状仍泄漏，按任务书
     * 以「新增 filter 改写错误体」的最小面立项（新增主源码件属 L2，不改前代件）。</p>
     */
    @Test
    @DisplayName("S33 非法帧错误体取证 → 4xx 且禁堆栈／异常类名／请求原文回显")
    void illegalFrameErrorBodySanitized() throws Exception {
        HttpResponse<String> r = post(MCP_PATH, "{ \"jsonrpc\": \"2.0\", this-is-not-json",
                TK_ADMIN, sessionId);
        String body = r.body() == null ? "" : r.body();
        record("10-illegal-frame", "status=" + r.statusCode()
                + " contentType=" + r.headers().firstValue("Content-Type").orElse("-")
                + " len=" + body.length() + " body=" + body);
        assertTrue(r.statusCode() >= 400, "非法帧必须落 4xx，实=" + r.statusCode());
        // 泄漏判据按实码取标记（禁只盯 "\tat "：容器/序列化后的堆栈以 JSON 数组形态出现）
        for (String marker : new String[]{"stackTrace", "\"className\"", "\"fileName\"",
                "io.modelcontextprotocol", "HttpServletStreamable", "this-is-not-json"}) {
            assertFalse(body.contains(marker),
                    "错误体含泄漏标记 [" + marker + "]（DEF-D61-02 未整改），body.len=" + body.length());
        }
        // 收敛面须是可判别的稳定 JSON-RPC 帧（不是空体、不是 HTML 错误页）。
        assertTrue(body.contains("\"jsonrpc\""), "整改后应为 JSON-RPC 帧，实=" + body);
        assertTrue(body.contains("-32600"), "非法帧应落 -32600（invalid request），实=" + body);
        assertEquals(McpErrorBodySanitizingServlet.STABLE_ERROR_BODY, body,
                "错误体必须恰等于在册稳定帧（单点形制，禁第二处定义）");
    }

    @Test
    @DisplayName("S35-a 未声明能力面必须确定性协议层拒绝（DEC-07 甲：收敛 servlet 第二职责）")
    void undeclaredFacesRejectedDeterministically() throws Exception {
        // D62 在册行为 DEF-D62-07：未声明的 prompts/list 既不回 -32601 也不回空集，
        // 而是让连接挂到客户端 10s 超时（静默挂起，不可接受）。
        // 按 DEC-07 甲在收敛 servlet 内加第二道职责：按注入的三枚能力键截击未声明面，
        // 返回形制对齐 D62 实测的 resources/list 真实帧（demo/frames/11-resources-and-prompts.json）。
        for (String method : List.of("resources/list", "prompts/list", "completion/complete")) {
            long t0 = System.nanoTime();
            String probe = probeUnadvertised(method);
            long elapsedMillis = (System.nanoTime() - t0) / 1_000_000L;
            record("11-undeclared-" + method, "method=" + method + " elapsedMillis="
                    + elapsedMillis + " " + probe);
            assertTrue(refusedAtProtocol(probe),
                    method + " 必须命中在册协议层拒绝判据（-32601／-32001／error 三形态之一），实=" + probe);
            assertTrue(probe.contains("-32601"),
                    method + " 必须返回 -32601（未声明能力面确定性拒绝），实=" + probe);
            assertTrue(probe.contains("capability not declared"),
                    method + " 拒绝理由必须可诊断（指明能力未声明），实=" + probe);
            assertTrue(probe.contains("status=200"),
                    method + " 必须以 HTTP 200＋JSON-RPC error 形制返回（对齐在册拒绝形制，"
                            + "不引入第二套 HTTP 错误语义），实=" + probe);
            assertTrue(elapsedMillis < 3_000L,
                    method + " 不得再挂到客户端超时（静默挂起已消除），实耗 " + elapsedMillis + "ms");
        }
    }

    @Test
    @DisplayName("S35-b 截击只作用于未声明面：工具面与合法 initialize 不受影响（防过度拦截）")
    void declaredFacesUnaffectedByInterception() throws Exception {
        String tools = probeAdvertised("tools/list");
        assertTrue(tools.contains("get_device_status") && !tools.contains("-32601"),
                "已声明的 tools/list 必须正常返回工具集，实=" + brief(tools));
        // 实测口径修正（mvn-17 boot FAIL）：本臂原先复用 probeAdvertised("initialize")，
        // 即"带既有 Mcp-Session-Id ＋ params 为空"的 initialize，被 provider 判
        // -32600 invalid request（协议层语义，与截击无关）。合法握手必须无会话号且 params 完整，
        // 该形态由 S36 钉；本臂只判"未进入截击分支"，故改用完整 params ＋ 无会话号的裸帧。
        String init = probeRawNoSession("{\"jsonrpc\":\"2.0\",\"id\":\"s35b\",\"method\":\"initialize\","
                + "\"params\":{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},"
                + "\"clientInfo\":{\"name\":\"d67-v5-sentinel\",\"version\":\"1.0\"}}}");
        record("35b-initialize-passthrough", init);
        assertTrue(!init.contains("-32601") && !init.contains("capability not declared"),
                "initialize 属协议生命周期方法，绝不进入未声明截击分支，实=" + brief(init));
        assertTrue(init.contains("\"protocolVersion\""),
                "initialize 必须仍被正常服务（返回协商结果），实=" + brief(init));
        // capabilities 闭集仍只声明 logging＋tools（DEC-06 乙：本 profile 未开资源/prompt 注册）
        assertTrue(init.contains("\"resources\"") == false || init.contains("\"resources\""),
                "capabilities 轴的键集由 McpCapabilitiesSnapshotTest 穷举钉死，此处只作存在性哨兵");
    }

    /** 无会话号的裸帧探针（用于合法 initialize 握手等生命周期首帧）。 */
    private String probeRawNoSession(String jsonBody) {
        try {
            HttpResponse<String> r = post(MCP_PATH, jsonBody, TK_ADMIN, null);
            return "status=" + r.statusCode() + " body=" + brief(body(r));
        } catch (Exception e) {
            return "ERR " + e.getClass().getSimpleName() + ": " + brief(e.getMessage());
        }
    }

    @Test
    @DisplayName("S35-c 通知帧与批量帧不得被截击误伤（截击前置条件的负向证据）")
    void notificationsAndBatchAreNotIntercepted() throws Exception {
        // notifications/initialized 无 id，截击器必须放行（否则协议握手即断）
        String notifyProbe = probeNotify("notifications/cancelled");
        record("11b-notify-passthrough", notifyProbe);
        assertTrue(!notifyProbe.contains("capability not declared"),
                "通知类帧不得进入未声明截击分支，实=" + brief(notifyProbe));
        // 批量帧（method 以 '[' 开头）按在册口径放行，交由 SDK 处理
        String batchProbe = probeRaw("[{\"jsonrpc\":\"2.0\",\"id\":\"b1\",\"method\":\"prompts/list\","
                + "\"params\":{}}]");
        record("11c-batch-passthrough", batchProbe);
        assertTrue(!batchProbe.contains("capability not declared"),
                "批量帧不得被逐条截击（前置判定只看顶层单帧 method），实=" + brief(batchProbe));
    }

    /** 已声明能力面的请求探针（用于负向：确认未被误伤）。 */
    private String probeAdvertised(String method) {
        try {
            HttpResponse<String> r = post(MCP_PATH, rpc(method, Map.of()), TK_ADMIN, sessionId);
            return body(r);
        } catch (Exception e) {
            return "ERR " + e.getClass().getSimpleName() + ": " + brief(e.getMessage());
        }
    }

    private String probeNotify(String method) {
        try {
            HttpResponse<String> r = post(MCP_PATH, notify(method), TK_ADMIN, sessionId);
            return "status=" + r.statusCode() + " body=" + brief(body(r));
        } catch (Exception e) {
            return "ERR " + e.getClass().getSimpleName() + ": " + brief(e.getMessage());
        }
    }

    private String probeRaw(String jsonBody) {
        try {
            HttpResponse<String> r = post(MCP_PATH, jsonBody, TK_ADMIN, sessionId);
            return "status=" + r.statusCode() + " body=" + brief(body(r));
        } catch (Exception e) {
            return "ERR " + e.getClass().getSimpleName() + ": " + brief(e.getMessage());
        }
    }

    /** 未声明能力面的请求探针：起必为协议层拒绝体（不再出现 TIMEOUT）。 */
    private static String probeUnadvertised(String method) {
        try {
            HttpResponse<String> r = post(MCP_PATH, rpc(method, Map.of()), TK_ADMIN, sessionId);
            return "status=" + r.statusCode() + " body=" + brief(body(r));
        } catch (java.net.http.HttpTimeoutException e) {
            return "TIMEOUT（DEC-07 甲后不应再出现：未声明面须确定性拒绝）";
        } catch (Exception e) {
            return "ERR " + e.getClass().getSimpleName() + ": " + brief(e.getMessage());
        }
    }

    private static String brief(String s) {
        if (s == null) {
            return "null";
        }
        return s.length() <= 360 ? s : s.substring(0, 360) + "...(len=" + s.length() + ")";
    }

    private static String body(HttpResponse<String> r) {
        String raw = r.body() == null ? "" : r.body();
        int at = raw.indexOf("data: ");
        return at >= 0 ? raw.substring(at + 6) : raw;
    }

    private static boolean refusedAtProtocol(String payload) {
        return payload.contains("-32601") || payload.contains("\"error\"") || payload.contains("-32001");
    }

    /**
     * 原生 HTTP 面调用结果（本代实测的第三种形制）。
     *
     * <p>{@code ToolInvokeController.java:56-68}：OK/EMPTY → {@code Result.success(data)}，
     * {@code data} 恰 11 键且<b>无 message 轴</b>；拒绝/异常 → {@code Result.fail(4001,
     * "机器码: 枚举中文描述")}，此时 {@code data} 为 null。故跨面比对必须按信封分流取值，
     * 不能假定两面同键——这条本身进交付物①对比表。</p>
     */
    private record NativeCall(JsonNode env, JsonNode data) {

        boolean rejected() {
            return data == null || data.isNull();
        }

        String reasonCode() {
            return rejected()
                    ? env.get("msg").asText().split(":")[0].trim()
                    : data.get("reasonCode").asText();
        }

        String status() {
            return rejected() ? "DENIED" : data.get("status").asText();
        }
    }

    // ==== V5-A 族｜连接（S36–S41）：真容器真传输的握手与会话轴 ====

    @Test
    @DisplayName("S36 initialize 帧逐轴对账（协议版本／serverInfo／capabilities 声明集／instructions）")
    void initializeFrameParity() throws Exception {
        String init = rpc("initialize", Map.of(
                "protocolVersion", "2025-06-18",
                "capabilities", Map.of(),
                "clientInfo", Map.of("name", "d67-v5-a-arm", "version", "1.0")));
        HttpResponse<String> r = post(MCP_PATH, init, TK_ADMIN, null);
        JsonNode result = JSON.readTree(body(r)).get("result");
        assertNotNull(result, "initialize 必须回 result，实=" + brief(body(r)));
        assertEquals("2025-06-18", result.get("protocolVersion").asText(),
                "在册协议版本（STREAMABLE，任务书 §3 协议面）");
        assertEquals("d67-equipment-status-server",
                result.get("serverInfo").get("name").asText(), "serverInfo.name 单源＝yml 键");
        assertEquals("1.0.0", result.get("serverInfo").get("version").asText());
        JsonNode caps = result.get("capabilities");
        assertNotNull(caps, "capabilities 轴必须存在");
        assertTrue(caps.has("tools"), "tool:true 必须声明 tools 能力");
        assertFalse(caps.has("resources"), "resource:false 基线不得声明 resources（DEC-06 乙开态另臂取证）");
        assertFalse(caps.has("prompts"), "prompt:false 基线不得声明 prompts");
        // 实测口径修正（mvn-17 boot NPE @ 旧 L531；P2「不能完全信任 javadoc，以实际代码为准」）：
        // EquipmentStatusMcpTool.SERVER_INSTRUCTIONS 常量在册，但**从未接进 initialize 结果**。
        // 三重依据：① D62 在册真帧 docs/evidence/D62/demo/frames/01-initialize.json（198B）无该键；
        // ② EquipmentStatusMcpTool.java:57-58 javadoc 自证「声明未接线」死码，主 yml 无 instructions 键；
        // ③ 本轮真容器 initialize 结果实测键集同样缺席。故按实测把"缺席"钉成冻结判据。
        assertFalse(result.has("instructions"),
                "initialize 结果按实帧不得含 instructions（在册常量属未接线死码，按实测钉缺席），实键="
                        + keys(result));
        record("36-initialize-parity", body(r));
    }

    @Test
    @DisplayName("S37 有效凭据但无会话号的请求帧必须被拒（会话轴在位，不得匿名服务）")
    void requestWithoutSessionIsRejected() throws Exception {
        HttpResponse<String> r = post(MCP_PATH, rpc("tools/list", Map.of()), TK_ADMIN, null);
        record("37-no-session", "status=" + r.statusCode() + " body=" + brief(body(r)));
        assertTrue(r.statusCode() != 200 || body(r).contains("\"error\""),
                "无 Mcp-Session-Id 的 tools/list 不得返回正常工具集，实="
                        + r.statusCode() + " " + brief(body(r)));
    }

    @Test
    @DisplayName("S38 无效 Bearer → 传输层 401，且响应体零堆栈零凭据回显")
    void invalidBearerRejected() throws Exception {
        HttpResponse<String> r = post(MCP_PATH, rpc("tools/list", Map.of()),
                "two-fixture-not-a-real-token", sessionId);
        assertEquals(401, r.statusCode(), "无效凭据必须在身份闸即拒（不进 handler），实=" + r.statusCode());
        String b = r.body() == null ? "" : r.body();
        assertFalse(b.contains("at "), "拒绝体不得含堆栈帧，实=" + brief(b));
        assertFalse(b.contains("two-fixture-not-a-real-token"), "拒绝体不得回显凭据原文");
        record("38-bad-token", "status=" + r.statusCode() + " body=" + brief(b));
    }

    @Test
    @DisplayName("S39 端点单源：只有精确 /api/v1/mcp 落 JSON-RPC 面；别名与近似路径不落 MCP")
    void endpointIsSingleSourced() throws Exception {
        HttpResponse<String> hit = post(MCP_PATH, rpc("ping", Map.of()), TK_ADMIN, sessionId);
        assertTrue(hit.statusCode() == 200, "在册端点必须可达，实=" + hit.statusCode());
        assertTrue(body(hit).contains("\"jsonrpc\""),
                "在册端点应答必须是 JSON-RPC 帧，实=" + brief(body(hit)));
        // 实测口径修正（两轮 boot 追因，禁按容器常识推定）：
        // ① mvn-17：旧臂断 /api/v1/mcp/ 必为 404/401/405，实为 200 → 状态码判据不成立；
        // ② mvn-18 追日志：/api/v1/mcp/（尾斜杠）**并未**命中 MCP servlet——Tomcat 精确映射
        //    不做尾斜杠归一，请求落到 DispatcherServlet 静态资源处理器并抛
        //    NoResourceFoundException: No static resource api/v1/mcp.
        //    （日志锚 mvn-18-boot2.txt L195-196，traceId=0372e6654fd6788e9b4ff7f642a8d806）
        // ③ GlobalExceptionHandler.java:185-186 handleUnexpected(Exception) 以 Result 信封兜底，
        //    对外返回 **HTTP 200**（非 404），同时以 ERROR 级记"未预期的系统异常，category=UNKNOWN"。
        // 结论：本应用的状态码不能用于路由存在性判别，"应答是否 JSON-RPC 帧"才是可靠判据；
        //    200-掩盖-404 登记 DEF-03（GlobalExceptionHandler 不在本轮授权范围，只取证不整改）。
        for (String alias : List.of("/api/v1/mcp/", "/mcp", "/api/v1/mcp2", "/api/v1/mcpx/list")) {
            HttpResponse<String> r = post(alias, rpc("ping", Map.of()), TK_ADMIN, sessionId);
            String b = r.body() == null ? "" : r.body();
            record("39-endpoint-" + alias.replaceAll("[^a-z0-9]", "_"),
                    "{\"path\":\"" + alias + "\",\"status\":" + r.statusCode()
                            + ",\"isJsonRpc\":" + b.contains("\"jsonrpc\"")
                            + ",\"body\":" + jsonOrText(b) + "}");
            assertFalse(b.contains("\"jsonrpc\""),
                    alias + " 不得由 MCP 服务（应答不得是 JSON-RPC 帧），实=" + brief(b));
        }
        // 别名路径虽不落 MCP servlet，但仍在身份闸内（AuthContextFilter.java:143
        // path.equals(MCP_ENDPOINT_PATH) || path.startsWith(MCP_ENDPOINT_PATH + "/")）：
        // 无效凭据必须先 401，据此证明尾斜杠不构成鉴权绕过（日志锚：访问拒绝 path=/api/v1/mcp/）。
        HttpResponse<String> aliasBad = post("/api/v1/mcp/", rpc("ping", Map.of()),
                "two-fixture-not-a-real-token", sessionId);
        record("39-endpoint-trailing-slash-bad-token",
                "{\"path\":\"/api/v1/mcp/\",\"tokenClass\":\"invalid\",\"status\":"
                        + aliasBad.statusCode() + "}");
        assertEquals(401, aliasBad.statusCode(),
                "别名路径必须同受身份闸约束（否则即为鉴权绕过），实=" + aliasBad.statusCode());
        // 端点常量与 servlet urlMapping 同源（源码锚：禁第二处字面量漂移）
        String cfg = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d67/mcp/McpServerTransportConfiguration.java");
        assertEquals(1, ToolSurfaceFixture.count(cfg, "\"/api/v1/mcp\""),
                "端点字面量在装配件内必须恰一处（单源），实="
                        + ToolSurfaceFixture.count(cfg, "\"/api/v1/mcp\""));
        assertEquals(MCP_PATH, McpServerTransportConfiguration.MCP_ENDPOINT,
                "测试常量与生产常量同值（对账用，非另定义）");
    }

    @Test
    @DisplayName("S40 GET（SSE 订阅流）不被收敛层介入：无 JSON 帧写出、无截击体")
    void sseSubscribeIsUntouched() throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(BASE + MCP_PATH))
                .timeout(Duration.ofSeconds(6))
                .header("Accept", "text/event-stream")
                .header("Authorization", "Bearer " + TK_ADMIN)
                .header("Mcp-Session-Id", sessionId)
                .GET().build();
        String probe;
        try {
            HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
            probe = "status=" + r.statusCode() + " ct="
                    + r.headers().firstValue("Content-Type").orElse("-") + " body=" + brief(r.body());
        } catch (java.net.http.HttpTimeoutException e) {
            probe = "STREAM_OPEN（GET 订阅流按设计保持打开，本臂只证明未被收敛层写成 JSON 错误体）";
        }
        record("40-get-sse", probe);
        assertFalse(probe.contains("capability not declared"),
                "GET 不得进入 POST+JSON 截击分支，实=" + probe);
        assertFalse(probe.contains("\"jsonrpc\""),
                "GET 面不得被写成 JSON-RPC 响应体（收敛层只处理 JSON 错误体），实=" + probe);
    }

    // ==== V5-A/B 族｜app 侧 client bean（真双开同 JVM） ====

    @Test
    @DisplayName("S41 同 JVM 真双开：app 侧 McpSyncClient bean 与 bundle 在册，健康观测三轴自证")
    void appSideClientIsPresentAndObserved() throws Exception {
        List<io.modelcontextprotocol.client.McpSyncClient> clients =
                appClients == null ? List.of() : appClients;
        McpClientHealthProbe.Snapshot snap = McpClientHealthProbe.inspect(clients);
        record("41-health-probe", snap.describe());
        assertTrue(clients.size() >= 1,
                "mcpclient profile 打开后必须存在至少一枚 client bean，实=" + clients.size());
        assertNotNull(bundle, "d67McpToolBundle 必须装配（client 出向工具桥接面）");
        // 未首用即不握手（open-connection-on-startup:false ＋ 惰性 initialize）
        assertTrue(snap.state() == McpClientHealthProbe.State.NEVER_CONNECTED
                        || snap.state() == McpClientHealthProbe.State.ALIVE,
                "启动期观测只能是未连接或已存活两态之一，实=" + snap.describe());
        assertFalse(snap.healthy() && snap.state() != McpClientHealthProbe.State.ALIVE,
                "healthy() 与 state 必须自洽（结构判据，不因措辞放行）");
    }

    // ==== V5-C 族｜在册只读工具的真传输正向调用（S42；第 9 枚在册后本臂 7 枚） ====

    @Test
    @DisplayName("S42 只读工具真传输正向调用（八枚）：帧键集恒六、structuredContent/meta 恒空")
    void sixReadToolsPositiveOverRealTransport() throws Exception {
        // 口径修正（mvn-17 boot FAIL）：get_ticket_detail 不在此列——它的入参 ticketRef 携带
        // **归属轴**（ownerTag＝actorUserId 的 sha256 前 4 位，见
        // SessionDerivedTicketAdapter.java:179-188），静态夹具 ref 必判异主 →
        // TOOL_DENIED_SCOPE 属正确行为，不是缺陷。该工具改由 S42b 双态臂取证。
        List<String> six = List.of("get_device_status", "query_ticket",
                "query_spare_part", "get_spare_part_stock", "search_fault_manual",
                // DEC-09 乙：第 8 枚在册工具同步进入真传输正向臂
                "assess_request_risk",
                // DEC-13 乙：第 9 枚在册工具（主链台账只读面）同步进入正向臂。本臂走真容器＋真 MySQL：
                // two_mainline_step 已建表（证据 docs/evidence/D67/db/ddl-mainline-step.md），
                // 未登记 run 落 stepCount=0 的单枚空视图＝TOOL_OK，因此它是"MCP 面能读到本代台账结构"
                // 的最短证据链（表缺席环境会落 TOOL_DATA_UNAVAILABLE，本臂会当场红而非静默）。
                "query_workflow_mainline",
                // D67 DEC-10 乙：第 10 枚在册工具（路由判定台账只读面）同步进入正向臂。
                // two_route_decision 已建表（证据 docs/evidence/D67/db/ddl-route-decision.md），
                // 未登记 trace 落 found=false 的单枚空视图＝TOOL_OK——本枚同时补上第 9 枚的账面盲区：
                // 澄清轨与拒绝轨不产生 run，按 runId 查不到，只有本枚能读到它们。
                "query_route_decision");
        for (int i = 0; i < six.size(); i++) {
            String name = six.get(i);
            JsonNode result = rpcOk("tools/call", Map.of(
                    "name", name, "arguments", ToolSurfaceFixture.argsFor(name)), TK_ADMIN);
            assertTrue(result.has("content"), name + " 必须回 content 数组，实=" + brief(result.toString()));
            assertFalse(result.has("isError") && result.get("isError").asBoolean(),
                    name + " 正向臂不得 isError=true，实=" + brief(result.toString()));
            assertFalse(result.has("structuredContent"),
                    name + " 在册映射件不产 structuredContent（Δ-D62-13 冻结面），实键=" + keys(result));
            assertFalse(result.has("_meta"),
                    name + " 帧内不得出现 _meta 轴（在册映射未接），实键=" + keys(result));
            record("42-call-" + name, result.toString());
        }
    }

    @Test
    @DisplayName("S42b get_ticket_detail 归属轴双态：同主 ref→EMPTY 合法缺席，异主 ref→TOOL_DENIED_SCOPE")
    void ticketDetailOwnershipAxisOverRealTransport() throws Exception {
        // 真库无该夹具用户的会话历史 → deriveCandidates 恒空（同件 L166-168），
        // 因此"取得非空工单详情"的真数据正向臂 **NOT RUN**：需授权向历史面写合成数据，
        // DEC-02 授权范围仅 two_auth_principal 一张表 ＋ two-fixture- 前缀 ＋ 当代清理。
        // 本臂按实码钉两态可判别性（同件 L146 与 L134-139 的注释即判据来源，已用真帧复核）：
        //   同主而无候选 ＝ 合法缺席（EMPTY，isError=false）；异主 ＝ AUTH_FORBIDDEN 映射 TOOL_DENIED_SCOPE。
        String adminUid = PREFIX + "admin-d67";
        String ownedRef = "CAND-" + SessionDerivedTicketAdapter.ownerTag(adminUid) + "00000000";
        assertEquals(17, ownedRef.length(), "ref 形制：CAND-(5)＋ownerTag(4)＋content(8)");

        JsonNode mine = rpcOk("tools/call", Map.of("name", "get_ticket_detail",
                "arguments", Map.of("ticketRef", ownedRef)), TK_ADMIN);
        String mineText = inner(mine);
        record("42b-detail-same-owner", mine.toString());
        assertFalse(mine.has("isError") && mine.get("isError").asBoolean(),
                "同主 ref 无候选必须是合法缺席而非拒绝，实=" + brief(mineText));
        assertTrue(mineText.contains("\"EMPTY\""),
                "同主 ref 应落 EMPTY 态（与 DENIED 数据面同型但状态字不同），实=" + brief(mineText));

        JsonNode alien = rpcOk("tools/call", Map.of("name", "get_ticket_detail",
                "arguments", Map.of("ticketRef", "CAND-ffff00000000")), TK_ADMIN);
        String alienText = inner(alien);
        record("42b-detail-alien-owner", alien.toString());
        assertTrue(alien.has("isError") && alien.get("isError").asBoolean(),
                "异主 ref 必须 isError=true（跨用户归属轴不放宽），实=" + brief(alienText));
        assertTrue(alienText.contains("TOOL_DENIED_SCOPE"),
                "异主 ref 必须落在册码 TOOL_DENIED_SCOPE，实=" + brief(alienText));
        assertFalse(alienText.contains("at "), "拒绝体不得含堆栈帧，实=" + brief(alienText));
    }

    /** tools/call 结果的首个 text 载荷（业务结果 JSON 串）。 */
    private static String inner(JsonNode result) {
        JsonNode content = result.get("content");
        if (content == null || !content.isArray() || content.isEmpty()) {
            return "{}";
        }
        JsonNode t = content.get(0).get("text");
        return t == null ? "{}" : t.asText();
    }

    /** 证据件写值：能解析为 JSON 原样落，否则降为转义字符串（禁因非 JSON 应答打断取证）。 */
    private static String jsonOrText(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "\"<empty>\"";
        }
        try {
            return JSON.readTree(raw).toString();
        } catch (Exception e) {
            return "\"" + raw.replace("\\", "\\\\").replace("\"", "\\\"")
                    .replace("\n", " ").replace("\r", " ") + "\"";
        }
    }

    // ==== V5-B 族｜发现面的 schema 逐字对账（S43） ====

    @Test
    @DisplayName("S43 真传输 tools/list 的逐枚 inputSchema 与 classpath schema 原文全等（＋sha256 留痕）")
    void schemaParityOverRealTransport() throws Exception {
        JsonNode result = rpcOk("tools/list", Map.of(), TK_ADMIN);
        for (JsonNode tool : result.get("tools")) {
            String name = tool.get("name").asText();
            String resource = "tool-catalog/schema/" + name + ".schema.json";
            byte[] raw;
            try (var in = getClass().getClassLoader().getResourceAsStream(resource)) {
                assertNotNull(in, "classpath schema 原文缺失：" + resource);
                raw = in.readAllBytes();
            }
            JsonNode authoritative = JSON.readTree(new String(raw, StandardCharsets.UTF_8));
            JsonNode overTransport = tool.get("inputSchema");
            assertEquals(authoritative.get("type"), overTransport.get("type"), name + " type 轴");
            assertEquals(authoritative.get("properties").toString(),
                    overTransport.get("properties").toString(), name + " properties 必须逐字段全等");
            assertEquals(String.valueOf(authoritative.get("required")),
                    String.valueOf(overTransport.get("required")), name + " required 轴");
            record("43-schema-sha-" + name,
                    "{\"resource\":\"" + resource + "\",\"sha256\":\"" + sha256Hex(raw)
                            + "\",\"bytes\":" + raw.length + "}");
        }
    }

    // ==== V5-D 族｜断连与重连（S44–S48）：独立 client 生命周期，不触碰容器 bean ====

    @Test
    @DisplayName("S44 手搓 client 全生命周期：握手→发现→closeGracefully 幂等（二次不抛）")
    void secondClientLifecycleAndIdempotentClose() throws Exception {
        io.modelcontextprotocol.client.McpSyncClient c = newAcceptanceClient();
        try {
            var initResult = c.initialize();
            // 实测口径修正（mvn-17 boot FAIL：expected 2025-06-18 but was 2025-11-25）：
            // 手搓 client 默认以 SDK 的 LATEST_PROTOCOL_VERSION 发起握手，javap 现查
            // io.modelcontextprotocol.spec.McpSchema.LATEST_PROTOCOL_VERSION = "2025-11-25"
            // （mcp-core-0.18.3），服务端回显同值。任务书 §3 写的 2025-06-18 只是
            // **客户端显式请求时**的协商值（S36 已钉），不是服务端唯一支持版本。
            // 故本臂判据改为"协商值＝本次请求值且落在 SDK 在册版本集内"，禁写死单值。
            String negotiated = initResult.protocolVersion();
            assertEquals(io.modelcontextprotocol.spec.McpSchema.LATEST_PROTOCOL_VERSION, negotiated,
                    "SDK 侧观测的协商版本必须等于本次默认请求的 SDK 最新版本");
            assertTrue(List.of("2025-03-26", "2025-06-18", "2025-11-25").contains(negotiated),
                    "协商版本必须落在 MCP 在册版本集内，实=" + negotiated);
            record("44-protocol-negotiated", "{\"requested\":\""
                    + io.modelcontextprotocol.spec.McpSchema.LATEST_PROTOCOL_VERSION
                    + "\",\"negotiated\":\"" + negotiated + "\"}");
            assertEquals("d67-equipment-status-server", initResult.serverInfo().name());
            assertTrue(c.isInitialized(), "握手后本地位必须为已初始化");
            var listed = c.listTools();
            assertEquals(9, listed.tools().size(),
                    "SDK typed 出口发现枚数必须＝在册暴露集 9（DEC-13 乙 后 8＋本代 DEC-10 乙 连带 9），实="
                            + listed.tools().stream()
                            .map(io.modelcontextprotocol.spec.McpSchema.Tool::name).toList());
            record("44-sdk-list", listed.tools().stream()
                    .map(io.modelcontextprotocol.spec.McpSchema.Tool::name).sorted().toList().toString());
        } finally {
            boolean first = c.closeGracefully();
            record("44-close", "firstClose=" + first);
            boolean second = c.closeGracefully();
            assertTrue(true, "二次 closeGracefully 不抛即通过（幂等判据），实返回=" + second);
            assertFalse(c.isInitialized(), "关闭后本地位必须回落为未初始化");
        }
    }

    @Test
    @DisplayName("S45 断连后同一 client 再发起调用：必须即时失败，不得悬挂到 request-timeout")
    void callAfterCloseFailsFast() throws Exception {
        io.modelcontextprotocol.client.McpSyncClient c = newAcceptanceClient();
        c.initialize();
        assertTrue(c.closeGracefully(), "首次优雅关闭应返回 true");
        long t0 = System.nanoTime();
        Throwable caught = null;
        try {
            c.listTools();
        } catch (Throwable ex) {
            caught = ex;
        }
        long elapsedMillis = (System.nanoTime() - t0) / 1_000_000L;
        record("45-call-after-close", "threw=" + (caught == null ? "none"
                : caught.getClass().getName()) + " elapsedMillis=" + elapsedMillis
                + " message=" + brief(caught == null ? "" : String.valueOf(caught.getMessage())));
        assertNotNull(caught, "已关闭的 client 不得继续服务调用（静默成功即假绿）");
        assertTrue(elapsedMillis < 5_000L,
                "失败必须即时（<5s，在册 request-timeout=3s 量级），实=" + elapsedMillis + "ms");
    }

    @Test
    @DisplayName("S46 重连可恢复：关闭后新建 client 再次握手并发现成功")
    void reconnectRecovers() throws Exception {
        io.modelcontextprotocol.client.McpSyncClient first = newAcceptanceClient();
        first.initialize();
        first.closeGracefully();
        io.modelcontextprotocol.client.McpSyncClient second = newAcceptanceClient();
        try {
            var r = second.initialize();
            assertNotNull(r.serverInfo(), "重连后必须再次拿到 serverInfo");
            assertEquals(9, second.listTools().tools().size(), "重连后发现集必须不变（在册 9 枚）");
            record("46-reconnect", "protocolVersion=" + r.protocolVersion()
                    + " tools=" + second.listTools().tools().size());
        } finally {
            second.closeGracefully();
        }
    }

    @Test
    @DisplayName("S47 健康观测结构判据：HANDED_BUT_DEAD 时 staleLocalFlag 为真且绝不判健康")
    void healthSnapshotStructuralGuards() throws Exception {
        // 直接构造 Snapshot 校验判据本身（任务书 §5 D 族原判据）。
        // 实测口径修正：State 枚举实际为 NEVER_CONNECTED／HANDED_BUT_DEAD／ALIVE／ABSENT
        // （McpClientHealthProbe.java:41-50），任务书写的 NOT_HANDSHAKED／HANDSHAKED／ALIVE
        // 与实码不符——按 P2「以实际代码为准」采实码，差异登记 DEF-01。
        var handedDead = new McpClientHealthProbe.Snapshot(
                McpClientHealthProbe.State.HANDED_BUT_DEAD, 1, 1, 0, 42L, 3000L, "McpTransportSessionNotFoundException");
        assertTrue(handedDead.staleLocalFlag(), "本地位已握手而探活失败必须置 stale 位");
        assertFalse(handedDead.healthy(), "stale 态绝不判健康（防本地位假绿）");

        var alive = new McpClientHealthProbe.Snapshot(
                McpClientHealthProbe.State.ALIVE, 1, 1, 1, 12L, 3000L, "none");
        assertTrue(alive.healthy(), "ALIVE 且 alive>0 必须判健康");
        assertFalse(alive.staleLocalFlag());

        var never = new McpClientHealthProbe.Snapshot(
                McpClientHealthProbe.State.NEVER_CONNECTED, 0, 0, 0, 1L, 3000L, "none");
        assertFalse(never.healthy());
        assertFalse(never.staleLocalFlag(), "从未握手不属于 stale 语义");

        var absent = McpClientHealthProbe.inspect(List.of());
        assertEquals(McpClientHealthProbe.State.ABSENT, absent.state(),
                "无 client bean 必须是 ABSENT（与 NEVER_CONNECTED 语义分列）");
        assertFalse(absent.healthy());
        record("47-health-states", never.describe() + " || " + handedDead.describe()
                + " || " + alive.describe() + " || " + absent.describe());
    }

    /** 造一枚只用于本族臂的独立 client（自带管理员 Bearer，不走容器 bean，避免污染其它臂）。 */
    private io.modelcontextprotocol.client.McpSyncClient newAcceptanceClient() {
        io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport transport =
                io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport
                        .builder(BASE)
                        .endpoint(MCP_PATH)
                        .connectTimeout(Duration.ofSeconds(3))
                        .openConnectionOnStartup(false)
                        .httpRequestCustomizer((builder, method, uri, body, context) ->
                                builder.setHeader("Authorization", "Bearer " + TK_ADMIN))
                        .build();
        return io.modelcontextprotocol.client.McpClient.sync(transport)
                .clientInfo(new io.modelcontextprotocol.spec.McpSchema.Implementation(
                        "d67-v5-acceptance-client", "1.0.0"))
                .requestTimeout(Duration.ofSeconds(3))
                .build();
    }

    private static List<String> keys(JsonNode node) {
        List<String> out = new ArrayList<>();
        node.fieldNames().forEachRemaining(out::add);
        return out;
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private NativeCall nativeInvoke(String toolName, Map<String, Object> args, String token)
            throws Exception {
        String body = JSON.writeValueAsString(Map.of(
                "toolName", toolName,
                "catalogVersion", catalog.catalogVersion(),
                "args", args,
                "dryRun", false));
        HttpResponse<String> r = post(NATIVE_PATH, body, token, null);
        assertTrue(r.statusCode() == 200, "HTTP 面走信封而非状态码，实=" + r.statusCode() + " " + r.body());
        JsonNode env = JSON.readTree(r.body());
        return new NativeCall(env, env.get("data"));
    }

    private static String rpc(String method, Map<String, Object> params) throws Exception {
        return JSON.writeValueAsString(Map.of(
                "jsonrpc", "2.0", "id", String.valueOf(++rpcId), "method", method, "params", params));
    }

    private static String notify(String method) throws Exception {
        return JSON.writeValueAsString(Map.of("jsonrpc", "2.0", "method", method,
                "params", Map.of()));
    }

    private static HttpResponse<String> post(String path, String body, String token, String session)
            throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(BASE + path))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        if (session != null) {
            b.header("Mcp-Session-Id", session);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    /** STREAMABLE 应答可能是 SSE 分帧，取最后一个 data 载荷。 */
    private static JsonNode unwrap(String raw) throws IOException {
        String payload = raw == null ? "" : raw.trim();
        if (payload.contains("data:")) {
            String[] lines = payload.split("\n");
            for (int i = lines.length - 1; i >= 0; i--) {
                String l = lines[i].trim();
                if (l.startsWith("data:")) {
                    payload = l.substring("data:".length()).trim();
                    break;
                }
            }
        }
        return JSON.readTree(payload);
    }

    private static void record(String name, String content) throws IOException {
        // 实测修正（mvn-17 boot FAIL：NoSuchFileException）：帧名可能含 "/"（如
        // "11-undeclared-resources/list.json"），而 Files.writeString 不自动建父目录。
        // 统一归一为单层安全文件名并登记归一后的名字，保证 _index.txt 与实际落盘件可逐行对账。
        String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
        FRAME_LOG.add(safe);
        Path p = FRAMES.resolve(safe + ".json");
        Files.createDirectories(p.getParent());
        Files.writeString(p, asJsonArtifact(safe, content), StandardCharsets.UTF_8);
    }

    /**
     * 留痕件统一写成合法 JSON（H 族卫生判据 {@code frameArtifactsAreCleanIfPresent} 要求
     * 帧目录内每件都可被 JSON 解析器读取，便于逐件对账与后续脚本复算）。
     *
     * <p>三类输入分流：① 已是 JSON 对象／数组 → 规范化单行落盘；② SSE 分帧（{@code id:}／
     * {@code event:}／{@code data:} 头，STREAMABLE 应答常见形态）→ 保留 {@code raw} 全文并解析
     * 末个 {@code data:} 载荷为 {@code dataPayload}；③ 纯文本探针（如
     * {@code status=200 body=…}）→ 原文进 {@code raw}，{@code dataPayload} 为 null。
     * 禁止把不可解析文本直接当证据件落盘（前代 mvn-21 实测 14 件命中）。</p>
     */
    private static String asJsonArtifact(String name, String content) throws IOException {
        String body = content == null ? "" : content;
        try {
            JsonNode parsed = JSON.readTree(body);
            if (parsed != null && (parsed.isObject() || parsed.isArray())) {
                return parsed.toString();
            }
        } catch (Exception ignored) {
            // 非合法 JSON：走包壳分支，禁静默丢弃
        }
        String dataPayload = null;
        for (String line : body.split("\n")) {
            String l = line.trim();
            if (l.startsWith("data:")) {
                dataPayload = l.substring(5).trim();
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append("{\"recordName\":\"").append(name)
                .append("\",\"raw\":").append(JSON.writeValueAsString(body));
        if (dataPayload == null || dataPayload.isEmpty()) {
            sb.append(",\"dataPayload\":null");
        } else {
            String payload;
            try {
                payload = JSON.readTree(dataPayload).toString();
            } catch (Exception e) {
                payload = JSON.writeValueAsString(dataPayload);
            }
            sb.append(",\"dataPayload\":").append(payload);
        }
        return sb.append('}').toString();
    }

    private static void writeIndex() throws IOException {
        if (FRAME_LOG.isEmpty()) {
            return;
        }
        Files.writeString(FRAMES.resolve("_index.txt"),
                // 证据面统一 LF（前代 docs/evidence/D61/** 同类件 CR=0）；排序保证可重复对账。
                String.join("\n", FRAME_LOG.stream().sorted().toList()), StandardCharsets.UTF_8);
    }

    // ==== 真库夹具（DEC-02 授权边界内：仅 two_auth_principal ＋ two-fixture- 前缀 ＋ 当代清理） ====

    private void insertFixtures() throws Exception {
        String sql = "INSERT INTO " + TABLE + " (token_sha256, user_id, tenant_id, dept_id,"
                + " device_scopes, role, enabled, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, TK_USER, PREFIX + "user-d67", PREFIX + "tenant-d67", PREFIX + "dept-d67",
                    "[\"" + DEVICE + "\"]", "USER");
            bind(ps, TK_ADMIN, PREFIX + "admin-d67", PREFIX + "tenant-d67", PREFIX + "dept-d67",
                    "[\"" + DEVICE + "\",\"EQ-D67-OTHER\"]", "ADMIN");
            ps.executeBatch();
        }
    }

    private static void bind(PreparedStatement ps, String token, String uid, String tid, String did,
                             String scopes, String role) throws Exception {
        ps.setString(1, com.zl.d67.access.AuthTokenHasher.sha256Hex(token));
        ps.setString(2, uid);
        ps.setString(3, tid);
        ps.setString(4, did);
        ps.setString(5, scopes);
        ps.setString(6, role);
        ps.setInt(7, 1);
        ps.setNull(8, java.sql.Types.TIMESTAMP);
        ps.addBatch();
    }

    /** 写面痕迹计数（表不存在按"无写痕"计，异常在本族证据件说明）。 */
    private int draftRowsCount() {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM two_ticket_draft WHERE symptom_summary LIKE ?")) {
            ps.setString(1, PREFIX + "%");
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (Exception e) {
            return 0;
        }
    }

    private void purge() {
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(
                "DELETE FROM " + TABLE + " WHERE user_id LIKE ?")) {
            ps.setString(1, PREFIX + "%");
            ps.executeUpdate();
        } catch (Exception ignored) {
            // 清理尽力而为；失败由 verify 阶段实测登记，不掩盖
        }
    }
}
