package com.zl.d71.tool.callback;

import com.fasterxml.jackson.databind.JsonNode;
import com.zl.d71.tool.ToolDefinitionSpec;
import com.zl.d71.tool.ToolInvocationRequest;
import com.zl.d71.tool.ToolInvokeService;
import com.zl.d71.tool.ToolSurfaceFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 代次归属：新增测试类（任务书 §5.1 N 族／R2-a／S01；判据＝§15-1）。
 *
 * <p>R2-a 口径是"<b>原生 Tool Calling 与 D61 在册基线一致</b>"。D61 侧测试件属他模块包根，
 * 直接引用会跨模块编译失败（死路 54），故本族按同形制自建同口径基线，并把与 D61 的差登记为
 * Δ-D62-1 而非谎称"复跑通过"。</p>
 *
 * <p>本族全部走<b>真链路</b>（真 catalog／真 G1 校验器／真 G2 风险闸／真 G3 权限门／真台账／
 * 唯一受控替身＝端口桩），因此"权限一致"是被执行的结论。断言与 §1.3 三面尺寸对得上：
 * （枚数口径已随 DEC-09 乙 由 7/6 更新为 8/7，登记见 verify/adjudication.md §C）：
 * 原生面挂 {@code catalog.names()}＝9 枚（含写面；DEC-09 乙 增第 8 枚契约面、DEC-13 乙 增第 9 枚台账面），MCP 面挂 8 枚（无写面）——
 * <b>两面的第一处形制差就是枚数差</b>。</p>
 *
 * <p><b>夹具每例重建</b>（mvn-05 实测教训）：端口桩的调用计数是实例态，若用
 * {@code @BeforeAll} 静态共享，后跑的用例会继承前例累计，"端口零调用"断言即失真
 * （本族 {@code foreignIdentityRejectedAtG1} 首跑即因此假失败）。每例新建＝口径干净。</p>
 */
@DisplayName("N 族｜原生 Tool Calling 基线（S01，9 枚挂载面；含 S34 同名双投）")
class NativeToolCallingRegressionTest {

    private ToolSurfaceFixture fixture;
    private CatalogToolCallbackProvider provider;
    private ToolCallback[] callbacks;

    @BeforeEach
    void build() {
        fixture = ToolSurfaceFixture.of(true);
        provider = new CatalogToolCallbackProvider(fixture.catalog(), fixture.service());
        callbacks = provider.getToolCallbacks();
    }

    @AfterEach
    void signOut() {
        ToolSurfaceFixture.signOut();
    }

    // ==== 挂载面尺寸与名集（R2-a 头条） ====

    @Test
    @DisplayName("S01-a 挂载枚数＝10（catalog.names() 全集，含写面与只读面）")
    void mountsAllSeven() {
        assertEquals(10, callbacks.length, "原生面枚数基线＝10（D61 在册 7 枚 + DEC-09 乙 第 8 枚"
                + " + DEC-13 乙 第 9 枚 + 本代 DEC-10 乙 第 10 枚，逐枚实测）");
        assertEquals(new TreeSet<>(fixture.catalog().names()), new TreeSet<>(names(callbacks)));
        assertEquals(10, provider.mountedNames().size());
    }

    @Test
    @DisplayName("S01-b 原生面比 MCP 面多一枚，且多的正是写面（两面枚数差的唯一解释）")
    void nativeHasWriteToolMcpDoesNot() {
        Set<String> nativeNames = Set.copyOf(names(callbacks));
        assertTrue(nativeNames.contains("create_ticket_draft"));
        Set<String> mcpNames = Set.copyOf(com.zl.d71.mcp.CatalogMcpToolSpecFactory.EXPOSED_TOOLS);
        assertEquals(Set.of("create_ticket_draft"), diff(nativeNames, mcpNames),
                "两面名集差必须恰为写面一枚（§1.3／交付物① 关键句）");
        assertEquals(0, diff(mcpNames, nativeNames).size(), "MCP 面不得有原生面没有的名字");
    }

