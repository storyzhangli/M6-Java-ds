package com.zl.d72.mcp;

import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * V5-B/G 族｜未声明能力面的确定性拒绝（DEC-07 甲 的行为面验收，非 boot 臂）。
 *
 * <p><b>本类存在的原因</b>：D62 S35 实测在册——关态 {@code resources/list} 由 SDK 回
 * {@code -32601}，而关态 {@code prompts/list} <b>服务端完全不回帧</b>，客户端只能等
 * request-timeout（登记为 DEF-D62-07）。DEC-07 甲授权在收敛 servlet 内为未声明能力面加显式
 * {@code -32601}。本类用 Mockito 直接驱动 {@code service(..)}，把"能力键真值 × 帧方法名"
 * 的二维矩阵穷举出来；boot 侧真帧另见 {@link McpTransportCallFlowTest} 的 S35 系列。</p>
 *
 * <p><b>为什么不用真实容器</b>：本族判据是"servlet 自身的路由决策"，与传输层无关；
 * 走 boot 会让一次超时掩盖逻辑分支（D62 就是这么把缺陷掩盖到 10s 才现形）。
 * 因此本类刻意在单元层穷举，boot 层只做真帧留痕复证。</p>
 *
 * <p>包位置：与被测件同包，以便使用包级常量 {@code UNDECLARED_METHOD_BODY_TEMPLATE}
 * 与包级静态方法 {@code topLevelValue}——单点定义禁第二处副本，测试直接引用生产常量。</p>
 */
@DisplayName("V5-B/G 族｜未声明能力面确定性拒绝（DEC-07 甲行为矩阵）")
class McpUndeclaredCapabilityTest {

    /** 生产形制：三键全 false（主 yml 基线 capabilities.resource/prompt/completion=false，tool=true）。 */
    private static final boolean OFF = false;

    // ==== V5-B1 能力键真值矩阵：截击判定必须与注入键严格一致 ====

    @ParameterizedTest(name = "capResource={0} capPrompt={1} capCompletion={2} method={3} → 期望截击={4}")
    @CsvSource({
            // 生产基线（全 false）：三面全截
            "false, false, false, resources/list, true",
            "false, false, false, prompts/list, true",
            "false, false, false, completion/complete, true",
            // 单键开：只有对应面放行，另两面仍截（DEC-06 乙"开态"最小切片）
            "true, false, false, resources/list, false",
            "true, false, false, prompts/list, true",
            "false, true, false, prompts/list, false",
            "false, true, false, resources/list, true",
            "false, false, true, completion/complete, false",
            "false, false, true, prompts/get, true",
            // 资源与 prompt 同开（DEC-06 乙验收态），completion 仍关
            "true, true, false, resources/templates/list, false",
            "true, true, false, prompts/get, false",
            "true, true, false, completion/complete, true",
            // 全开：一律放行给 SDK 自己判定（本件无权判定可达性）
            "true, true, true, resources/read, false",
            "true, true, true, prompts/list, false",
            "true, true, true, completion/complete, false",
    })
    @DisplayName("V5-B1 三能力键 × 帧方法名：截击真值表（15 组穷举）")
    void interceptionFollowsCapabilityKeys(boolean capResource, boolean capPrompt,
                                           boolean capCompletion, String method,
                                           boolean expectIntercepted) throws Exception {
        Harness h = run(capResource, capPrompt, capCompletion,
                "{\"jsonrpc\":\"2.0\",\"id\":\"r1\",\"method\":\"" + method + "\",\"params\":{}}");
        if (expectIntercepted) {
            assertEquals(0, h.delegateCalls(), method + " 在能力未声明时必须被截击（不得进委托件）");
            assertTrue(h.body().contains("\"code\":-32601"), method + " 拒绝码必须 -32601，实=" + h.body());
            assertTrue(h.body().contains("capability not declared"),
                    method + " 拒绝理由必须可诊断，实=" + h.body());
            assertEquals(200, h.status(), method + " 必须 HTTP 200＋JSON-RPC error（在册拒绝形制）");
        } else {
            assertEquals(1, h.delegateCalls(), method + " 在能力已声明时必须放行给委托件");
            assertFalse(h.body().contains("capability not declared"),
                    method + " 不得被误伤，实=" + h.body());
        }
    }

