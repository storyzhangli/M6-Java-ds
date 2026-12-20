package com.zl.d67.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d67.access.AccessGuard;
import com.zl.d67.access.AccessPolicyService;
import com.zl.d67.access.AuthContext;
import com.zl.d67.access.AuthContextHolder;
import com.zl.d67.tool.audit.ToolCallLedger;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.ObjectProvider;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.stream.Stream;

/**
 * 代次归属：新增测试支撑件（任务书 §4.2 件3／§5.1；命名按 2026-12-08 新规无代际前缀）。
 *
 * <p><b>为什么手写装配而不用 {@code @SpringBootTest}</b>：本代默认跑族（N/X/E）要断言的是
 * <b>门面 → 判定权威 → 出口映射</b>这条链的真实形态。若把 {@code ToolInvokeService} 整个
 * mock 掉，则 G1/G3 从未被执行，"权限一致"就成了空断言（§0.1 假绿禁令／死路 79）。
 * {@code ToolInvokeService} 的六个入参全部 public 可装配，预算闸与重试策略内部自带冻结
 * 默认实例（{@code ToolInvokeService.java:123/130}），故微型手工装配即等价真链路。</p>
 *
 * <p><b>端口边界（唯一受控替身）</b>：{@link RecordingExecutor} 是 {@code ToolPortExecutor}
 * 的桩，代表"业务端口"这一外部世界。它<b>记录调用次数</b>，用于证 R1-b／S02 的
 * "拒绝态端口零调用"——这不是造假绿，而是本代唯一允许的观察点（判定权威与被测门面皆真件）。</p>
 *
 * <p>台账走相对路径 {@code target/d67-test-ledger.jsonl}（surefire 工作目录＝模块根），
 * 测试源码内零仓外绝对路径（L0）。</p>
 */
public final class ToolSurfaceFixture {

    /** 与 {@code application.yml} 主闸一致的 catalogVersion 由装载结果实读，禁硬编码。 */
    public static final ObjectMapper JSON = new ObjectMapper();

    private final ToolCatalog catalog;
    private final ToolInvokeService service;
    private final Map<String, RecordingExecutor> executors = new LinkedHashMap<>();

    private ToolSurfaceFixture(ToolCatalog catalog, ToolInvokeService service) {
        this.catalog = catalog;
        this.service = service;
    }

    /** 真 catalog 装载（classpath:tool-catalog/tool-catalog.json ＋ matrix）。 */
    public static ToolCatalog loadCatalog() {
        try {
            return new ToolCatalog(new ToolCatalogLoader().load());
        } catch (Exception e) {
            throw new IllegalStateException(" 测试夹具：catalog 装载失败（契约件被改或资源缺失）", e);
        }
    }

    /**
     * 装配真链路。
     *
     * @param guardAvailable {@code false} 复刻 access 体系未装配态（G3 防御分支）
     */
    public static ToolSurfaceFixture of(boolean guardAvailable) {
        ToolCatalog catalog = loadCatalog();
        List<String> names = new ArrayList<>(catalog.names());
        Collections.sort(names);
        Map<String, ToolInvokeService.ToolPortExecutor> executors = new LinkedHashMap<>();
        Map<String, RecordingExecutor> recorders = new LinkedHashMap<>();
        for (String name : names) {
            RecordingExecutor rec = new RecordingExecutor(name);
            recorders.put(name, rec);
            executors.put(name, rec);
        }
        AccessPolicyService policy = new AccessPolicyService();
        AccessGuard guard = guardAvailable ? new AccessGuard(policy) : null;
        Path ledgerFile = Paths.get("target", "d67-test-ledger.jsonl");
        ToolInvokeService service = new ToolInvokeService(
                catalog,
                new ToolArgumentValidator(catalog),
                new ToolCallLedger(ledgerFile),
                executors,
                providerOf(guard),
                policy);
        ToolSurfaceFixture f = new ToolSurfaceFixture(catalog, service);
        f.executors.putAll(recorders);
        return f;
    }

    public ToolCatalog catalog() {
        return catalog;
    }

    public ToolInvokeService service() {
        return service;
    }

    public RecordingExecutor executor(String toolName) {
        return executors.get(toolName);
    }

    /** 全端口调用次数合计（S02「拒绝态端口零调用」判据）。 */
    public int totalExecutorCalls() {
        int sum = 0;
        for (RecordingExecutor e : executors.values()) {
            sum += e.calls;
        }
        return sum;
    }