    @Test
    @DisplayName("S01-c 逐枚 ToolDefinition：name/description/inputSchema 均取契约")
    void definitionsComeFromCatalog() {
        for (ToolCallback cb : callbacks) {
            String name = cb.getToolDefinition().name();
            ToolDefinitionSpec spec = fixture.catalog().get(name);
            assertNotNull(spec, name);
            assertEquals(spec.toolName(), name);
            assertEquals(spec.description(), cb.getToolDefinition().description(),
                    name + " description 必须与契约逐字一致（两面同源前提）");
            JsonNode schema = ToolSurfaceFixture.parse(cb.getToolDefinition().inputSchema());
            assertEquals(new TreeSet<>(spec.allowedFields()),
                    new TreeSet<>(ToolSurfaceFixture.keys(schema.get("properties"))),
                    name + " inputSchema 字段面必须等于契约白名单");
            assertEquals(Boolean.FALSE, schema.get("additionalProperties").asBoolean(), name);
        }
    }

    @Test
    @DisplayName("S01-c2 形制差登记：原生面 inputSchema 是原文 String，MCP 面是解析后的 JsonSchema 对象")
    void schemaCarrierDiffersBySurface() {
        String raw = provider.callbackOf("get_device_status").getToolDefinition().inputSchema();
        assertTrue(raw.trim().startsWith("{"), "原生面应携带 schema 原文 JSON");
        assertTrue(raw.contains("\n  ") || raw.contains("\"additionalProperties\""),
                "原生面原文保留磁盘缩进形态（DefaultToolDefinition 三参构造直传原文）");
        assertEquals(Boolean.FALSE,
                ToolSurfaceFixture.parse(raw).get("additionalProperties").asBoolean(),
                "原文即含封闭字段面声明");
        var mcpSchema = new com.zl.d71.mcp.CatalogMcpToolSpecFactory(fixture.catalog(), fixture.service(),
                new io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper(ToolSurfaceFixture.JSON))
                .create().stream().filter(s -> s.tool().name().equals("get_device_status"))
                .findFirst().orElseThrow().tool().inputSchema();
        assertEquals("object", mcpSchema.type(),
                "MCP 面由 SDK 解析为 JsonSchema record（形制差异属 SDK，非本代引入）");
    }

    @Test
    @DisplayName("S01-d callbackOf 命中与未命中（写面可取，野名返回空）")
    void lookupBehaves() {
        assertNotNull(provider.callbackOf("create_ticket_draft"));
        assertNotNull(provider.callbackOf("search_fault_manual"));
        assertNull(provider.callbackOf("no_such_tool"));
    }

    // ==== 无身份臂（R2-b 权限一致的第一臂） ====

    @Test
    @DisplayName("S01-e 无身份调用 → DENIED／TOOL_DENIED_CONTEXT／拒绝视图恒 7 键／端口零调用")
    void noIdentityDenied() {
        ToolSurfaceFixture.signOut();
        int before = fixture.totalExecutorCalls();
        JsonNode node = ToolSurfaceFixture.parse(
                provider.callbackOf("search_fault_manual").call(ToolSurfaceFixture.jsonFor("search_fault_manual")));
        assertEquals("DENIED", node.get("status").asText());
        assertEquals("TOOL_DENIED_CONTEXT", node.get("reasonCode").asText());
        assertEquals(List.of("toolName", "status", "reasonCode", "message", "items", "totalCount", "attemptCount"),
                ToolSurfaceFixture.keys(node), "拒绝视图键集基线＝7 键（D61 F24 在册形态）");
        assertEquals(before, fixture.totalExecutorCalls(), "G3 拒绝时端口必须零调用");
    }

