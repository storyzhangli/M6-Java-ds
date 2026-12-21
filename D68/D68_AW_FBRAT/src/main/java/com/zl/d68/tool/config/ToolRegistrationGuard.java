package com.zl.d68.tool.config;

import com.zl.d68.tool.ToolCatalog;
import com.zl.d68.tool.ToolInvokeService;
import com.zl.d68.tool.callback.CatalogToolCallbackProvider;
import com.zl.d68.tool.audit.ToolExecutionRecordLedger;
import com.zl.d68.tool.config.ToolBudgetGuard;
import com.zl.d68.tool.config.ToolProperties;
import com.zl.d68.tool.config.ToolRetryPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.*;

/**
 * 工具注册一致性守卫（任务书 §1 需求①A、§7.1 新增件、①B-1 断言对象）。
 *
 * <p><b>要堵的洞（F14/D-08）</b>：9 处 {@code @Tool} 声明 / 6 个名字 / 3 对同名
 * （{@code Disabled*Adapter} 与真实 Adapter 并存），且执行器注册表是 6 个字面量、
 * 无任何一致性断言——改 catalog 名、删 Adapter 都不会拒载。本类把三方对账从
 * "人工纪律"升级为"启动期结构不变量"：</p>
 *
 * <ol>
 * <li>catalog 声明名集 == service 执行器键集（差集双向为空）——改 catalog 名而漏改
 *     装配立即启动失败；</li>
 * <li>每个 {@code @Tool} 平铺声明名 ∈ catalog 声明名集——防"平铺面有、契约面无"；</li>
 * <li>catalog 每个名字都有 {@code @Tool} 实现面——防"契约面有、平铺面无"；</li>
 * <li><b>已装配 bean 之间</b> {@code @Tool} 重名数 == 0（同名重复源是未装配的
 *     {@code Disabled*Adapter}，故本断言现况即绿；一旦有人把 Disabled 重新
 *     {@code @Bean} 化即红）。</li>
 * </ol>
 *
 * <p><b>装配方式说明（授权边界内的取巧点，必须留痕）</b>：A4 把可改既有主码文件
 * 硬上限设为 5 个，而 {@code ToolAssemblyConfiguration} 不在其中——改它即越界。
 * 故本类走<b>自注册组件</b>（{@code @Component + @ConditionalOnProperty}，与
 * {@code ToolAssemblyConfiguration} 同一开关门控），在 {@code afterSingletonsInstantiated}
 * 期完成对账并把 {@link ToolBudgetGuard} 挂载给 service，零改动既有装配文件。
 * 同一时机也保证"任何请求进来之前闸已就位"。</p>
 */
@Component
@ConditionalOnProperty(prefix = "app.tool", name = "enabled", havingValue = "true")
public final class ToolRegistrationGuard implements SmartInitializingSingleton {

    private static final Logger LOG = LoggerFactory.getLogger(ToolRegistrationGuard.class);

    /** 平铺面扫描根：只认工具适配器包，禁把无关 bean 的注解算进对账。 */
    private static final String ADAPTER_PACKAGE = "com.zl.d68.tool.adapter";

    private final ApplicationContext context;
    private final ToolCatalog catalog;
    private final ObjectProvider<ToolInvokeService> invokeServiceProvider;
    private final ToolProperties properties;
    private volatile ToolBudgetGuard attached;
    private volatile ToolRetryPolicy attachedRetry;
    private volatile ToolExecutionRecordLedger attachedRecords;

    /**  第六方对账产出：模型侧挂载名集（未挂载＝空集，禁把它读成"契约也无工具"）。 */
    private volatile Set<String> mountedNames = Set.of();

    /**  容器内 {@code ToolCallbackProvider} Bean 只读快照（I10 计数守卫留痕）。 */
    private volatile int providerBeanCount;

    /** 已装配 bean 中命中 {@code Disabled*} 前缀的工具适配器名（抢注前置信号）。 */
    private final List<String> disabledAdapterBeans = new ArrayList<>();

    public ToolRegistrationGuard(ApplicationContext context, ToolCatalog catalog,
                                 ObjectProvider<ToolInvokeService> invokeServiceProvider,
                                 ToolProperties properties) {
        this.context = context;
        this.catalog = catalog;
        this.invokeServiceProvider = invokeServiceProvider;
        this.properties = properties;
    }

