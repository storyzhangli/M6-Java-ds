package com.zl.d67.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.zl.d67.access.AuthContext;
import com.zl.d67.tool.ToolExecutionResult;
import com.zl.d67.tool.ToolReasonCode;
import com.zl.d67.tool.ToolStatus;
import com.zl.d67.tool.ToolSurfaceFixture;
import com.zl.d67.tool.callback.CatalogToolCallbackProvider;
import com.zl.d67.tool.config.ToolBudgetDecision;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 代次归属：新增测试类（任务书 §5.1 X 族／R2-b／R2-c／S08–S14；判据＝§15-4、§15-5）。
 *
 * <p><b>取证路径两层，全部真件</b>：① 真链路层（S09/S10/S12/S15）——同一请求分别喂原生回调
 * 与 MCP handler，两面共用同一 {@code ToolInvokeService} 实例，比较实返 JSON；② 纯函数层
 * （S08/S11/S13/S14）——{@link McpToolResultMapper#toCallToolResult} 是 public static 纯函数，
 * 可直接喂手工构造的 {@link ToolExecutionResult}（9 组件真 record，码值受封闭枚举约束），
 * 覆盖真链路打不出的臂（预算拒、空 toolName、null 入参）。</p>
 *
 * <p><b>本代按实码修正的四条原方案（逐条登记 Δ，见 evidence/D67/verify/surface-parity.md）</b>：</p>
 * <ol>
 *   <li>{@code CatalogBackedToolCallback#view/viewWithItems} 为 private，形制对照改走
 *   {@code call()} 真出口（不用反射撬私有方法，避免测到不该测的）。</li>
 *   <li>{@code McpToolResultMapper} 无实例 {@code mapResult}，且<b>不产 structuredContent／meta</b>
 *   （单参 {@code CallToolResult(List,Boolean)} 实证）→ 原"MCP 带 structuredContent"作废。</li>
 *   <li>MCP 面 {@code message} 取 <b>status 单轴稳定词</b>（7 词表），与原生人读文案<b>不等值</b>
 *   → 共有键等值断言排除 message，并单列 S11 证明"不等值是设计而非缺陷"。</li>
 *   <li>MCP 面 {@code reasonCode} 取 {@code enum.code()}，而 {@code code()} 实现为
 *   {@code return name()}（{@code ToolReasonCode.java} 实证）→ 两面码值可硬等值，
 *   原"I4 粒度丢失"精确化为"仅 message 轴合流"。</li>
 * </ol>
 */
@DisplayName("X 族｜两面结果形制与逐字段对照（S08–S15）")
class ToolSurfaceParityTest {

    /** §1.3 在册"两面键集差"＝7 枚治理键；本代实测为<b>跨臂并集</b>而非单臂差集（S12）。 */
    private static final Set<String> GOVERNANCE_KEYS = Set.of(
            "attemptCount", "elapsedMillis", "timeoutMillis", "budgetGate", "perTurn", "traceId", "requestId");

    private static final List<String> MCP_KEYS =
            List.of("toolName", "status", "reasonCode", "message", "items", "totalCount");

    private static ToolSurfaceFixture fixture;
    private static CatalogToolCallbackProvider provider;
    private static List<McpServerFeatures.SyncToolSpecification> specs;

    @BeforeAll
    static void build() {
        fixture = ToolSurfaceFixture.of(true);
        provider = new CatalogToolCallbackProvider(fixture.catalog(), fixture.service());
        specs = new CatalogMcpToolSpecFactory(fixture.catalog(), fixture.service(),
                new JacksonMcpJsonMapper(ToolSurfaceFixture.JSON)).create();
    }

    @AfterEach
    void signOut() {
        ToolSurfaceFixture.signOut();
    }

    // ==== S08 形制：键集恒定与按臂差集 ====

    @Test
    @DisplayName("S08-a MCP 帧键集恒 6 枚且有序（纯函数层，七态穷举）")
    void mcpFrameKeysConstant() {
        for (ToolStatus s : ToolStatus.values()) {
            JsonNode node = ToolSurfaceFixture.parse(text(McpToolResultMapper.toCallToolResult(canned(s))));
            assertEquals(MCP_KEYS, ToolSurfaceFixture.keys(node), "态=" + s + " 帧键集漂移");
            assertEquals(6, node.size(), "态=" + s);
        }
    }

    @Test
    @DisplayName("S08-b 即拒臂真链路键集差恰＝{attemptCount}（原生多一枚端口零调用自证键）")
    void deniedArmKeyDiffIsAttemptCountOnly() {
        ToolSurfaceFixture.signOut();
        JsonNode n = ToolSurfaceFixture.parse(nativeCall("get_device_status", null));
        JsonNode m = ToolSurfaceFixture.parse(mcpText("get_device_status", null, ToolSurfaceFixture.argsFor("get_device_status")));
        assertEquals(List.of("toolName", "status", "reasonCode", "message", "items", "totalCount", "attemptCount"),
                ToolSurfaceFixture.keys(n), "原生即拒视图基线 7 键");
        assertEquals(MCP_KEYS, ToolSurfaceFixture.keys(m));
        assertEquals(Set.of("attemptCount"), ToolSurfaceFixture.symmetricDifference(
                ToolSurfaceFixture.keySet(n), ToolSurfaceFixture.keySet(m)));
        assertEquals(0, n.get("attemptCount").asInt(), "四门即拒时端口结构上未被调用，0 是可证事实");
    }

    @Test
    @DisplayName("S08-c 放行臂键集差＝治理键子集（无 attemptCount，与在册 7 键口径不同）")
    void positiveArmKeyDiff() {
        AuthContext admin = ToolSurfaceFixture.admin();
        JsonNode n = ToolSurfaceFixture.parse(nativeCall("get_device_status", admin));
        JsonNode m = ToolSurfaceFixture.parse(mcpText("get_device_status", admin,
                ToolSurfaceFixture.argsFor("get_device_status")));
        Set<String> diff = ToolSurfaceFixture.symmetricDifference(
                ToolSurfaceFixture.keySet(n), ToolSurfaceFixture.keySet(m));
        assertTrue(GOVERNANCE_KEYS.containsAll(diff), "差集必须全落在治理键内，实测=" + diff);
        assertTrue(diff.containsAll(Set.of("elapsedMillis", "timeoutMillis", "budgetGate", "perTurn")),
                "放行视图四枚治理键不得出现在 MCP 面，实测=" + diff);
        assertFalse(diff.contains("attemptCount"),
                "attemptCount 只在即拒视图（viewWithItems 无此键）→ 在册 7 键是跨臂并集");
        assertEquals(new TreeSet<>(MCP_KEYS), new TreeSet<>(ToolSurfaceFixture.keySet(m)));
    }

    @Test
    @DisplayName("S12 口径复核：两臂差集并集＝在册 7 枚治理键（§1.3 数字成立的条件）")
    void unionOfArmDiffsMatchesRegisteredSeven() {
        Set<String> union = new TreeSet<>();
        union.addAll(diffOf(null));
        union.addAll(diffOf(ToolSurfaceFixture.admin()));
        assertEquals(GOVERNANCE_KEYS, union,
                "traceId/requestId 为 auditEntry 非空时的条件键，只在放行臂出现（ToolInvokeService 建账）");
    }

    private Set<String> diffOf(AuthContext ac) {
        JsonNode n = ToolSurfaceFixture.parse(nativeCall("get_device_status", ac));
        JsonNode m = ToolSurfaceFixture.parse(mcpText("get_device_status", ac,
                ToolSurfaceFixture.argsFor("get_device_status")));
        return ToolSurfaceFixture.symmetricDifference(ToolSurfaceFixture.keySet(n),
                ToolSurfaceFixture.keySet(m));
    }

    // ==== S09 真链路同请求一致 ====

    @Test
    @DisplayName("S09-a 同请求无身份 → 两面 status/reasonCode/items/totalCount 等值")
    void sameRequestNoIdentityParity() {
        int before = fixture.executor("get_device_status").calls();
        JsonNode n = ToolSurfaceFixture.parse(nativeCall("get_device_status", null));
        JsonNode m = ToolSurfaceFixture.parse(mcpText("get_device_status", null,
                ToolSurfaceFixture.argsFor("get_device_status")));
        assertEqualSharedValues(n, m);
        assertEquals("DENIED", n.get("status").asText());
        assertEquals("TOOL_DENIED_CONTEXT", n.get("reasonCode").asText());
        assertEquals(before, fixture.executor("get_device_status").calls(), "两面拒绝合计端口零调用");
    }

    @Test
    @DisplayName("S09-b 同请求管理员正向 → status/reasonCode/items/totalCount 等值且为 OK")
    void sameRequestAdminParity() {
        AuthContext admin = ToolSurfaceFixture.admin();
        int before = fixture.executor("search_fault_manual").calls();
        JsonNode n = ToolSurfaceFixture.parse(nativeCall("search_fault_manual", admin));
        JsonNode m = ToolSurfaceFixture.parse(mcpText("search_fault_manual", admin,
                ToolSurfaceFixture.argsFor("search_fault_manual")));
        assertEqualSharedValues(n, m);
        assertEquals("OK", n.get("status").asText(), "原生真链路正向臂：" + n);
        assertEquals("OK", m.get("status").asText(), "MCP 真链路正向臂：" + m);
        assertEquals(before + 2, fixture.executor("search_fault_manual").calls(),
                "两面各恰调端口一次（无重复执行、无旁路）");
        assertEquals(1, m.get("totalCount").asInt());
    }

    @Test
    @DisplayName("S09-c 同请求越权 → 两面同落 TOOL_DENIED_SCOPE（权限一致，KP1 无双标）")
    void sameRequestScopeDenialParity() {
        AuthContext user = ToolSurfaceFixture.user(); // 仅含 DEV-D67-A
        Map<String, Object> args = Map.of("deviceId", "DEV-D67-B");
        JsonNode n = ToolSurfaceFixture.parse(nativeCallRaw("get_device_status", "{\"deviceId\":\"DEV-D67-B\"}", user));
        JsonNode m = ToolSurfaceFixture.parse(mcpText("get_device_status", user, args));
        assertEqualSharedValues(n, m);
        assertEquals("TOOL_DENIED_SCOPE", n.get("reasonCode").asText(), "原生臂实值：" + n);
        assertEquals("TOOL_DENIED_SCOPE", m.get("reasonCode").asText(), "MCP 臂实值：" + m);
        assertEquals("DENIED", m.get("status").asText());
    }

    @Test
    @DisplayName("S09-d reasonCode 两面同值的机理（原生取 name()，MCP 取 code()，而 code() 即 name()）")
    void reasonCodeSameValueMechanism() {
        for (ToolReasonCode code : ToolReasonCode.values()) {
            assertEquals(code.name(), code.code(), "code() 派生自 name()，两面码值可硬等值");
        }
        assertEquals(12, ToolReasonCode.values().length, "封闭枚举 12 枚（禁第 13 码）");
    }

    // ==== S15 身份取得路径不对称（本代新增判据，MCP 面身份只能来自 transport context） ====

    @Test
    @DisplayName("S15 同线程 ThreadLocal 有身份但 exchange 无快照 → MCP 面仍拒（两面的身份来源不同轴）")
    void identityAcquisitionDiffersBySurface() {
        AuthContext admin = ToolSurfaceFixture.admin();
        JsonNode n = ToolSurfaceFixture.parse(nativeCall("get_device_status", admin));
        assertEquals("OK", n.get("status").asText(), "原生面身份取自当前线程 ThreadLocal");
        JsonNode m = ToolSurfaceFixture.parse(mcpText("get_device_status", null,
                ToolSurfaceFixture.argsFor("get_device_status")));
        assertEquals("TOOL_DENIED_CONTEXT", m.get("reasonCode").asText(),
                "MCP handler 内 restoreFrom(null) 会把 ThreadLocal 清空（fail-closed），"
                        + "身份必须随 transportContext 下传；同线程预置身份对 MCP 面无效");
        assertNull(com.zl.d67.access.AuthContextHolder.get(),
                "handler 退出后 finally clear 生效，无跨请求残留");
        assertFalse(McpAuthContextBridge.lastRestoreHitContext, "诊断面自证：本次 restore 未命中上下文");
    }

    // ==== message 轴的刻意不等 ====

    @Test
    @DisplayName("S11 MCP message 取 status 单轴稳定词，与原生人读文案不等值（设计如此）")
    void messageAxisDiffersByDesign() {
        JsonNode n = ToolSurfaceFixture.parse(nativeCall("get_device_status", null));
        JsonNode m = ToolSurfaceFixture.parse(mcpText("get_device_status", null,
                ToolSurfaceFixture.argsFor("get_device_status")));
        assertFalse(n.get("message").asText().equals(m.get("message").asText()),
                "原生＝人读文案、MCP＝稳定词表（两面第二处形制差）");
        assertEquals("denied", m.get("message").asText(), "Mapper.java:85 稳定词");
        assertTrue(n.get("message").asText().contains("可信身份"));
        List<String> closed = List.of("ok", "ok_empty", "args_invalid", "denied",
                "data_unavailable", "timeout", "upstream_error");
        for (ToolStatus s : ToolStatus.values()) {
            ToolExecutionResult r = canned(s);
            JsonNode node = ToolSurfaceFixture.parse(text(McpToolResultMapper.toCallToolResult(r)));
            assertEquals(McpToolResultMapper.stableMessage(r), node.get("message").asText(), s.name());
            assertTrue(closed.contains(node.get("message").asText()),
                    s.name() + " 稳定词表封闭 7 词，禁第 8 词");
            assertFalse(node.get("message").asText().contains(":"), s.name() + " 稳定词不得含结构信息");
        }
    }

    @Test
    @DisplayName("S10 三枚 DENIED 细分码：message 合流为 denied，reasonCode 保留细分（I4 精确表述）")
    void deniedCodesConvergeOnlyInMessage() {
        List<ToolReasonCode> codes = List.of(ToolReasonCode.TOOL_DENIED_CONTEXT,
                ToolReasonCode.TOOL_DENIED_SCOPE, ToolReasonCode.TOOL_DENIED_ROLE);
        for (ToolReasonCode code : codes) {
            JsonNode m = ToolSurfaceFixture.parse(text(McpToolResultMapper.toCallToolResult(denied(code))));
            assertEquals("denied", m.get("message").asText(), code.name());
            assertEquals(code.name(), m.get("reasonCode").asText(),
                    code.name() + " 细分码必须在 MCP 帧保留（原『粒度全丢』表述按实码作废）");
            assertEquals(Boolean.TRUE, McpToolResultMapper.toCallToolResult(denied(code)).isError());
        }
    }

    // ==== 载荷与预算臂 ====

    @Test
    @DisplayName("N1-a items：null→空数组；String 元素→原文；Map 元素→对象；totalCount 直取不重算")
    void payloadShapes() {
        assertEquals("[]", field(cannedWithItems(null), "items"), "items=null 必须落空数组而非 null");
        JsonNode scalar = ToolSurfaceFixture.parse(text(McpToolResultMapper.toCallToolResult(
                cannedWithItems(List.of("DEVL-01 温度 81 ℃")))));
        assertEquals(1, scalar.get("items").size());
        assertEquals("DEVL-01 温度 81 ℃", scalar.get("items").get(0).asText());
        JsonNode mapNode = ToolSurfaceFixture.parse(text(McpToolResultMapper.toCallToolResult(
                cannedWithItems(List.of(Map.of("deviceId", "DEV-D67-A"))))));
        assertEquals("DEV-D67-A", mapNode.get("items").get(0).get("deviceId").asText());
        assertEquals(1, mapNode.get("totalCount").asInt());
        JsonNode mismatch = ToolSurfaceFixture.parse(text(McpToolResultMapper.toCallToolResult(
                new ToolExecutionResult("query_ticket", ToolStatus.OK, ToolReasonCode.TOOL_OK,
                        List.of(Map.of("a", 1), Map.of("a", 2)), 9, 5, 3000, null, null))));
        assertEquals(2, mismatch.get("items").size());
        assertEquals(9, mismatch.get("totalCount").asInt(),
                "totalCount 与 items 长度可不一致（分页总数语义），本代不修但必须登记");
    }

    @Test
    @DisplayName("N1-b MCP 帧恒不产 structuredContent／meta（在册件仅两参构造，实证非推断）")
    void noStructuredContent() {
        for (ToolStatus s : ToolStatus.values()) {
            McpSchema.CallToolResult r = McpToolResultMapper.toCallToolResult(canned(s));
            assertNull(r.structuredContent(), s.name() + " 帧不应带 structuredContent");
            assertNull(r.meta(), s.name());
            assertEquals(1, r.content().size());
        }
    }

    @Test
    @DisplayName("S14 预算拒绝态（DENIED＋TOOL_TIMEOUT）保持 TOOL_TIMEOUT，不被吞成 DENIED_*")
    void budgetDenialKeepsTimeoutCode() {
        ToolExecutionResult r = new ToolExecutionResult("get_device_status", ToolStatus.DENIED,
                ToolReasonCode.TOOL_TIMEOUT, List.of(), 0, 11, 3000, null,
                ToolBudgetDecision.rejected("本轮工具预算已用尽", 5, 5, 6, 1, 3, 10000L, 10000L, true));
        JsonNode m = ToolSurfaceFixture.parse(text(McpToolResultMapper.toCallToolResult(r)));
        assertEquals("DENIED", m.get("status").asText());
        assertEquals("TOOL_TIMEOUT", m.get("reasonCode").asText(),
                "预算事件与越权事件必须可分（审计列语义禁混用，ToolInvokeService.java:299-305）");
        assertEquals("denied", m.get("message").asText());
        assertEquals(Boolean.TRUE, McpToolResultMapper.toCallToolResult(r).isError());
    }

    @Test
    @DisplayName("S13 toolName 为帧内自述键；空值落 unknown 占位（同名双投只能靠帧外上下文判别）")
    void toolNameAxisIsSelfDescribing() {
        JsonNode m = ToolSurfaceFixture.parse(text(McpToolResultMapper.toCallToolResult(canned(ToolStatus.OK))));
        assertEquals("search_fault_manual", m.get("toolName").asText());
        assertTrue(text(McpToolResultMapper.toCallToolResult(blankName())).contains("\"toolName\":\"unknown\""),
                "toolName 空值落稳定占位，不外泄内部状态");
    }

    @Test
    @DisplayName("null 入参出 ERROR 形而不抛（上游契约破坏的兜底臂）")
    void nullResultIsSafe() {
        McpSchema.CallToolResult r = McpToolResultMapper.toCallToolResult(null);
        assertEquals(Boolean.TRUE, r.isError());
        JsonNode m = ToolSurfaceFixture.parse(text(r));
        assertEquals("ERROR", m.get("status").asText());
        assertEquals("TOOL_UPSTREAM_ERROR", m.get("reasonCode").asText());
        assertEquals("mcp_mapping_result_absent", m.get("message").asText());
        assertEquals(6, m.size());
    }

    @ParameterizedTest(name = "封闭态 {0} 均有确定帧形")
    @EnumSource(ToolStatus.class)
    @DisplayName("S11b 全态帧形矩阵（七态穷举，isError 仅 OK/EMPTY 为 false）")
    void statusMatrix(ToolStatus status) {
        JsonNode m = ToolSurfaceFixture.parse(text(McpToolResultMapper.toCallToolResult(canned(status))));
        assertEquals(status.name(), m.get("status").asText());
        assertEquals(6, m.size());
        assertNotNull(m.get("items"));
        assertTrue(m.get("items").isArray());
        assertEquals(status == ToolStatus.OK || status == ToolStatus.EMPTY,
                Boolean.FALSE.equals(McpToolResultMapper.toCallToolResult(canned(status)).isError()),
                status.name() + " isError 语义");
    }

    // ==== 夹具与方法 ====

    private static void assertEqualSharedValues(JsonNode nativeNode, JsonNode mcpNode) {
        for (String key : MCP_KEYS) {
            if ("message".equals(key)) {
                continue; // 稳定词 vs 人读文案，不等值，见 S11
            }
            assertEquals(nativeNode.get(key).toString(), mcpNode.get(key).toString(),
                    "共有键值不等：" + key + "｜原生=" + nativeNode + "｜MCP=" + mcpNode);
        }
    }

    private String nativeCall(String toolName, AuthContext ac) {
        return nativeCallRaw(toolName, ToolSurfaceFixture.jsonFor(toolName), ac);
    }

    private String nativeCallRaw(String toolName, String json, AuthContext ac) {
        if (ac == null) {
            ToolSurfaceFixture.signOut();
        } else {
            ToolSurfaceFixture.signIn(ac);
        }
        return provider.callbackOf(toolName).call(json);
    }

    private String mcpText(String toolName, AuthContext ac, Map<String, Object> args) {
        return text(mcpResultRaw(toolName, ac, args));
    }

    private McpSchema.CallToolResult mcpResultRaw(String toolName, AuthContext ac, Map<String, Object> args) {
        McpServerFeatures.SyncToolSpecification spec = specs.stream()
                .filter(s -> s.tool().name().equals(toolName)).findFirst().orElseThrow();
        ToolSurfaceFixture.signOut(); // 显式清空，确保 MCP 面身份只可能来自 transportContext
        return spec.call().apply(McpTestHarness.exchangeWith(ac), args);
    }

    private static String field(ToolExecutionResult r, String key) {
        return ToolSurfaceFixture.parse(text(McpToolResultMapper.toCallToolResult(r))).get(key).toString();
    }

    private static String text(McpSchema.CallToolResult r) {
        assertEquals(1, r.content().size(), "MCP 帧约定单条 TextContent");
        McpSchema.Content first = r.content().get(0);
        assertTrue(first instanceof McpSchema.TextContent, "帧体类型：" + first.getClass());
        return ((McpSchema.TextContent) first).text();
    }

    private static ToolExecutionResult canned(ToolStatus status) {
        ToolReasonCode code = switch (status) {
            case OK -> ToolReasonCode.TOOL_OK;
            case EMPTY -> ToolReasonCode.TOOL_EMPTY;
            case ARGS_INVALID -> ToolReasonCode.TOOL_ARGS_INVALID;
            case DENIED -> ToolReasonCode.TOOL_DENIED_ROLE;
            case UNSUPPORTED -> ToolReasonCode.TOOL_UNKNOWN;
            case TIMEOUT -> ToolReasonCode.TOOL_TIMEOUT;
            case ERROR -> ToolReasonCode.TOOL_UPSTREAM_ERROR;
        };
        List<?> items = status == ToolStatus.OK ? List.of(Map.of("row", 1)) : List.of();
        return new ToolExecutionResult("search_fault_manual", status, code, items, items.size(),
                12, 3000, null, null);
    }

    private static ToolExecutionResult cannedWithItems(List<?> items) {
        return new ToolExecutionResult("search_fault_manual", ToolStatus.OK, ToolReasonCode.TOOL_OK,
                items, items == null ? 0 : items.size(), 12, 3000, null, null);
    }

    private static ToolExecutionResult denied(ToolReasonCode code) {
        return new ToolExecutionResult("search_fault_manual", ToolStatus.DENIED, code,
                List.of(), 0, 3, 3000, null, null);
    }

    private static ToolExecutionResult blankName() {
        return new ToolExecutionResult("  ", ToolStatus.OK, ToolReasonCode.TOOL_OK,
                List.of(Map.of("a", 1)), 1, 1, 3000, null, null);
    }
}