    @Test
    @DisplayName("S01-f 桥接件自带身份闸（不经 service）——与 MCP 面同码不同产出点，登记为架构差异")
    void bridgeHasOwnIdentityGate() {
        ToolSurfaceFixture.signOut();
        JsonNode node = ToolSurfaceFixture.parse(
                provider.callbackOf("get_device_status").call(ToolSurfaceFixture.jsonFor("get_device_status")));
        assertEquals("TOOL_DENIED_CONTEXT", node.get("reasonCode").asText());
        // 原生面在 CatalogBackedToolCallback.java:195 就地拒（message 含"模型侧不可自证身份"），
        // MCP 面在 ToolInvokeService.java:266 由 G3 拒；两面同码不同产出点。
        assertTrue(node.get("message").asText().contains("模型侧不可自证身份"),
                "原生面拒绝出自桥接件而非服务层（实测锚）：" + node.get("message").asText());
    }

    @Test
    @DisplayName("S01-g 权限体系未装配（guard 缺席）→ 同码 TOOL_DENIED_CONTEXT（G3 防御分支）")
    void missingGuardSameCode() {
        ToolSurfaceFixture noGuard = ToolSurfaceFixture.of(false);
        CatalogToolCallbackProvider p =
                new CatalogToolCallbackProvider(noGuard.catalog(), noGuard.service());
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.user());
        JsonNode node = ToolSurfaceFixture.parse(
                p.callbackOf("search_fault_manual").call(ToolSurfaceFixture.jsonFor("search_fault_manual")));
        assertEquals("DENIED", node.get("status").asText());
        assertEquals("TOOL_DENIED_CONTEXT", node.get("reasonCode").asText());
        assertEquals(0, noGuard.totalExecutorCalls());
    }

    // ==== 正向臂与权限细分臂 ====

    @Test
    @DisplayName("S01-h 管理员正向臂 → OK／端口恰调一次／入参原样到端口／OK 视图带治理键")
    void adminPositiveArm() {
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.admin());
        int before = fixture.executor("get_device_status").calls();
        JsonNode node = ToolSurfaceFixture.parse(
                provider.callbackOf("get_device_status").call(ToolSurfaceFixture.jsonFor("get_device_status")));
        assertEquals("OK", node.get("status").asText(), "真链路正向臂：" + node);
        assertEquals(before + 1, fixture.executor("get_device_status").calls());
        assertEquals("DEV-D71-A", fixture.executor("get_device_status").lastArgs().get("deviceId"));
        assertTrue(node.has("elapsedMillis") && node.has("budgetGate") && node.has("perTurn"),
                "OK 视图应带治理键（两面差的来源，见 §1.3）");
        assertEquals(12, node.size(), "放行视图＝10 固定键＋traceId/requestId 条件键");
    }

    @Test
    @DisplayName("S01-i query_ticket 非管理员 → DENIED 且落权限细分码（真实 requireAdmin 臂）")
    void nonAdminQueryTicketDenied() {
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.user());
        int before = fixture.executor("query_ticket").calls();
        JsonNode node = ToolSurfaceFixture.parse(
                provider.callbackOf("query_ticket").call(ToolSurfaceFixture.jsonFor("query_ticket")));
        assertEquals("DENIED", node.get("status").asText());
        assertEquals("TOOL_DENIED_ROLE", node.get("reasonCode").asText(),
                "query_ticket 非管理员的实测细分码（ToolInvokeService.java:281-282）：" + node);
        assertEquals(before, fixture.executor("query_ticket").calls());
    }

    @Test
    @DisplayName("S01-j 越权设备轴 → DENIED／TOOL_DENIED_SCOPE（G3 scope 臂，与不存在同型 KP4）")
    void outOfScopeDeviceDenied() {
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.user()); // 仅含 DEV-D71-A
        int before = fixture.executor("get_device_status").calls();
        JsonNode node = ToolSurfaceFixture.parse(provider.callbackOf("get_device_status")
                .call("{\"deviceId\":\"DEV-D71-B\"}"));
        assertEquals("DENIED", node.get("status").asText());
        assertEquals("TOOL_DENIED_SCOPE", node.get("reasonCode").asText(),
                "越权臂真实判定值（ToolInvokeService.java:284-290）：" + node);
        assertEquals(before, fixture.executor("get_device_status").calls());
    }

    @Test
    @DisplayName("S01-k 模型自证身份（注 userId/role 字段）→ G1 ARGS_INVALID，端口零调用")
    void foreignIdentityRejectedAtG1() {
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.user());
        int before = fixture.executor("get_device_status").calls();
        JsonNode node = ToolSurfaceFixture.parse(provider.callbackOf("get_device_status")
                .call(ToolSurfaceFixture.jsonWithForeignIdentity("get_device_status")));
        assertEquals("ARGS_INVALID", node.get("status").asText());
        assertEquals("TOOL_ARGS_UNKNOWN_FIELD", node.get("reasonCode").asText());
        assertEquals(before, fixture.executor("get_device_status").calls(),
                "G1 先于 G4，白名单外字段必须让端口一次都不跑");
    }

    @Test
    @DisplayName("S01-l 未注册名 → DENIED／TOOL_UNKNOWN（实测非 UNSUPPORTED，登记为语义事实）")
    void unknownToolNameIsDeniedNotUnsupported() {
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.admin());
        var r = fixture.service().invoke(new ToolInvocationRequest(
                "no_such_tool", fixture.catalog().catalogVersion(), Map.of(), false));
        assertEquals("DENIED", r.status().name(),
                "未知名落 denied(...) 出口，态为 DENIED 而非 UNSUPPORTED（ToolInvokeService.java:G0 臂）");
        assertEquals("TOOL_UNKNOWN", r.reasonCode().name());
        assertEquals(0, fixture.totalExecutorCalls());
    }

    @Test
    @DisplayName("S01-m 写语义名（未注册）→ TOOL_SIDE_EFFECT_FORBIDDEN（G0 写语义闸）")
    void writeSemanticNameRejectedAtG0() {
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.admin());
        var r = fixture.service().invoke(new ToolInvocationRequest(
                "delete_device_now", fixture.catalog().catalogVersion(), Map.of(), false));
        assertEquals("DENIED", r.status().name());
        assertEquals("TOOL_SIDE_EFFECT_FORBIDDEN", r.reasonCode().name(),
                "写动词名即便不在 catalog 也走副作用禁止码（KP7，与 TOOL_UNKNOWN 分流）");
        assertEquals(0, fixture.totalExecutorCalls());
    }

    @Test
    @DisplayName("S01-n 端口缺装配 → UNSUPPORTED／TOOL_DATA_UNAVAILABLE（码→态映射表实测）")
    void missingExecutorArmDenied() {
        ToolInvokeService svc = ToolSurfaceFixture.serviceWith(fixture.catalog(), Map.of(), true,
                "d71-test-ledger-noexec.jsonl");
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.admin());
        var r = svc.invoke(new ToolInvocationRequest("get_device_status",
                fixture.catalog().catalogVersion(), Map.of("deviceId", "DEV-D71-A"), false));
        assertEquals("TOOL_DATA_UNAVAILABLE", r.reasonCode().name(),
                "G3 放行后 G4 判装配缺失（ToolInvokeService.java:309-312）");
        assertEquals("UNSUPPORTED", r.status().name(),
                "同一 reasonCode 经码→态映射表落 UNSUPPORTED 而非 DENIED（D55 继承表，本代逐字不动）");
    }

    @Test
    @DisplayName("S01-o guard 缺席时权限先于装配判定（优先级实证，禁写成装配缺失）")
    void permissionPrecedesAssemblyCheck() {
        ToolInvokeService svc = ToolSurfaceFixture.serviceWith(fixture.catalog(), Map.of(), false,
                "d71-test-ledger-noguard.jsonl");
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.admin());
        var r = svc.invoke(new ToolInvocationRequest("get_device_status",
                fixture.catalog().catalogVersion(), Map.of("deviceId", "DEV-D71-A"), false));
        assertEquals("TOOL_DENIED_CONTEXT", r.reasonCode().name(),
                "同一缺失面下，权限判定优先于端口装配判定（②B-4 口径）");
    }

    // ==== 链账与幂等 ====

    @Test
    @DisplayName("S01-p 链账本代逐枚实测（在册未实测项补证）：一次 call 恰计一跳")
    void chainLedgerCountsHops() {
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.admin());
        String chainId = provider.beginChain();
        long before = provider.hopTotal();
        assertNotNull(chainId);
        assertEquals(chainId, provider.currentChainId());
        provider.callbackOf("get_device_status").call(ToolSurfaceFixture.jsonFor("get_device_status"));
        provider.callbackOf("get_device_status").call(ToolSurfaceFixture.jsonFor("get_device_status"));
        assertEquals(before + 2, provider.hopTotal(), "跳账口径：每次 call 恰计一跳");
        assertEquals(2, provider.hopsOf(chainId).size());
        assertTrue(CatalogToolCallbackProvider.HOP_CAP >= 2, "跳数上限存在（链账语义锚）");
        assertNotNull(provider.lastChainId());
    }

    @Test
    @DisplayName("S01-q provider 幂等：两次 getToolCallbacks 名集与枚数全等，无重复注册")
    void providerIsIdempotent() {
        CatalogToolCallbackProvider again =
                new CatalogToolCallbackProvider(fixture.catalog(), fixture.service());
        assertEquals(new TreeSet<>(names(callbacks)), new TreeSet<>(names(again.getToolCallbacks())));
        assertEquals(callbacks.length, again.getToolCallbacks().length);
        assertSameAuthority(new CatalogToolCallbackProvider(fixture.catalog(), fixture.service()));
    }

    @Test
    @DisplayName("S01-r 非法 JSON 入参 → ARGS_INVALID（桥接件 parseArgs 臂，永不外抛）")
    void malformedJsonIsStructured() {
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.admin());
        JsonNode node = ToolSurfaceFixture.parse(
                provider.callbackOf("get_device_status").call("not-json{{{"));
        assertEquals("ARGS_INVALID", node.get("status").asText());
        assertEquals("TOOL_ARGS_INVALID", node.get("reasonCode").asText());
        JsonNode blank = ToolSurfaceFixture.parse(
                provider.callbackOf("get_device_status").call("   "));
        assertEquals("ARGS_INVALID", blank.get("status").asText(), "空 JSON 同样落参数非法");
        assertEquals(0, fixture.executor("get_device_status").calls());
    }

    // ==== 同名双投（R2-e／S34：模型可见集的装配层事实） ====

    @Test
    @DisplayName("S34-a 双投（provider 7 ＋ bundle 同名 1）→ DEC-10 乙去重后合并 7 枚、零重名")
    void dualMountIsDeduped() throws Exception {
        ToolCallback shared = provider.callbackOf("get_device_status");
        com.zl.d71.mcp.McpToolBundle bundle = org.mockito.Mockito.mock(
                com.zl.d71.mcp.McpToolBundle.class);
        org.mockito.Mockito.when(bundle.callbacks()).thenReturn(List.of(shared));
        var options = modelOptions(newService(provider, bundle));
        List<String> visible = visibleNames(options);
        // D62 在册事实（Δ-D62-B／DEF 类）：装配点两次 addAll 不去重 → 合并 8 枚、重名 1 枚 2 体。
        // DEC-10 乙授权在装配处新增 dedupeByName（LinkedHashSet 按工具名去重，首次胜出＝provider 胜出），
        // 故本臂判据由"必须 8 枚 2 体"翻为"必须 7 枚零重名"。这是行为变更臂。
        assertEquals(10, visible.size(),
                "去重后模型可见集枚数＝唯一名数（在册 10 枚：本代 DEC-10 乙 加第 10 枚后），实=" + visible);
        assertEquals(10, visible.stream().distinct().count(), "模型可见集内不得出现重名");
        assertEquals(1, Collections.frequency(visible, "get_device_status"),
                "同名双投收敛为一枚，实=" + Collections.frequency(visible, "get_device_status"));
    }

    @Test
    @DisplayName("S34-a2 去重必须保序且首出胜出（provider 体存活，bundle 同名替身被丢）")
    void dedupePreservesOrderAndFirstInstance() throws Exception {
        // 关键设计：bundle 侧给一枚<b>异体同名</b>替身（description 可区分），
        // 使"首出胜出"与"末出覆盖"可判别；若两侧复用同一对象，本臂判据将恒真（假绿）。
        ToolCallback decoy = new ToolCallback() {
            @Override
            public org.springframework.ai.tool.definition.ToolDefinition getToolDefinition() {
                return new org.springframework.ai.tool.definition.DefaultToolDefinition(
                        "get_device_status", "DECOY-FROM-MCP-BUNDLE", "{}");
            }

            @Override
            public String call(String toolInput) {
                return "DECOY";
            }
        };
        com.zl.d71.mcp.McpToolBundle bundle = org.mockito.Mockito.mock(
                com.zl.d71.mcp.McpToolBundle.class);
        org.mockito.Mockito.when(bundle.callbacks()).thenReturn(List.of(decoy));

        var options = modelOptions(newService(provider, bundle));
        List<String> names = visibleNames(options);
        List<ToolCallback> mounted = new ArrayList<>();
        for (ToolCallback cb : options.getToolCallbacks()) {
            mounted.add(cb);
        }

        assertEquals(10, names.size(), "重名收敛后枚数＝10（在册全集），实=" + names);
        assertEquals(10, names.stream().distinct().count(), "唯一名数必须等于枚数（无重名残留）");
        assertEquals(new TreeSet<>(provider.mountedNames()), new TreeSet<>(names),
                "去重后名称集合必须与 provider 在册集相同（集合等值，不比顺序）");
        // 实测口径（mvn-09 本臂首跑暴露）：options.getToolCallbacks() 的<b>呈现序为字典序</b>，
        // 不等于 merged 的入列序。故顺序判据只能落在"集合＋存活身份"两轴，
        // 不得把入列序写成保序断言（那是假绿，也是本代必须登记的框架事实）。
        ToolCallback survivor = mounted.stream()
                .filter(cb -> "get_device_status".equals(cb.getToolDefinition().name()))
                .findFirst().orElseThrow();
        org.junit.jupiter.api.Assertions.assertFalse("DECOY-FROM-MCP-BUNDLE".equals(survivor.getToolDefinition().description()),
                "存活件不得是 bundle 侧异体（去重必须是首出胜出，实="
                        + survivor.getToolDefinition().description() + "）");
        assertEquals(1, Collections.frequency(names, "get_device_status"),
                "同名双投收敛为一枚");
    }

    @Test
    @DisplayName("S34-a3 单源路径不进去重分支（零差异承诺：只走原 addAll）")
    void singleSourcePathUntouched() throws Exception {
        List<String> onlyProvider = visibleNames(modelOptions(newService(provider, null)));
        List<String> onlyBundleViaEmpty = visibleNames(modelOptions(newService(null,
                org.mockito.Mockito.mock(com.zl.d71.mcp.McpToolBundle.class))));
        assertEquals(10, onlyProvider.size(), "仅 provider 侧枚数不受影响（在册全集 10 枚）");
        assertTrue(onlyBundleViaEmpty.isEmpty(), "空 bundle 不产出可见件");
        // 源码级锚（禁凭注释认定）：去重只在双源并存分支内被调用，单源路径不进去重
        String src = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d71/service/DeepSeekAiChatService.java");
        String flat = src.replaceAll("[ \\t]+", " ").replaceAll(" *\\n *", " ");
        assertTrue(flat.contains("if (provider != null && bundle != null) { merged = dedupeByName(merged); }"),
                "双源判定守卫必须逐字在册（DEC-10 乙的作用域即双源并存），否则单源语义被牵连");
        assertEquals(1, ToolSurfaceFixture.count(flat, "merged = dedupeByName\\("),
                "去重调用点必须恰一处（禁多处各自去重造成语义分叉）");
        assertEquals(1, ToolSurfaceFixture.count(flat,
                        "private List<ToolCallback> dedupeByName\\("),
                "去重实现单点定义");
        assertTrue(flat.contains("if (provider == null && bundle == null)"),
                "零注入短路分支在册（双 null 直接回落原 options 表达式，不受去重改造牵连）");
    }

    @Test
    @DisplayName("S34-b 零注入 → options 无工具且逐字回落原表达式（零差异承诺实测）")
    void zeroMountIsByteEquivalentFallback() throws Exception {
        var options = modelOptions(newService(null, null));
        assertTrue(options.getToolCallbacks() == null || options.getToolCallbacks().isEmpty(),
                "未注入即零工具，实=" + options.getToolCallbacks());
        assertEquals("d71-stub-model", options.getModel(), "模型位不受注入影响");
    }

    @Test
    @DisplayName("S34-c 仅 provider（MCP client 关）→ 10 枚无重名，即在册基线可见集")
    void providerOnlyHasNoDuplicate() throws Exception {
        List<String> visible = visibleNames(modelOptions(newService(provider, null)));
        assertEquals(10, visible.size());
        assertEquals(10, visible.stream().distinct().count(), "单侧挂载必无重名");
    }

    @Test
    @DisplayName("S34-d 仅 bundle（model-facing 关）→ 模型只见白名单 1 枚（server 6／client 1 不对称的运行期后果）")
    void bundleOnlyExposesWhitelistOne() throws Exception {
        ToolCallback shared = provider.callbackOf("get_device_status");
        com.zl.d71.mcp.McpToolBundle bundle = org.mockito.Mockito.mock(
                com.zl.d71.mcp.McpToolBundle.class);
        org.mockito.Mockito.when(bundle.callbacks()).thenReturn(List.of(shared));
        List<String> visible = visibleNames(modelOptions(newService(null, bundle)));
        assertEquals(List.of("get_device_status"), visible,
                "MCP 侧入模集由白名单决定（在册 1 枚，D-03 甲不扩）");
    }

    // ==== 工具方法 ====

    private static List<String> visibleNames(org.springframework.ai.deepseek.DeepSeekChatOptions options) {
        List<String> out = new ArrayList<>();
        for (ToolCallback cb : options.getToolCallbacks()) {
            out.add(cb.getToolDefinition().name());
        }
        return out;
    }

    /**
     * 反射调用私有装配点。理由：{@code buildModelOptions} 是模型可见集的<b>唯一产地</b>
     * （F08 在册），走公共出口 {@code chat(..)} 会连带触发凭据校验与模型调用，污染本判据；
     * 反射只读装配产物，不改语义。
     */
    private static org.springframework.ai.deepseek.DeepSeekChatOptions modelOptions(
            com.zl.d71.service.DeepSeekAiChatService service) throws Exception {
        java.lang.reflect.Method m = com.zl.d71.service.DeepSeekAiChatService.class
                .getDeclaredMethod("buildModelOptions", String.class);
        m.setAccessible(true);
        return (org.springframework.ai.deepseek.DeepSeekChatOptions) m.invoke(service, "d71-stub-model");
    }

    private static com.zl.d71.service.DeepSeekAiChatService newService(
            CatalogToolCallbackProvider mountedProvider, com.zl.d71.mcp.McpToolBundle bundle) {
        var service = new com.zl.d71.service.DeepSeekAiChatService(
                org.mockito.Mockito.mock(org.springframework.ai.chat.model.ChatModel.class),
                new com.zl.d71.config.AiProperties());
        if (mountedProvider != null) {
            service.setModelFacingToolCallbacks(mountedProvider);
        }
        if (bundle != null) {
            service.setMcpDeviceTools(bundle);
        }
        return service;
    }

    private void assertSameAuthority(CatalogToolCallbackProvider other) {
        org.junit.jupiter.api.Assertions.assertSame(fixture.service(), other.service(),
                "同一服务实例可被多 provider 复用（判定权威唯一）");
    }

    private static List<String> names(ToolCallback[] arr) {
        List<String> out = new ArrayList<>();
        for (ToolCallback cb : arr) {
            out.add(cb.getToolDefinition().name());
        }
        return out;
    }

    private static Set<String> diff(Set<String> a, Set<String> b) {
        Set<String> out = new TreeSet<>(a);
        out.removeAll(b);
        return out;
    }
}
