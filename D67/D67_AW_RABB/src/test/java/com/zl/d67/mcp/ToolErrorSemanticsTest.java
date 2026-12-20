package com.zl.d67.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.zl.d67.access.AuthContext;
import com.zl.d67.tool.ToolInvocationRequest;
import com.zl.d67.tool.ToolSurfaceFixture;
import com.zl.d67.tool.callback.CatalogToolCallbackProvider;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 代次归属：新增测试类（任务书 §5.1 E 族／R2-c／R2-d／S16–S20）。
 *
 * <p>需求③"相同请求权限、结果和错误语义一致"在本族落成跨面同请求对照：6 枚暴露工具 ×
 * 3 种身份态，逐轴断言 {@code status/reasonCode/items/totalCount} 等值。{@code message} 轴
 * 按实码不等值（MCP 取稳定词、原生取人读文案），单列 {@link ToolSurfaceParityTest} S11。</p>
 *
 * <p><b>夹具每例重建</b>：预算闸轴二（{@code MAX_INVOCATIONS_DEFAULT=16}／
 * {@code WINDOW_MILLIS_DEFAULT=60000}，{@code ToolBudgetPolicy.java:41-51} 现读）是
 * 服务实例级状态。mvn-08 实测：静态共享夹具跑到第 17 次调用即落
 * {@code DENIED/TOOL_TIMEOUT, budgetGate=INVOCATION_WINDOW, perTurn=17}，正向臂被前一用例的
 * 累计量污染成假失败。故本族一律每例新建。</p>
 *
 * <p><b>本族登记的三处两面不等值（均为实测，非推断）</b>：S11 message 轴；S18-b
 * "无身份＋非法参数"组合下两面首选码不同（原生桥接件身份闸先于 G1）；S19-b 非法 JSON 臂
 * 在 MCP 面结构上不存在。</p>
 */
@DisplayName("E 族｜错误语义跨面矩阵（S16–S20）")
class ToolErrorSemanticsTest {

    private ToolSurfaceFixture fixture;
    private CatalogToolCallbackProvider provider;
    private List<McpServerFeatures.SyncToolSpecification> specs;

    @BeforeEach
    void build() {
        fixture = ToolSurfaceFixture.of(true);
        provider = new CatalogToolCallbackProvider(fixture.catalog(), fixture.service());
        specs = new CatalogMcpToolSpecFactory(fixture.catalog(), fixture.service(),
                new JacksonMcpJsonMapper(ToolSurfaceFixture.JSON)).create();
    }

    @AfterEach
    void signOut() {
        ToolSurfaceFixture.signOut();
    }

    // ==== S16 九枚工具正向臂跨面等值（DEC-09 乙 追加第 7 名；DEC-13 乙 追加第 8 名；DEC-10 乙 追加第 9 名） ====

    @ParameterizedTest(name = "{0} 正向臂两面等值")
    @ValueSource(strings = {"search_fault_manual", "get_device_status", "query_ticket",
            "get_ticket_detail", "query_spare_part", "get_spare_part_stock",
            // DEC-09 乙：第 7 枚只读面；DEC-13 乙：第 8 枚主链台账面；
            // D67 DEC-10 乙：第 9 枚路由判定台账面（跨面等值臂必须同样覆盖）
            "assess_request_risk", "query_workflow_mainline", "query_route_decision"})
    @DisplayName("S16 相同请求（管理员）→ 两面 status/reasonCode/items/totalCount 逐轴等值且为 OK")
    void positiveParityPerTool(String toolName) {
        AuthContext admin = ToolSurfaceFixture.admin();
        int before = fixture.executor(toolName).calls();
        Pair p = call(toolName, admin);
        assertEquals("OK", p.nativeNode().get("status").asText(), toolName + " 原生正向臂：" + p.nativeNode());
        assertEquals("OK", p.mcpNode().get("status").asText(), toolName + " MCP 正向臂：" + p.mcpNode());
        assertEquals(p.nativeNode().get("reasonCode").asText(), p.mcpNode().get("reasonCode").asText(),
                toolName + " reasonCode");
        assertEquals(p.nativeNode().get("items").toString(), p.mcpNode().get("items").toString(),
                toolName + " items");
        assertEquals(p.nativeNode().get("totalCount").asInt(), p.mcpNode().get("totalCount").asInt(),
                toolName + " totalCount");
        assertEquals(before + 2, fixture.executor(toolName).calls(), "两面各恰调端口一次");
    }