    @Override
    public void afterSingletonsInstantiated() {
        Map<String, Integer> annotated = discoverToolAnnotatedNames();
        ToolInvokeService service = invokeServiceProvider.getIfAvailable();
        Set<String> executorNames = service == null ? Set.of() : service.executorNames();
        verify(catalog.names(), executorNames, annotated);

        // 挂载预算闸（§7.2-②：闸在 service 内生效）。取"守卫现场构造"而非"@Bean"：
        // A4 把可改既有主码文件硬上限设为 5 个，ToolAssemblyConfiguration 不在其中，
        // 加 @Bean 即越界熔断；本组件与 ToolAssemblyConfiguration 同一开关门控，
        // 阈值仍来自已 requireValid() 校验过的 ToolProperties Bean（取值源不旁路）。
        ToolBudgetGuard guard = new ToolBudgetGuard(properties);
        this.attached = guard;

        // ==== ：重试策略与执行记录账走<b>同一挂载点、同一时序</b>（F30 口径）====
        // 为什么不在 ToolAssemblyConfiguration 里加 @Bean：该文件不在本轮授权改动面内
        // （§8/A4 与类注释 L38-43/L76-79 同纪律），而本组件已是预算闸的既定挂载点——
        // 复用它可以做到「零新装配通道」，且 Bean 未装配时（service==null）仍能构造出
        // 可断言的策略实例，启动臂与单测共用一条取值路径。
        // properties.retryPolicySnapshot() 内部即 ToolRetryPolicy.of(...)，越界会在此抛
        // IllegalStateException → 启动失败（I8）；统一不等式已在 requireValid() 校过。
        ToolRetryPolicy retry = properties.retryPolicySnapshot();
        this.attachedRetry = retry;
        // ==== FIX-Q1（缺陷扫描整改）：逐工具最坏链时校验 ====
        // 全局不等式在 ToolProperties#requireValid() 里用的是 properties.timeoutMillis，
        // 而运行期真实等待取自 catalog 的 spec.timeoutMillis（ToolInvokeService:425）。
        // 两值现巧合相等（均 3000），但不同源即 I8 隐患：契约面一旦抬高某工具超时，
        // 启动期会放行运行期真会越链预算的配置。
        // <b>刻意只在 max-attempts>1 时启用</b>：默认态（不重试）不得新增可失败面——
        // 本代承诺"零配置零行为差异"，把前代既存的 n=1 单工具超时问题升级成启动门禁
        if (retry.maxAttempts() > ToolRetryPolicy.MAX_ATTEMPTS_DEFAULT && service != null) {
            Map<String, ToolRetryPolicy.AttemptCeiling> ceilings = new TreeMap<>();
            for (String name : catalog.names()) {
                var spec = catalog.get(name);
                if (spec != null) {
                    ceilings.put(name, new ToolRetryPolicy.AttemptCeiling(
                            spec.sideEffect(), spec.timeoutMillis()));
                }
            }
            List<String> over = ToolRetryPolicy.perToolWorstCaseViolations(
                    guard.acquireWaitMillis(), ceilings, retry.maxAttempts(),
                    retry.initialBackoffMillis(), retry.maxBackoffMillis(),
                    guard.chainBudgetMillis());
            if (!over.isEmpty()) {
                throw new IllegalStateException("TOOL_CONFIG_INVALID: 逐工具最坏链时越出链预算"
                        + "（chainBudget=" + guard.chainBudgetMillis() + " ms，越界工具=" + over
                        + "）。请降低 max-attempts / 该工具 timeout，或提高 chain-budget-millis");
            }
        }
        ToolExecutionRecordLedger records =
                new ToolExecutionRecordLedger(Path.of(properties.getExecRecordPath()));
        this.attachedRecords = records;

        if (service != null) {
            service.attachBudgetGuard(guard);
            service.attachRetryPolicy(retry);
            service.attachExecutionRecordLedger(records);
        }
        // ==== 第六方对账 + I10 挂载面守卫（§4 裁决三/裁决八、§11 A7）====
        // 为什么必须在这里而不是新装配类里做：本组件已是"完成期唯一的工具侧对账点"，
        // 再开一个 SmartInitializingSingleton 会出现两闸时序不确定（谁先炸看不出因果）。
        boolean modelFacing = context.getEnvironment()
                .getProperty("app.tool.model-facing", Boolean.class, false);
        MountFacts facts = collectMountFacts();
        this.mountedNames = facts.mounted();
        this.providerBeanCount = facts.providerImplClasses().size();
        verifyMount(modelFacing, catalog.names(), facts, disabledAdapterBeans);
        //  A12：日志面扩三字段（重试上界 / 写面硬顶 / 记录账落点）。
        // 刻意<b>不打</b>入参与异常原文——注入异常文案只允许留在测试进程内存与 evidence 件。
        LOG.info("tool_registration_guard_ok catalog={} executors={} annotatedDeclared={} "
                        + "duplicates={} maxConcurrent={} maxInvocations={} windowMillis={} "
                        + "acquireWaitMillis={} chainBudgetMillis={} maxAttempts={} "
                        + "writeAttemptsHardCap={} execRecordPath={}",
                catalog.catalogVersion(), executorNames.size(), annotated.size(),
                duplicateCount(annotated), guard.maxConcurrentInvocations(),
                guard.maxInvocationsPerWindow(), guard.windowMillis(), guard.acquireWaitMillis(),
                guard.chainBudgetMillis(), retry.maxAttempts(),
                ToolRetryPolicy.DB_WRITE_ATTEMPTS_HARD_CAP, records.file());
        LOG.info("tool_model_facing_mount modelFacing={} providerCount={} mounted={} "
                        + "callbackBeans={} disabledAdapterBeans={}",
                modelFacing, facts.providerImplClasses().size(), facts.mounted(),
                facts.callbackBeanCount(), disabledAdapterBeans);
    }