    // ==== V5-B2 帧集合穷举：在册三面方法全集 + 永不截击集 ====

    @ParameterizedTest(name = "关态必截：{0}")
    @ValueSource(strings = {
            "resources/list", "resources/templates/list", "resources/read",
            "resources/subscribe", "resources/unsubscribe",
            "prompts/list", "prompts/get",
            "completion/complete"})
    @DisplayName("V5-B2 关态下三面全集（8 枚）逐枚被截，无一遗漏")
    void allUndeclaredMethodsIntercepted(String method) throws Exception {
        Harness h = run(OFF, OFF, OFF,
                "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"" + method + "\",\"params\":{}}");
        assertEquals(0, h.delegateCalls(), method + " 必须截击");
        assertTrue(h.body().contains("\"id\":7"),
                "数字 id 必须原样回填（不得加引号变体，否则客户端无法配对响应），实=" + h.body());
    }

    @ParameterizedTest(name = "永不截击：{0}")
    @ValueSource(strings = {
            "initialize", "ping", "tools/list", "tools/call",
            "notifications/initialized", "notifications/cancelled",
            "notifications/progress", "notifications/message",
            "roots/list", "logging/setLevel"})
    @DisplayName("V5-B3 工具面／基础面／通知面／客户端出向面一律放行（防过度拦截）")
    void declaredOrNotificationMethodsNeverIntercepted(String method) throws Exception {
        Harness h = run(OFF, OFF, OFF,
                "{\"jsonrpc\":\"2.0\",\"id\":\"n1\",\"method\":\"" + method + "\",\"params\":{}}");
        assertEquals(1, h.delegateCalls(), method + " 必须放行（本件无权判定其可达性）");
    }

    // ==== V5-B4 拒绝体形制：单点定义，禁第二处副本 ====

    @Test
    @DisplayName("V5-B4 拒绝体恰等于生产模板渲染结果，且键集为 jsonrpc/id/error 三段")
    void rejectionBodyShapeIsSingleSourced() throws Exception {
        Harness h = run(OFF, OFF, OFF,
                "{\"jsonrpc\":\"2.0\",\"id\":\"abc\",\"method\":\"prompts/list\",\"params\":{}}");
        String expected = String.format(java.util.Locale.ROOT,
                McpErrorBodySanitizingServlet.UNDECLARED_METHOD_BODY_TEMPLATE, "\"abc\"");
        assertEquals(expected, h.body(), "拒绝体必须逐字来自生产模板（单点定义，禁测试侧另写一份）");
        assertTrue(h.body().startsWith("{\"jsonrpc\":\"2.0\""), "帧首键必须 jsonrpc");
        assertEquals(0, com.zl.d72.tool.ToolSurfaceFixture.count(h.body(), "\"result\""),
                "错误帧不得含 result 轴（JSON-RPC 互斥要求）");
    }

    @Test
    @DisplayName("V5-B5 无 id 轴（通知形制）时回填 null，不产非法 JSON")
    void missingIdYieldsNullId() throws Exception {
        Harness h = run(OFF, OFF, OFF,
                "{\"jsonrpc\":\"2.0\",\"method\":\"prompts/list\",\"params\":{}}");
        assertTrue(h.body().contains("\"id\":null"), "id 缺失必须回填 null，实=" + h.body());
        assertJsonParsable(h.body());
    }

    // ==== V5-B6 topLevelValue：嵌套不误取（截击判定的唯一取值入口） ====