    // ==== S17 三种权限拒绝态跨面等值 ====

    @Test
    @DisplayName("S17-a 无身份 → 两面同落 TOOL_DENIED_CONTEXT（原生出自桥接件，MCP 出自 G3）")
    void noIdentitySameCodeBothFaces() {
        Pair p = call("search_fault_manual", null);
        assertEquals("TOOL_DENIED_CONTEXT", p.nativeNode().get("reasonCode").asText());
        assertEquals("TOOL_DENIED_CONTEXT", p.mcpNode().get("reasonCode").asText());
        assertEquals(p.nativeNode().get("status").asText(), p.mcpNode().get("status").asText());
        assertEquals(0, p.nativeNode().get("totalCount").asInt());
        assertEquals(0, p.mcpNode().get("totalCount").asInt());
        assertEquals(0, fixture.totalExecutorCalls(), "两面拒绝合计端口零调用");
    }

    @Test
    @DisplayName("S17-b 非管理员 query_ticket → 两面同落 TOOL_DENIED_ROLE")
    void roleDenialSameCodeBothFaces() {
        Pair p = call("query_ticket", ToolSurfaceFixture.user());
        assertEquals("TOOL_DENIED_ROLE", p.nativeNode().get("reasonCode").asText(), "原生：" + p.nativeNode());
        assertEquals(p.nativeNode().get("reasonCode").asText(), p.mcpNode().get("reasonCode").asText());
        assertEquals("DENIED", p.mcpNode().get("status").asText());
        assertEquals("denied", p.mcpNode().get("message").asText(), "MCP 侧稳定词单轴（I4 精确表述）");
        assertEquals(0, fixture.executor("query_ticket").calls());
    }

    @Test
    @DisplayName("S17-c 跨租户身份＋在册设备轴 → 两面同落 TOOL_DENIED_SCOPE（与不存在同型 KP4）")
    void scopeDenialSameCodeBothFaces() {
        Pair p = call("get_device_status", ToolSurfaceFixture.otherTenantUser());
        assertEquals("TOOL_DENIED_SCOPE", p.nativeNode().get("reasonCode").asText(), "原生：" + p.nativeNode());
        assertEquals(p.nativeNode().get("reasonCode").asText(), p.mcpNode().get("reasonCode").asText());
        assertEquals(p.nativeNode().get("items").toString(), p.mcpNode().get("items").toString());
    }

    // ==== S18 参数面 ====