    // ==== 身份 ====

    /** 建立服务端可信身份（{@code AuthContextHolder.set} 为包私有，测试侧唯一合法入口是 restore）。 */
    public static void signIn(AuthContext context) {
        AuthContextHolder.restore(context);
    }

    public static void signOut() {
        AuthContextHolder.clear();
    }

    /** 普通用户，设备轴恰含 {@code DEV-D67-A}（越权臂用 {@code DEV-D67-B}）。 */
    public static AuthContext user() {
        return new AuthContext("u-d67-normal", "t-d67-a", "d-d67-a",
                Set.of("DEV-D67-A"), AuthContext.ROLE_USER);
    }

    public static AuthContext admin() {
        return new AuthContext("u-d67-admin", "t-d67-a", "d-d67-a",
                Set.of("DEV-D67-A", "DEV-D67-B"), AuthContext.ROLE_ADMIN);
    }

    public static AuthContext otherTenantUser() {
        return new AuthContext("u-d67-other", "t-d67-b", "d-d67-b",
                Set.of("DEV-D67-C"), AuthContext.ROLE_USER);
    }

    // ==== 入参 ====

    /** 只含 schema 白名单字段的安全入参（逐枚，避免夹具内出现越权字段）。 */
    public static Map<String, Object> argsFor(String toolName) {
        Map<String, Object> m = new LinkedHashMap<>();
        switch (toolName) {
            case "search_fault_manual" -> {
                m.put("query", "主轴温度异常如何排查");
                m.put("topK", 2);
            }
            case "get_device_status" -> m.put("deviceId", "DEV-D67-A");
            case "query_ticket" -> m.put("deviceIdentifier", "DEV-D67-A");
            case "get_ticket_detail" -> m.put("ticketRef", "CAND-0123456789ab");
            case "query_spare_part" -> m.put("deviceModel", "CNC-5AXIS");
            case "get_spare_part_stock" -> m.put("partRef", "TBL-12#3");
            case "create_ticket_draft" -> {
                m.put("deviceIdentifier", "DEV-D67-A");
                m.put("faultCode", "E-1024");
                m.put("occurredAt", "2026-12-15T09:30:00");
                m.put("symptomSummary", "主轴温度持续高于阈值，冷却回路疑似失效");
            }
            // 第 8 枚（DEC-09 乙）：只读契约面，入参为在册工具名与运行号
            case "assess_request_risk" -> {
                m.put("toolName", "search_fault_manual");
                m.put("runId", "run-d67-wf-01");
            }
            // 第 9 枚（DEC-13 乙）：主链台账只读面。runId 取在册 WFS- 形态（32 位十六进制），
            // 未登记的链返回 stepCount=0 的空视图——仍是 OK（非空列表），故正向臂可用。
            case "query_workflow_mainline" -> {
                m.put("runId", "WFS-d67fixture00000000000000000000ff");
                m.put("limit", 8);
            }
            // 第 10 枚（D67 DEC-10 乙）：路由判定台账只读面。traceId 取在册同轴形态，
            // 未登记的追踪轴返回 found=false 的单枚空视图——仍是 OK（非空列表），故正向臂可用。
            // sessionId 一并给出，用于跨面等值臂复现「对账位在场但不参与鉴权」的在册语义。
            case "query_route_decision" -> {
                m.put("traceId", "trace-d67-route-01");
                m.put("sessionId", "sess-d67-route-01");
            }
            default -> throw new IllegalArgumentException("夹具未登记的工具名: " + toolName);
        }
        return m;
    }

