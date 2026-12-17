package com.zl.d64.tool.callback;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d64.access.AuthContextHolder;
import com.zl.d64.tool.ToolCatalog;
import com.zl.d64.tool.ToolCatalogLoader;
import com.zl.d64.tool.ToolDefinitionSpec;
import com.zl.d64.tool.ToolExecutionResult;
import com.zl.d64.tool.ToolInvocationRequest;
import com.zl.d64.tool.ToolInvokeService;
import com.zl.d64.tool.ToolReasonCode;
import com.zl.d64.tool.ToolStatus;
import com.zl.d64.tool.audit.ToolCallLedgerEntry;
import com.zl.d64.tool.callback.CatalogToolCallbackProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 契约背书的模型侧工具回调（ §4 裁决二、§11 A4）。
 *
 * <p><b>本件存在的唯一理由</b>：把 catalog 的 7 枚工具映射成 Spring AI 的
 * {@link ToolCallback}，同时<b>强制</b>每一次模型侧调用都回到
 * {@link ToolInvokeService#invoke(ToolInvocationRequest)}——即 G0/G1–G4 四闸、
 * 预算三轴、21 列权威台账与执行记录账全部照常生效。任务书 §4 裁决二已实证
 * 「一行 {@code ToolCallbacks.from(adapterBeans)} 即可接通」，但那条路会让
 * {@code create_ticket_draft} 的写面直落 {@code createDraft(...)}，四闸与双账
 * 全旁路且<b>单元测试仍显示绿</b>——那是本代最重的假绿风险，故本件把它定为不可达。</p>
 *
 * <p><b>三条硬纪律（逐条对应否决线）</b>：</p>
 * <ol>
 * <li><b>零 adapter 直连</b>：本文件不 import 任何 {@code com.zl.d64.tool.adapter.*}
 *     类型，执行入口只有 {@code service.invoke(...)}（T-A 静态扫描否决级断言）。</li>
 * <li><b>零第二权威</b>：{@code name}/{@code description} 取自
 *     {@link ToolDefinitionSpec}，{@code inputSchema} 取自
 *     {@code spec.schemaResource()} 指向的 classpath <b>原文字节</b>，构造期即断
 *     {@code ToolCatalogLoader.sha256Hex(原文) == catalog.schemaSha256(name)}
 *     （U13 实测：装载器只对外暴露解析后的 {@code JsonNode} 与摘要、<b>不</b>暴露原文，
 *     故本件自读同一资源路径而非新增副本——磁盘上仍只有那一件 schema 文件）。</li>
 * <li><b>永不 throw（裁决九 B1）</b>：{@code catch (Throwable)} → 结构化 JSON
 *     （{@code status/reasonCode/message} 三键必在），{@code message} 为人话且
 *     禁含堆栈/SQL/端口类名。理由：{@code spring-ai-autoconfigure-model-tool} 的
 *     配置元数据原文写明 {@code spring.ai.tools.throw-exception-on-error} 的
 *     {@code defaultValue: false}，即"工具异常转消息回喂模型"——若让异常原文进消息，
 *     D53 建立的脱敏纪律与"模型再发一轮 tool_calls"的隐性循环（需求②的真实成因候选）
 *     同时被击穿。本代另以 {@code application.yml} 显式钉 {@code true}（B2）作双保险，
 *     但 B1 不依赖 B2 生效。</li>
 * </ol>
 *
 * <p><b>身份轴（§4 裁决六，D-08 以 T-G 实测定案）</b>：{@link AuthContextHolder} 是
 * ThreadLocal，而回调执行线程由框架决定。本件在转投 service 之前<b>显式</b>检查身份，
 * 缺失即返回 {@code DENIED / TOOL_DENIED_CONTEXT} 结构化结果且<b>不</b>调用 service
 * （fail-closed，禁"拿不到身份就当成无租户放行"）。之所以返回而非抛异常：抛异常会走
 * 上面第 3 条的回喂路径，语义等价但把脱敏责任推给框架。实测形态与结论见
 * {@code evidence/D64/test/}（T-G）。</p>
 *
 * <p><b>链轴口径更正（必须如实回报，任务书 §5/§7）</b>：任务书写「requestId 由本轮
 * traceId 派生，禁每调用新 UUID 当链轴」，但现契约下不可达——
 * {@code ToolInvocationRequest} 只有 4 个组件（无 traceId/requestId 位），且
 * {@link ToolInvokeService#invoke(ToolInvocationRequest)} 内部自造
 * {@code newId()} 生成 traceId/requestId，桥接层无任何注入口（要注入须改 service 签名
 * 与请求契约，属 §17.4 未授权面）。本代的等价实现是：由
 * {@link CatalogToolCallbackProvider} 在每次模型请求的 options 构造点
 * （{@code DeepSeekAiChatService#buildModelOptions}）开一条 {@code chainId}，
 * 回调逐跳登记 {@code chainId + 该跳 service traceId/requestId}，
 * {@code chain-trace.jsonl} 由演示/测试侧从双账现读生成。因此「同 traceId 串 4 步」
 * 据实更正为「<b>同 chainId 串 4 跳，每跳携带自己的 service traceId</b>」；
 * 单跳内「21 列台账行 ↔ 执行记录行同 traceId 一致」（T-F）不受影响，逐字成立。</p>
 *
 * <p>本件不可变、无锁、可并发复用（同一实例可被多个虚拟线程同时调用）。</p>
 */
public final class CatalogBackedToolCallback implements ToolCallback {

    private static final Logger LOG = LoggerFactory.getLogger(CatalogBackedToolCallback.class);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final TypeReference<Map<String, Object>> ARGS_TYPE = new TypeReference<>() {
    };

    /** classpath 前缀，与 {@code ToolCatalogLoader} 的剥离口径逐字一致。 */
    private static final String CLASSPATH_PREFIX = "classpath:";

    /** 链账宿主（可空：纯单测构造时不记账，禁为此在生产装配路径传 null）。 */
    private final CatalogToolCallbackProvider owner;

    private final ToolInvokeService service;

    private final ToolDefinitionSpec spec;

    private final ToolDefinition definition;

    private final String catalogVersion;

    CatalogBackedToolCallback(CatalogToolCallbackProvider owner,
                              ToolInvokeService service,
                              ToolCatalog catalog,
                              ToolDefinitionSpec spec) {
        this.owner = owner;
        this.service = Objects.requireNonNull(service, "service");
        this.spec = Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(catalog, "catalog");
        this.catalogVersion = catalog.catalogVersion();
        // 权威三字段：name/description 取 spec，inputSchema 取 schema 原文并当场验摘要。
        String raw = readSchemaOriginal(catalog, spec);
        this.definition = new DefaultToolDefinition(spec.toolName(), spec.description(), raw);
    }

    /**
     * 读 schema 原文并做摘要对账（U13 定案形态）。
     *
     * <p>刻意不直接用 {@code catalog.schemaOf(name)} 的 {@code JsonNode} 重新序列化：
     * 重序列化会产生与磁盘文件<b>不同字节</b>的第二份文本（键序/空白/转义都可能变），
     * 那正是任务书 §4 裁决二「禁自撰 schema」要防的形态，也会让摘要断言失去意义。</p>
     */
    private static String readSchemaOriginal(ToolCatalog catalog, ToolDefinitionSpec spec) {
        String ref = spec.schemaResource();
        if (ref == null || ref.isBlank()) {
            throw new IllegalStateException("TOOL_BRIDGE_INVALID: spec 无 schemaResource，"
                    + "无法取得权威入参 schema（工具=" + spec.toolName() + "）");
        }
        String path = ref.startsWith(CLASSPATH_PREFIX)
                ? ref.substring(CLASSPATH_PREFIX.length()) : ref;
        byte[] bytes;
        try (InputStream in = CatalogBackedToolCallback.class.getClassLoader()
                .getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("TOOL_BRIDGE_INVALID: classpath 上找不到 schema "
                        + "资源（工具=" + spec.toolName() + "，路径=" + path + "）");
            }
            bytes = in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("TOOL_BRIDGE_INVALID: schema 读取失败（工具="
                    + spec.toolName() + "，路径=" + path + "）", e);
        }
        String actual = ToolCatalogLoader.sha256Hex(bytes);
        String expected = catalog.schemaSha256(spec.toolName());
        if (expected != null && !expected.equals(actual)) {
            throw new IllegalStateException("TOOL_BRIDGE_INVALID: schema 摘要与契约不符"
                    + "（工具=" + spec.toolName() + "，契约=" + expected + "，磁盘=" + actual
                    + "）——说明挂载面读到了第二份 schema，拒装");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /** 契约工具名（挂载集对账、守卫与文档共用）。 */
    public String toolName() {
        return spec.toolName();
    }


    /** 权威副作用分级名（T-D/T-F 断言与目录附录用）。 */
    public String sideEffectName() {
        return spec.sideEffect() == null ? "" : spec.sideEffect().name();
    }

    public int timeoutMillis() {
        return spec.timeoutMillis();
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return definition;
    }

    /** 抽象方法 {@code call(String)}：无 ToolContext 形态，与下面重载共用同一执行体。 */
    @Override
    public String call(String toolInput) {
        return call(toolInput, null);
    }

    /**
     * 模型侧调用入口（框架优先走这一版，§17.1 实证本重载为 default 可覆写）。
     *
     * @param toolInput 模型给的参数 JSON 原文（本件不解释语义，只解析成 Map 交 G1）
     * @param context   框架工具上下文；本代<b>不</b>从中取身份——身份唯一权威是
     *                  {@link AuthContextHolder}（模型可控面，取它即违反 KP1「模型不可
     *                  注入任何字段」）
     */
    @Override
    public String call(String toolInput, ToolContext context) {
        String chainId = owner == null ? null : owner.currentChainId();
        // 身份闸（裁决六 / D-08）：无服务端可信身份即拒，且端口零调用。
        if (AuthContextHolder.get() == null) {
            record(chainId, ToolStatus.DENIED.name(), ToolReasonCode.TOOL_DENIED_CONTEXT.name(),
                    null, null, 0L);
            LOG.warn("tool_callback_denied_context tool={} chainId={}", spec.toolName(), chainId);
            return view(spec.toolName(), ToolStatus.DENIED, ToolReasonCode.TOOL_DENIED_CONTEXT,
                    "缺少服务端可信身份，工具未执行（模型侧不可自证身份）", null, null);
        }
        Map<String, Object> args;
        try {
            args = parseArgs(toolInput);
        } catch (Reject reject) {
            record(chainId, ToolStatus.ARGS_INVALID.name(), reject.code.name(), null, null, 0L);
            return view(spec.toolName(), ToolStatus.ARGS_INVALID, reject.code, reject.getMessage(),
                    null, null);
        }
        ToolExecutionResult result;
        try {
            result = service.invoke(new ToolInvocationRequest(
                    spec.toolName(), catalogVersion, args, false));
        } catch (Throwable ex) {
            // 理论不可达（service 内部已全链捕获），仍按 B1 兜底：只出人话，不出栈。
            record(chainId, ToolStatus.ERROR.name(), ToolReasonCode.TOOL_UPSTREAM_ERROR.name(),
                    null, null, 0L);
            LOG.warn("tool_callback_unexpected_throw tool={} chainId={} exType={}",
                    spec.toolName(), chainId, ex.getClass().getSimpleName());
            return view(spec.toolName(), ToolStatus.ERROR, ToolReasonCode.TOOL_UPSTREAM_ERROR,
                    "工具执行异常，已按治理面归因（细节见服务端日志，不外显）", null, null);
        }
        String traceId = result.auditEntry() == null ? null : result.auditEntry().traceId();
        String requestId = result.auditEntry() == null ? null : result.auditEntry().requestId();
        record(chainId, name(result.status()), name(result.reasonCode()), traceId, requestId,
                result.elapsedMillis());
        return modelView(result);
    }

    /** 模型可见视图：只出治理面已认定可出的字段，禁出堆栈/SQL/端口类名。 */
    private static String modelView(ToolExecutionResult r) {
        return viewWithItems(r.toolName(), name(r.status()), name(r.reasonCode()),
                statusMessage(r), r.items(), r.totalCount(), r.elapsedMillis(),
                r.timeoutMillis(), r.auditEntry(), r.budgetOrNotEvaluated().gate(),
                r.budgetOrNotEvaluated().perTurn());
    }

    /** 拒绝/异常态视图（无 items 面）。 */
    private static String view(String toolName, ToolStatus status, ToolReasonCode code,
                               String message, String traceId, String requestId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("toolName", toolName);
        m.put("status", status.name());
        m.put("reasonCode", code.name());
        m.put("message", message);
        m.put("items", java.util.List.of());
        m.put("totalCount", 0);
        // 本视图恒为「四门阶段即拒」出口（端口结构上未被调用），0 是可证事实；
        // 已进重试环的出口（viewWithItems）不外显该键——桥接件只见一次 invoke 调用，
        // 真实尝试次数权威在 ToolExecutionRecord#attemptCount（执行记录面）。
        m.put("attemptCount", 0);
        return write(m);
    }

    private static String viewWithItems(String toolName, String status, String reasonCode,
                                        String message, Object items, int totalCount,
                                        long elapsedMillis, int timeoutMillis,
                                        ToolCallLedgerEntry entry, String budgetGate, int perTurn) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("toolName", toolName);
        m.put("status", status);
        m.put("reasonCode", reasonCode);
        m.put("message", message);
        m.put("items", items == null ? java.util.List.of() : items);
        m.put("totalCount", totalCount);
        m.put("elapsedMillis", elapsedMillis);
        m.put("timeoutMillis", timeoutMillis);
        m.put("budgetGate", budgetGate);
        m.put("perTurn", perTurn);
        if (entry != null) {
            m.put("traceId", entry.traceId());
            m.put("requestId", entry.requestId());
        }
        return write(m);
    }

    private static String write(Map<String, Object> m) {
        try {
            return MAPPER.writeValueAsString(m);
        } catch (IOException e) {
            // 序列化自身失败：仍必须返回可解析 JSON（禁把异常文本交回模型）。
            return "{\"toolName\":\"unknown\",\"status\":\"ERROR\","
                    + "\"reasonCode\":\"TOOL_UPSTREAM_ERROR\",\"message\":\"结果序列化失败\"}";
        }
    }

    private static String statusMessage(ToolExecutionResult r) {
        if (r.status() == ToolStatus.OK) {
            return "工具执行成功，命中 " + r.totalCount() + " 条";
        }
        if (r.status() == ToolStatus.EMPTY) {
            return "数据源可达但零命中（不是失败，也不是无权限）";
        }
        return "工具未返回数据：治理面判定为 " + name(r.status()) + "/" + name(r.reasonCode());
    }

    /** 参数解析：只接受 JSON 对象；语义校验（白名单/必填/oneOf）恒由 G1 单点负责。 */
    private static Map<String, Object> parseArgs(String toolInput) {
        if (toolInput == null || toolInput.isBlank()) {
            throw new Reject(ToolReasonCode.TOOL_ARGS_INVALID, "工具入参为空 JSON");
        }
        try {
            Map<String, Object> parsed = MAPPER.readValue(toolInput, ARGS_TYPE);
            return parsed == null ? Map.of() : parsed;
        } catch (IOException e) {
            throw new Reject(ToolReasonCode.TOOL_ARGS_INVALID, "工具入参不是合法 JSON 对象");
        }
    }

    private void record(String chainId, String status, String reasonCode,
                        String traceId, String requestId, long elapsedMillis) {
        if (owner != null) {
            owner.recordHop(chainId, spec.toolName(), status, reasonCode, traceId, requestId,
                    elapsedMillis);
        }
    }

    private static String name(Enum<?> value) {
        return value == null ? "" : value.name();
    }

    /** 内部拒绝信号（不外抛，仅在本类 {@code call} 内被就地转成结构化 JSON）。 */
    private static final class Reject extends RuntimeException {
        private final ToolReasonCode code;

        private Reject(ToolReasonCode code, String message) {
            super(message);
            this.code = code;
        }
    }
}