    /**  模型侧挂载名集（未挂载＝空集）。 */
    public Set<String> mountedToolNames() {
        return mountedNames;
    }

    /**  容器内 provider Bean 计数（I10 断言对象）。 */
    public int providerBeanCount() {
        return providerBeanCount;
    }

    /**  挂载面只读取证快照（Bean 计数 + 实现类简名 + 直挂 ToolCallback Bean 数 + 挂载名集）。 */
    private MountFacts collectMountFacts() {
        String[] providerNames = context.getBeanNamesForType(ToolCallbackProvider.class);
        List<String> implClasses = new ArrayList<>();
        Set<String> mounted = new TreeSet<>();
        for (String beanName : providerNames) {
            Object bean;
            try {
                bean = context.getBean(beanName);
            } catch (RuntimeException e) {
                implClasses.add("<unresolvable:" + beanName + '>');
                continue;
            }
            if (bean == null) {
                continue;
            }
            implClasses.add(ClassUtils.getUserClass(bean.getClass()).getSimpleName());
            if (bean instanceof ToolCallbackProvider provider) {
                ToolCallback[] callbacks = provider.getToolCallbacks();
                if (callbacks != null) {
                    for (ToolCallback callback : callbacks) {
                        if (callback != null && callback.getToolDefinition() != null) {
                            mounted.add(callback.getToolDefinition().name());
                        }
                    }
                }
            }
        }
        int directCallbacks = context.getBeanNamesForType(ToolCallback.class).length;
        return new MountFacts(List.copyOf(implClasses), Set.copyOf(mounted), directCallbacks);
    }

    /** 挂载面事实载体（纯数据，供单测直接构造双臂）。 */
    public record MountFacts(List<String> providerImplClasses, Set<String> mounted,
                             int callbackBeanCount) {
    }