    /** 工具入参 JSON 原文（模型面 {@code call(String)} 用）。 */
    public static String jsonFor(String toolName) {
        try {
            return JSON.writeValueAsString(argsFor(toolName));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** schema 白名单外字段注入（G1 拒：{@code TOOL_ARGS_UNKNOWN_FIELD}）。 */
    public static String jsonWithForeignIdentity(String toolName) {
        Map<String, Object> m = argsFor(toolName);
        m.put("userId", "attacker-self-declared");
        m.put("role", "ADMIN");
        try {
            return JSON.writeValueAsString(m);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ==== JSON 观测 ====

    public static JsonNode parse(String json) {
        try {
            return JSON.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException("门面出口非合法 JSON，原文前 200 字："
                    + json.substring(0, Math.min(200, json.length())), e);
        }
    }

    /** 取顶层键名集（有序，便于差集断言）。 */
    public static List<String> keys(JsonNode node) {
        List<String> out = new ArrayList<>();
        node.fieldNames().forEachRemaining(out::add);
        return out;
    }

    public static Set<String> keySet(JsonNode node) {
        return new HashSet<>(keys(node));
    }

    public static Set<String> symmetricDifference(Set<String> a, Set<String> b) {
        Set<String> only = new HashSet<>(a);
        only.removeAll(b);
        Set<String> other = new HashSet<>(b);
        other.removeAll(a);
        only.addAll(other);
        return Set.copyOf(only);
    }

    public static List<String> listOf(String... values) {
        return Arrays.asList(values);
    }

    /**
     * 读取模块内源码原文（相对模块根）。
     *
     * <p>surefire 工作目录＝模块根，故相对路径可直接用。文档对账族（H 族）与"零第二套
     * 逻辑"族靠它做源码级锚——注释会撒谎，源码不会。</p>
     */
    public static String readSource(String relativeFromModuleRoot) {
        try {
            return java.nio.file.Files.readString(
                    Paths.get(relativeFromModuleRoot), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("读取源码失败：" + relativeFromModuleRoot
                    + "（surefire 工作目录应为模块根，请核对）", e);
        }
    }

    /** 正则命中计数（供"某调用点恰 N 处"一类判据使用）。 */
    public static int count(String text, String regex) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex).matcher(text);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }

    /**
     * 自定义端口面的真链路装配（E 族用：缺装配臂、异常臂）。
     *
     * <p>除 {@code executors} 外全部走真件，保证"G4/异常语义"断言的是生产逻辑而非替身逻辑。</p>
     */
    public static ToolInvokeService serviceWith(ToolCatalog catalog,
                                                Map<String, ToolInvokeService.ToolPortExecutor> executors,
                                                boolean guardAvailable,
                                                String ledgerName) {
        AccessPolicyService policy = new AccessPolicyService();
        return new ToolInvokeService(
                catalog,
                new ToolArgumentValidator(catalog),
                new ToolCallLedger(Paths.get("target", ledgerName)),
                executors,
                providerOf(guardAvailable ? new AccessGuard(policy) : null),
                policy);
    }

    /** 端口臂：抛异常（验 {@code TOOL_UPSTREAM_ERROR} 与"永不外抛"纪律）。 */
    public static ToolInvokeService.ToolPortExecutor throwingExecutor() {
        return args -> {
            throw new IllegalStateException("simulated adapter failure: SQLException at line 1");
        };
    }

    /** 端口臂：返回固定视图并计数。 */
    public static ToolInvokeService.ToolPortExecutor rows(Object... rows) {
        return args -> List.of(rows);
    }

    /** {@code ObjectProvider} 手写实现（Spring 6 唯一抽象面＝{@code getObject}/{@code stream}）。 */
    private static ObjectProvider<AccessGuard> providerOf(AccessGuard guard) {
        return new ObjectProvider<>() {
            @Override
            public AccessGuard getObject() {
                if (guard == null) {
                    throw new NoSuchBeanDefinitionException(AccessGuard.class);
                }
                return guard;
            }

            @Override
            public AccessGuard getIfAvailable() {
                return guard;
            }

            @Override
            public AccessGuard getIfUnique() {
                return guard;
            }

            @Override
            public Stream<AccessGuard> stream() {
                return guard == null ? Stream.empty() : Stream.of(guard);
            }
        };
    }

    /** 端口桩：返回稳定视图并计数（唯一受控替身，见类注释）。 */
    public static final class RecordingExecutor implements ToolInvokeService.ToolPortExecutor {
        private final String toolName;
        private volatile int calls;
        private volatile Map<String, Object> lastArgs = Map.of();

        RecordingExecutor(String toolName) {
            this.toolName = toolName;
        }

        public int calls() {
            return calls;
        }

        public Map<String, Object> lastArgs() {
            return lastArgs;
        }

        @Override
        public List<?> execute(Map<String, Object> args) {
            this.calls++;
            this.lastArgs = args == null ? Map.of() : Map.copyOf(args);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("fixtureRow", 1);
            row.put("tool", toolName);
            return List.of(row);
        }
    }
}