    @Test
    @DisplayName("V5-B6 顶层取值器：返回带引号原文，depth>1 同名键不得误取，转义引号不破坏扫描")
    void topLevelValueIsDepthBounded() {
        // 实测口径（mvn-09 首轮以本断言暴露）：取值器返回的是<b>原文切片</b>，字符串值连引号一起
        // 返回；{@code isUndeclared} 内部自行去引号后再比集合。测试不得假定它已解 JSON。
        String nested = "{\"jsonrpc\":\"2.0\",\"method\":\"tools/call\",\"params\":"
                + "{\"method\":\"prompts/list\"}}";
        assertEquals("\"tools/call\"", McpErrorBodySanitizingServlet.topLevelValue(nested, "method"),
                "必须取顶层 method（内层同名键不得覆盖），实="
                        + McpErrorBodySanitizingServlet.topLevelValue(nested, "method"));

        // 值内含转义引号：扫描状态机必须正确出栈
        String escaped = "{\"a\":\"x\\\"y\",\"id\":\"k1\"}";
        assertEquals("\"k1\"", McpErrorBodySanitizingServlet.topLevelValue(escaped, "id"),
                "转义引号不得提前终止字符串扫描，实=" + McpErrorBodySanitizingServlet.topLevelValue(escaped, "id"));

        // 键名后缀重叠：不得把 "xmethod" 当 "method"
        String lookalike = "{\"xmethod\":\"prompts/list\",\"method\":\"tools/list\"}";
        assertEquals("\"tools/list\"", McpErrorBodySanitizingServlet.topLevelValue(lookalike, "method"),
                "键匹配必须整词边界，实=" + McpErrorBodySanitizingServlet.topLevelValue(lookalike, "method"));

        // 数字值原样切片（无引号）
        assertEquals("7", McpErrorBodySanitizingServlet.topLevelValue("{\"id\":7}", "id"));

        // 缺键与畸形输入：返回 null 而不抛（截击分支遇畸形帧必须放行给委托件）
        assertEquals(null, McpErrorBodySanitizingServlet.topLevelValue("{\"id\":1}", "method"));
        assertEquals(null, McpErrorBodySanitizingServlet.topLevelValue("", "method"));
        assertEquals(null, McpErrorBodySanitizingServlet.topLevelValue("not json", "method"));
    }

    // ==== V5-B7 非 POST／非 JSON 零介入（GET 订阅流与 DELETE 会话终止） ====

    @ParameterizedTest(name = "{0} {1} → 零缓冲零截击")
    @CsvSource({
            "GET, text/event-stream",
            "DELETE, application/json",
            "POST, text/plain",
    })
    @DisplayName("V5-B7 只有「POST＋application/json」进入缓冲与判定分支")
    void nonJsonPostBypassesEntirely(String httpMethod, String contentType) throws Exception {
        Harness h = runWith(OFF, OFF, OFF, httpMethod, contentType,
                "{\"jsonrpc\":\"2.0\",\"id\":\"g1\",\"method\":\"prompts/list\",\"params\":{}}");
        assertEquals(1, h.delegateCalls(), httpMethod + " " + contentType + " 必须直通委托件");
        assertEquals("", h.body(), "非判定分支不得由本件写任何响应体");
    }

    @Test
    @DisplayName("V5-B8 超过缓冲上限（64KiB）的帧不缓冲、不截击（防内存放大）")
    void oversizedFrameIsNotBuffered() throws Exception {
        String pad = "x".repeat(64 * 1024);
        Harness h = run(OFF, OFF, OFF,
                "{\"jsonrpc\":\"2.0\",\"method\":\"prompts/list\",\"params\":{\"p\":\"" + pad + "\"}}");
        assertEquals(1, h.delegateCalls(), "超上限帧必须放行（本件不承载大帧缓冲责任）");
        assertEquals("", h.body());
    }

    // ==== G 族：装配自证与源码锚（DEC-07 未引入第二套判定权威） ====