    /**
     * 第六方对账 + Disabled 抢注守卫 + I10 唯一权威守卫（纯判定面，无 Spring 依赖）。
     *
     * <p>四条不变量，缺一即启动失败：</p>
     * <ol>
     * <li><b>开关与装配互锁</b>：{@code model-facing=true} 必须恰有一枚 provider Bean；
     *     {@code model-facing=false} 必须零 provider Bean——后者专治"绕过开关直接
     *     {@code @Bean} 投放"，那是九代治理最省事的旁路形态（裁决八）。</li>
     * <li><b>实现类白名单</b>：provider 实现类简名必须是
     *     {@link CatalogToolCallbackProvider}（字符串式/扫描式第二权威一律拒）。</li>
     * <li><b>挂载名集 == 契约名集</b>（裁决三）：双向差集任一非空即红。</li>
     * <li><b>抢注前置信号</b>：已装配 bean 中不得出现 {@code Disabled*} 工具适配器，
     *     也不得出现直挂的 {@code ToolCallback} Bean（后者会让
     *     {@code ToolCallingAutoConfiguration#toolCallbackResolver} 按类型收集到
     *     第二份实现，正是重名 {@code @Tool} 抢注入模型的通道）。</li>
     * </ol>
     */
    public static void verifyMount(boolean modelFacing, Set<String> catalogNames,
                                   MountFacts facts, List<String> disabledBeans) {
        if (facts.callbackBeanCount() != 0) {
            throw new IllegalStateException("TOOL_MOUNT_INVALID: 容器内出现直挂 ToolCallback "
                    + "Bean（数=" + facts.callbackBeanCount() + "），自动装配的 resolver 会把它们"
                    + "一并收进权威集，形成第二权威（I10）——工具只能经 CatalogToolCallbackProvider 挂载");
        }
        if (!disabledBeans.isEmpty()) {
            throw new IllegalStateException("TOOL_MOUNT_INVALID: 已装配 bean 中出现降级保留件 "
                    + disabledBeans + "——它与现役适配器同名（F06/F07），一旦被扫描式注册抢注，"
                    + "模型侧症状是「工具能调但恒返 UNAVAILABLE」（裁决三）");
        }
        List<String> bad = new ArrayList<>();
        for (String impl : facts.providerImplClasses()) {
            if (!CatalogToolCallbackProvider.class.getSimpleName().equals(impl)) {
                bad.add(impl);
            }
        }
        if (!bad.isEmpty()) {
            throw new IllegalStateException("TOOL_MOUNT_INVALID: 容器内存在非桥接 provider "
                    + bad + "（桥接件唯一实现=" + CatalogToolCallbackProvider.class.getSimpleName()
                    + "）——第二个 provider 即第二个工具权威（I10/T-L 否决线）");
        }
        if (modelFacing && facts.providerImplClasses().isEmpty()) {
            throw new IllegalStateException("TOOL_MOUNT_INVALID: app.tool.model-facing=true "
                    + "但容器内无 provider Bean——开关与装配脱钩，模型侧实际零工具却自称已接通");
        }
        if (!modelFacing && !facts.providerImplClasses().isEmpty()) {
            throw new IllegalStateException("TOOL_MOUNT_INVALID: app.tool.model-facing=false "
                    + "却存在 provider Bean " + facts.providerImplClasses()
                    + "——绕过双闸的投放即旁路装配（默认零差异承诺失效）");
        }
        if (!modelFacing) {
            return; // 未开模型面：零挂载即正确态，不做名集比对（禁为此误红）
        }
        Set<String> declared = new TreeSet<>(catalogNames);
        Set<String> mounted = new TreeSet<>(facts.mounted());
        if (!declared.equals(mounted)) {
            Set<String> onlyCatalog = new TreeSet<>(declared);
            onlyCatalog.removeAll(mounted);
            Set<String> onlyMounted = new TreeSet<>(mounted);
            onlyMounted.removeAll(declared);
            throw new IllegalStateException("TOOL_MOUNT_INVALID: 挂载集与契约集不等（契约有而未挂载="
                    + onlyCatalog + "，挂载有而契约无=" + onlyMounted + "）");
        }
    }

    /** 已挂载的闸实例（诊断与启动臂断言用；未装配 service 时同样可读）。 */
    public ToolBudgetGuard attachedGuard() {
        return attached;
    }

    /** ：已挂载的重试策略（未挂载＝null，禁把它读成"无上限重试"）。 */
    public ToolRetryPolicy attachedRetryPolicy() {
        return attachedRetry;
    }

    /** ：已挂载的执行记录账（观测副本）落点句柄。 */
    public ToolExecutionRecordLedger attachedExecRecords() {
        return attachedRecords;
    }