    @Test
    @DisplayName("S18-a 有身份＋白名单外字段 → 两面同落 TOOL_ARGS_UNKNOWN_FIELD（G1 单点）")
    void unknownFieldSameCodeBothFaces() {
        String name = "get_device_status";
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.user());
        JsonNode n = ToolSurfaceFixture.parse(provider.callbackOf(name)
                .call(ToolSurfaceFixture.jsonWithForeignIdentity(name)));
        ToolSurfaceFixture.signOut();
        JsonNode m = ToolSurfaceFixture.parse(text(handler(name).call().apply(
                McpTestHarness.exchangeWith(ToolSurfaceFixture.user()),
                Map.of("deviceId", "DEV-D67-A", "userId", "self-declared", "role", "ADMIN"))));
        assertEquals("ARGS_INVALID", n.get("status").asText(), "原生臂：" + n);
        assertEquals("ARGS_INVALID", m.get("status").asText(), "MCP 臂：" + m);
        assertEquals("TOOL_ARGS_UNKNOWN_FIELD", n.get("reasonCode").asText());
        assertEquals(n.get("reasonCode").asText(), m.get("reasonCode").asText());
        assertEquals(0, fixture.executor(name).calls(), "模型自证身份必须零端口调用");
    }

    @Test
    @DisplayName("S18-b 登记差异：无身份＋非法参数时两面首选码不同（原生身份闸先于 G1）")
    void identityGatePrecedesArgumentGateOnNativeOnly() {
        String name = "search_fault_manual";
        ToolSurfaceFixture.signOut();
        JsonNode n = ToolSurfaceFixture.parse(provider.callbackOf(name).call("{\"topK\":2}"));
        JsonNode m = ToolSurfaceFixture.parse(text(handler(name).call().apply(
                McpTestHarness.exchangeWith(null), Map.of("topK", 2))));
        assertEquals("TOOL_DENIED_CONTEXT", n.get("reasonCode").asText(),
                "原生面在 CatalogBackedToolCallback.java:195 就地拒，先于任何参数校验");
        assertEquals("TOOL_ARGS_INVALID", m.get("reasonCode").asText(),
                "MCP 面 handler 先 restoreFrom（无快照即清）再交 service，必填缺失由 G1 先拒");
        assertNotEquals(n.get("reasonCode").asText(), m.get("reasonCode").asText(),
                "本代实测差异，登记为 DEF-D62-01（不改行为，只登记：两面对该组合的首选归因轴不同）");
        assertEquals("DENIED", n.get("status").asText());
        assertEquals("ARGS_INVALID", m.get("status").asText());
        assertEquals(0, fixture.totalExecutorCalls(), "无论哪一面，该组合端口均零调用（安全性不受影响）");
    }

    @Test
    @DisplayName("S18-c 形制差登记：非法 JSON 入参臂只在原生面存在（MCP 面 args 已是 Map）")
    void malformedJsonArmOnlyOnNative() {
        String name = "get_device_status";
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.admin());
        JsonNode n = ToolSurfaceFixture.parse(provider.callbackOf(name).call("}{ not json"));
        assertEquals("ARGS_INVALID", n.get("status").asText());
        assertEquals("TOOL_ARGS_INVALID", n.get("reasonCode").asText());
        ToolSurfaceFixture.signOut();
        JsonNode emptyArgs = ToolSurfaceFixture.parse(text(handler(name).call().apply(
                McpTestHarness.exchangeWith(ToolSurfaceFixture.admin()), Map.of())));
        assertEquals("TOOL_ARGS_INVALID", emptyArgs.get("reasonCode").asText(),
                "MCP 面空 args 的等价臂是 G1 必填判定（实测必填优先于白名单外字段判定）：" + emptyArgs);
    }

    // ==== S19 预算事件跨面一致（含 message 轴合流的取证） ====

    @Test
    @DisplayName("S19 预算窗口耗尽 → 两面同落 TOOL_TIMEOUT，MCP 的 message 与权限拒绝合流为 denied")
    void budgetExhaustionParity() {
        String name = "search_fault_manual";
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.admin());
        JsonNode last = null;
        int guard = 0;
        while (guard++ < 40) {
            last = ToolSurfaceFixture.parse(
                    provider.callbackOf(name).call(ToolSurfaceFixture.jsonFor(name)));
            if (!"OK".equals(last.get("status").asText())) {
                break;
            }
        }
        assertNotNullStatus(last);
        assertEquals("DENIED", last.get("status").asText(), "耗尽后应拒，实测=" + last);
        assertEquals("TOOL_TIMEOUT", last.get("reasonCode").asText(),
                "预算拒复用既有码 TOOL_TIMEOUT（禁新码，§5.3-②）");
        assertEquals("INVOCATION_WINDOW", last.get("budgetGate").asText(),
                "轴二计数闸（MAX_INVOCATIONS_DEFAULT=16）");
        ToolSurfaceFixture.signOut();
        JsonNode m = ToolSurfaceFixture.parse(text(handler(name).call().apply(
                McpTestHarness.exchangeWith(ToolSurfaceFixture.admin()),
                ToolSurfaceFixture.argsFor(name))));
        assertEquals("TOOL_TIMEOUT", m.get("reasonCode").asText(), "MCP 面预算码必须同值：" + m);
        assertEquals("denied", m.get("message").asText(),
                "预算事件与权限事件在 MCP message 轴合流（仅 reasonCode 可分，登记进对比表）");
    }

    // ==== S20 脱敏纪律 ====

    @Test
    @DisplayName("S20 全臂出口零堆栈／零类名／零绝对路径／零 SQL 痕迹（三工具×三身份态）")
    void noLeakAcrossArms() {
        List<String> banned = List.of("Exception", "at com.", "java.lang", "\tat ", "SELECT ",
                "INSERT ", "E:\\", "C:\\", "org.springframework");
        for (String toolName : List.of("search_fault_manual", "get_device_status", "query_ticket")) {
            for (AuthContext ac : Arrays.asList(null, ToolSurfaceFixture.user(), ToolSurfaceFixture.admin())) {
                Pair p = call(toolName, ac);
                for (String text : List.of(p.nativeRaw(), p.mcpRaw())) {
                    for (String b : banned) {
                        assertFalse(text.contains(b),
                                toolName + " 身份态=" + (ac == null ? "无" : ac.role())
                                        + " 出口含禁用片段「" + b + "」：" + text);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("S20-b 端口抛异常 → 两面同码归因，帧体零异常文本（永不外抛纪律）")
    void throwingPortIsAbsorbed() {
        var svc = ToolSurfaceFixture.serviceWith(fixture.catalog(),
                Map.of("get_device_status", ToolSurfaceFixture.throwingExecutor()), true,
                "d67-test-ledger-throw.jsonl");
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.admin());
        var r = svc.invoke(new ToolInvocationRequest("get_device_status",
                fixture.catalog().catalogVersion(), Map.of("deviceId", "DEV-D67-A"), false));
        assertEquals("TOOL_UPSTREAM_ERROR", r.reasonCode().name(),
                "适配器异常臂实测码（KP8/禁降级）：" + r.reasonCode() + "/" + r.status());
        JsonNode m = ToolSurfaceFixture.parse(text(McpToolResultMapper.toCallToolResult(r)));
        assertFalse(m.get("message").asText().contains("SQLException"), "端口异常文本严禁进帧：" + m);
        assertFalse(m.get("message").asText().contains("simulated"), m.toString());
        assertEquals(6, m.size());
        assertEquals(Boolean.TRUE, McpToolResultMapper.toCallToolResult(r).isError());
        // 同一 svc 的原生面出口（必须用同一服务实例，否则比的是两套不同端口）
        CatalogToolCallbackProvider sameSvcProvider =
                new CatalogToolCallbackProvider(fixture.catalog(), svc);
        JsonNode n = ToolSurfaceFixture.parse(sameSvcProvider.callbackOf("get_device_status")
                .call(ToolSurfaceFixture.jsonFor("get_device_status")));
        assertEquals(n.get("status").asText(), m.get("status").asText(), "两面状态必须同码");
        assertEquals(n.get("reasonCode").asText(), m.get("reasonCode").asText(),
                "同一异常经两面归因必须同码（判定权威唯一）：" + n + " vs " + m);
    }

    // ==== 夹具 ====

    private static void assertNotNullStatus(JsonNode node) {
        assertTrue(node != null && node.has("status"), "预算臂未产生可判别帧");
    }

    private record Pair(String nativeRaw, String mcpRaw) {
        JsonNode nativeNode() {
            return ToolSurfaceFixture.parse(nativeRaw);
        }

        JsonNode mcpNode() {
            return ToolSurfaceFixture.parse(mcpRaw);
        }
    }

    private Pair call(String toolName, AuthContext ac) {
        if (ac == null) {
            ToolSurfaceFixture.signOut();
        } else {
            ToolSurfaceFixture.signIn(ac);
        }
        String nativeRaw = provider.callbackOf(toolName).call(ToolSurfaceFixture.jsonFor(toolName));
        ToolSurfaceFixture.signOut();
        String mcpRaw = text(handler(toolName).call().apply(McpTestHarness.exchangeWith(ac),
                ToolSurfaceFixture.argsFor(toolName)));
        return new Pair(nativeRaw, mcpRaw);
    }

    private McpServerFeatures.SyncToolSpecification handler(String toolName) {
        return specs.stream().filter(s -> s.tool().name().equals(toolName)).findFirst()
                .orElseThrow(() -> new AssertionError("MCP 面未注册该工具：" + toolName));
    }

    private static String text(McpSchema.CallToolResult r) {
        assertEquals(1, r.content().size());
        return ((McpSchema.TextContent) r.content().get(0)).text();
    }
}