    @Test
    @DisplayName("V5-G1 兼容构造器等价「三键全声明」，生产装配只走四参口")
    void legacyConstructorIsDeclaredAllAndNotUsedInProduction() {
        HttpServletStreamableServerTransportProvider delegate =
                Mockito.mock(HttpServletStreamableServerTransportProvider.class);
        McpErrorBodySanitizingServlet legacy = new McpErrorBodySanitizingServlet(delegate);
        assertTrue(legacy.isResourceCapabilityDeclared(), "单参形制必须退化为纯错误体收敛");
        assertTrue(legacy.isPromptCapabilityDeclared());
        assertTrue(legacy.isCompletionCapabilityDeclared());

        String cfg = whitespaceFold(com.zl.d72.tool.ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d72/mcp/McpServerTransportConfiguration.java"));
        assertTrue(cfg.contains("spring.ai.mcp.server.capabilities.resource"),
                "装配必须注入 resource 能力键（缺省 false）");
        assertTrue(cfg.contains("spring.ai.mcp.server.capabilities.prompt"),
                "装配必须注入 prompt 能力键（缺省 false）");
        assertTrue(cfg.contains("spring.ai.mcp.server.capabilities.completion"),
                "装配必须注入 completion 能力键（缺省 false）");
        // 折行后单行匹配：生产装配唯一构造点必须是四参口，兼容口在装配处零命中
        assertEquals(1, com.zl.d72.tool.ToolSurfaceFixture.count(cfg,
                        "new McpErrorBodySanitizingServlet\\(\\s*\\w+\\s*,\\s*\\w+\\s*,\\s*\\w+\\s*,\\s*\\w+\\s*\\)"),
                "装配处必须恰有一处四参构造（三键入 servlet），实=" + com.zl.d72.tool.ToolSurfaceFixture
                        .count(cfg, "new McpErrorBodySanitizingServlet\\("));
        assertEquals(0, com.zl.d72.tool.ToolSurfaceFixture.count(cfg,
                        "new McpErrorBodySanitizingServlet\\(\\s*\\w+\\s*\\)"),
                "装配处不得用单参兼容口构造 servlet（否则截击永不相干）");
    }

    @Test
    @DisplayName("V5-G2 主 yml 基线三能力键确为 false（截击集合与声明集自洽）")
    void baselineKeysAreFalseAndToolIsTrue() {
        String yml = com.zl.d72.tool.ToolSurfaceFixture.readSource(
                "src/main/resources/application.yml");
        int at = yml.indexOf("capabilities:");
        assertTrue(at > 0, "主 yml 在册 capabilities 段缺失");
        // 段内每行都带长注释，必须先剥 # 注释再断言键值（mvn-09 首轮的窗口截断即因此）
        String seg = stripYamlComments(yml.substring(at, Math.min(at + 900, yml.length())));
        assertTrue(seg.contains("resource: false"), "resource 基线必须 false，实段=" + oneLine(seg));
        assertTrue(seg.contains("prompt: false"), "prompt 基线必须 false，实段=" + oneLine(seg));
        assertTrue(seg.contains("completion: false"), "completion 基线必须 false，实段=" + oneLine(seg));
        assertTrue(seg.contains("tool: true"), "tool 基线必须 true（唯一声明面），实段=" + oneLine(seg));
    }

    // ==== 工具方法 ====

    private static String whitespaceFold(String s) {
        return s.replaceAll("[ \\t]+", " ").replaceAll(" *\\n *", " ");
    }

    private static String oneLine(String s) {
        return s.replaceAll("\\s+", " ").trim();
    }

    /** 逐行剥除 YAML 行内注释（{@code #} 及其后至行尾）。 */
    private static String stripYamlComments(String block) {
        StringBuilder sb = new StringBuilder();
        for (String line : block.split("\n")) {
            int hash = line.indexOf('#');
            sb.append(hash >= 0 ? line.substring(0, hash) : line).append('\n');
        }
        return sb.toString();
    }

    private static Harness run(boolean capResource, boolean capPrompt, boolean capCompletion,
                               String body) throws Exception {
        return runWith(capResource, capPrompt, capCompletion, "POST", "application/json", body);
    }

    private static Harness runWith(boolean capResource, boolean capPrompt, boolean capCompletion,
                                   String httpMethod, String contentType, String body)
            throws Exception {
        HttpServletStreamableServerTransportProvider delegate =
                Mockito.mock(HttpServletStreamableServerTransportProvider.class);
        McpErrorBodySanitizingServlet servlet =
                new McpErrorBodySanitizingServlet(delegate, capResource, capPrompt, capCompletion);

        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        HttpServletRequest req = Mockito.mock(HttpServletRequest.class);
        Mockito.when(req.getMethod()).thenReturn(httpMethod);
        Mockito.when(req.getContentType()).thenReturn(contentType);
        Mockito.when(req.getContentLengthLong()).thenReturn((long) bytes.length);
        Mockito.when(req.getInputStream()).thenReturn(servletInput(bytes));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HttpServletResponse resp = Mockito.mock(HttpServletResponse.class);
        Mockito.when(resp.getOutputStream()).thenReturn(capturing(out));
        Mockito.when(resp.isCommitted()).thenReturn(false);
        final int[] status = {200};
        Mockito.doAnswer(inv -> {
            status[0] = inv.getArgument(0);
            return null;
        }).when(resp).setStatus(Mockito.anyInt());

        servlet.service(req, resp);
        return new Harness(out, status, resp,
                Mockito.mockingDetails(delegate).getInvocations().size()
                        - countNonService(delegate));
    }

    /** 委托件上 service 之外的调用数（init/destroy 等不计入放行判定）。 */
    private static int countNonService(HttpServletStreamableServerTransportProvider delegate) {
        int n = 0;
        for (org.mockito.invocation.Invocation i
                : Mockito.mockingDetails(delegate).getInvocations()) {
            if (!"service".equals(i.getMethod().getName())) {
                n++;
            }
        }
        return n;
    }

    private record Harness(ByteArrayOutputStream out, int[] statusHolder,
                           HttpServletResponse resp, int delegateCalls) {
        String body() {
            return out.toString(StandardCharsets.UTF_8);
        }

        int status() {
            return statusHolder[0];
        }
    }

    private static void assertJsonParsable(String json) {
        try {
            assertNotNull(com.zl.d72.tool.ToolSurfaceFixture.JSON.readTree(json));
        } catch (Exception e) {
            assertTrue(false, "拒绝体必须是可解析 JSON，实=" + json + " err=" + e);
        }
    }

    private static ServletInputStreamProxy servletInput(byte[] bytes) {
        return new ServletInputStreamProxy(bytes);
    }

    /** 最小 {@code ServletInputStream} 实现（一次性回放字节，无异步语义）。 */
    static final class ServletInputStreamProxy extends jakarta.servlet.ServletInputStream {
        private final java.io.ByteArrayInputStream in;

        ServletInputStreamProxy(byte[] bytes) {
            this.in = new java.io.ByteArrayInputStream(bytes);
        }

        @Override
        public boolean isFinished() {
            return in.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(jakarta.servlet.ReadListener listener) {
            // 同步读模式，生产不用异步；按契约不抛即可
        }

        @Override
        public int read() {
            return in.read();
        }
    }

    private static ServletOutputStream capturing(ByteArrayOutputStream out) {
        return new ServletOutputStream() {
            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setWriteListener(WriteListener listener) {
                // 同步写模式
            }

            @Override
            public void write(int b) {
                out.write(b);
            }

            @Override
            public void write(byte[] b, int off, int len) {
                out.write(b, off, len);
            }

            @Override
            public void write(byte[] b) {
                out.writeBytes(b);
            }
        };
    }

    /** 供 V5-B3 使用的在册放行集（与主 yml 声明面一致，穷举列表可见性优先于反射）。 */
    static final List<String> ALWAYS_PASSED = List.of("initialize", "ping", "tools/list", "tools/call");
}