    /**
     * 纯判定面（无 Spring 依赖，供单测直接双臂验证：合法集全绿 / 人为破坏即抛）。
     *
     * @param catalogNames  契约声明名
     * @param executorNames service 执行器注册表键集
     * @param annotated     {@code @Tool} 名 → 声明处数（同名重复的载体）
     */
    public static void verify(Set<String> catalogNames, Set<String> executorNames,
                              Map<String, Integer> annotated) {
        Set<String> declared = new TreeSet<>(catalogNames);
        Set<String> wired = new TreeSet<>(executorNames);
        // P-2 第五方对账（任务书 §4.3）：契约名集必须与审批动词排除集零交集。
        // J1 已在装载期拒载，本断言是装配面的第二证点——防「绕过 ToolCatalog 构造器
        // 直接塞 specs Map」的未来改法让 J1 单点失效（两闸独立，判据同源于 Java 常量）。
        for (String name : declared) {
            String lower = name.toLowerCase(Locale.ROOT);
            for (String verb : ToolCatalog.APPROVAL_VERB_TOKENS) {
                if (lower.contains(verb)) {
                    throw new IllegalStateException("TOOL_REGISTRATION_INVALID: 契约名命中审批动词排除集: "
                            + name + "（动词=" + verb + "）");
                }
            }
        }
        if (!declared.equals(wired)) {
            Set<String> onlyCatalog = new TreeSet<>(declared);
            onlyCatalog.removeAll(wired);
            Set<String> onlyExecutor = new TreeSet<>(wired);
            onlyExecutor.removeAll(declared);
            throw new IllegalStateException("TOOL_REGISTRATION_INVALID: catalog 声明与执行器接线不等集"
                    + "（契约有而未接线=" + onlyCatalog + "，接线有而契约无=" + onlyExecutor + "）");
        }
        for (String name : annotated.keySet()) {
            if (!declared.contains(name)) {
                throw new IllegalStateException("TOOL_REGISTRATION_INVALID: @Tool 声明名不在契约内: " + name);
            }
        }
        for (String name : declared) {
            if (!annotated.containsKey(name)) {
                throw new IllegalStateException("TOOL_REGISTRATION_INVALID: 契约工具无 @Tool 平铺实现面: " + name);
            }
        }
        int duplicates = duplicateCount(annotated);
        if (duplicates != 0) {
            throw new IllegalStateException("TOOL_REGISTRATION_INVALID: 已装配 @Tool 存在同名重复（数="
                    + duplicates + "）: " + annotated);
        }
    }

    private static int duplicateCount(Map<String, Integer> annotated) {
        int extra = 0;
        for (int count : annotated.values()) {
            extra += Math.max(0, count - 1);
        }
        return extra;
    }

    /** 反射扫描已实例化 bean 的 {@code @Tool} 方法（只看适配器包；Disabled 类未被装配即不计入）。 */
    private Map<String, Integer> discoverToolAnnotatedNames() {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (String beanName : context.getBeanDefinitionNames()) {
            Object bean;
            try {
                bean = context.getBean(beanName);
            } catch (RuntimeException e) {
                continue; // 代理/懒加载异常不参与对账（禁让守卫本身炸启动）
            }
            if (bean == null) {
                continue;
            }
            Class<?> type = ClassUtils.getUserClass(bean.getClass());
            if (type.getName() == null || !type.getName().startsWith(ADAPTER_PACKAGE)) {
                continue;
            }
            //  同一趟扫描顺带采集降级件装配信号（禁另开一遍 getBean 遍历）。
            if (type.getSimpleName().startsWith("Disabled")) {
                disabledAdapterBeans.add(beanName + '#' + type.getSimpleName());
            }
            for (Method m : type.getDeclaredMethods()) {
                Tool tool = m.getAnnotation(Tool.class);
                if (tool != null && !tool.name().isBlank()) {
                    out.merge(tool.name(), 1, Integer::sum);
                }
            }
        }
        return out;
    }

    /** 已发现的平铺名集合（诊断与单测断言辅助）。 */
    Set<String> discoveredNames() {
        return new LinkedHashSet<>(discoverToolAnnotatedNames().keySet());
    }
}
