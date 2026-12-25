package com.zl.d72.tool.config;

import com.zl.d72.tool.config.ToolBudgetPolicy;
import com.zl.d72.tool.config.ToolRetryPolicy;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * app.tool.* 配置（默认全关：enabled=false 时容器零新 Bean、主链路零行为差异，
 * 对齐 app.rerank 装配范式）。校验失败=启动失败（禁带病运行）。
 *
 * <p>注：本迭代 yml 不新增 app.tool 段——默认值即冻结口径；开启走显式配置。</p>
 */
@ConfigurationProperties(prefix = "app.tool")
public class ToolProperties {

    /** 装配总开关（默认关）。 */
    private boolean enabled = false;

    /** 单工具超时毫秒（契约级默认；目录 spec.timeoutMillis 为准，此类为覆盖上界）。 */
    private int timeoutMillis = 3000;

    /** 超时硬上界（KP8）。 */
    private int timeoutMaxMillis = 10000;

    /** 工具链总预算毫秒（KP8/G-6，本轮单工具=同值声明）。 */
    private int chainBudgetMillis = 10000;

    /** 结果条数上限（契约级默认，目录 spec 为准）。 */
    private int maxItems = 5;

    /** 台账文件（temp_docs/ 沿用 rerank ledger 同约定，F15）。 */
    private String ledgerPath = "docs/temp_docs/D72/tool-ledger.jsonl";

    /**
     * 写面开关（§7.2 M2 改语义）。
     *
     * <p>前代口径为「恒 false，置 true 也不解锁任何写路径——无写装配存在」（KP7/H3）。
     * 起本键成为<b>写面总闸</b>：{@code true} 仍<b>不单独</b>解锁，必须同时满足
     * ① {@link #writeAllowedTools} 非空且全部 ∈ {@code ToolCatalog.WRITE_ALLOWED_TOOLS}
     * ② 该工具在 catalog 中风险级为 {@code R4_WRITE_SCOPED}、副作用为 {@code DB_WRITE}
     * ③ 当前非 prod profile（判定在装配点，{@link #requireValid()} 无 Environment 可见）。
     * 三条件缺一即运行期落 {@code TOOL_SIDE_EFFECT_FORBIDDEN}——本键不是单点授权面。</p>
     */
    private boolean allowWrite = false;

    /**
     * 写面白名单（app.tool.write-allowed-tools）。默认空＝即使 {@code allow-write=true}
     * 也无任何工具被放行（fail-closed）。取值必须命中
     * {@code ToolCatalog.WRITE_ALLOWED_TOOLS} 的 Java 权威集，否则启动失败——
     * 配置面不得比 Java 面更宽（任务书 §6.4-5、§13-11）。
     */
    private List<String> writeAllowedTools = List.of();

    /**
     * 工单草稿故障窗口毫秒（app.tool.ticket-draft-window-millis），默认 1 h。
     * 合法区间 {@code 60000..86400000}，越界即启动失败（禁静默回落默认值，
     * 与 {@code ToolBudgetPolicy.validate} 同纪律；任务书 §14 D-04）。
     */
    private long ticketDraftWindowMillis =
            com.zl.d72.tool.draft.TicketDraftIdempotencyPolicy.WINDOW_MILLIS_DEFAULT;

    /**
     *  审批 TTL 毫秒（app.tool.ticket-approval-ttl-millis，任务书 §5.3）。
     * 合法区间 {@code 3_600_000..604_800_000}（1 h..7 d），越界＝启动失败。
     * 权威判定件为 {@code TicketDraftApprovalTtlPolicy} 常量族（与 TicketApprovalService
     * 的 @Value 读同一键——双读单源，键名唯一）。
     */
    private long ticketApprovalTtlMillis =
            com.zl.d72.tool.draft.TicketDraftExpiryPolicy.TTL_DEFAULT_MILLIS;

    // ==== 新增四键（任务书 §7.2-⑤；默认值与合法区间唯一源＝ToolBudgetPolicy）====

    /** 轴一：同时在途调用数上限（app.tool.max-concurrent-invocations）。 */
    private int maxConcurrentInvocations = ToolBudgetPolicy.MAX_CONCURRENT_DEFAULT;

    /** 轴二：同一身份窗口内累计调用次数上限（app.tool.max-invocations-per-window）。 */
    private int maxInvocationsPerWindow = ToolBudgetPolicy.MAX_INVOCATIONS_DEFAULT;

    /** 轴二的时间载体：滚动窗口毫秒，"一轮"的服务端近似（app.tool.invocation-window-millis）。 */
    private long invocationWindowMillis = ToolBudgetPolicy.WINDOW_MILLIS_DEFAULT;

    /** 并发许可等待上限毫秒，必须 < timeoutMillis（app.tool.invocation-acquire-wait-millis）。 */
    private long invocationAcquireWaitMillis = ToolBudgetPolicy.ACQUIRE_WAIT_MILLIS_DEFAULT;

    // ====  新增四键（任务书 §5.2；默认值与合法区间唯一源＝ToolRetryPolicy，禁在此写死字面量）====

    /**
     * 重试尝试数上限，<b>含首次</b>（app.tool.max-attempts）。默认 1＝不重试——
     * 与 {@code permission-side-effect-matrix.json} 逐行在册文案「不重试」及
     * catalog {@code policy.retryPolicy=NONE} 保持默认态一致（matrix 属前代冻结件，
     * 本轮未获授权改动，故默认不得反转其语义）；合法区间 1..3 对齐模型层
     * {@code ModelCallProperties} 的 {@code @Min(1) @Max(3)}（F20）。
     */
    private int maxAttempts = ToolRetryPolicy.MAX_ATTEMPTS_DEFAULT;

    /** 首次重试前的退避毫秒（app.tool.retry-initial-backoff-millis），0＝无退避。 */
    private long retryInitialBackoffMillis = ToolRetryPolicy.INITIAL_BACKOFF_DEFAULT;

    /** 退避上限毫秒（app.tool.retry-max-backoff-millis），必须 ≥ 首次退避。 */
    private long retryMaxBackoffMillis = ToolRetryPolicy.MAX_BACKOFF_DEFAULT;

    /**
     * 工具执行记录账路径（app.tool.exec-record-path，§4 裁决三）。
     * <b>与权威 21 列台账分文件</b>（{@link #ledgerPath} 逐字不动，I5）；
     * 默认落 temp_docs 同目录，沿用"观测件不入权威面"口径。
     */
    private String execRecordPath = "docs/temp_docs/D72/tool-exec-record.jsonl";

    /** 启动校验（对齐 RerankProperties.requireValid 范式）。 */
    public void requireValid() {
        if (timeoutMillis <= 0 || timeoutMillis > timeoutMaxMillis || timeoutMaxMillis > 10000) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: 超时配置越界（默认3000/上界10000）");
        }
        if (chainBudgetMillis <= 0 || chainBudgetMillis > 10000) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: 链预算越界（≤10000，response-timeout 1/3）");
        }
        if (maxItems <= 0 || maxItems > 20) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: maxItems 越界（1..20）");
        }
        // J3（任务书 §4.2）：写面白名单里出现审批动词=「想用工具闸口给审批开后门」，
        // 无条件拒（先于 allow-write 分支——即使闸关着，越权名单本身也是口径脱节）。
        // 判据同源 ToolCatalog.APPROVAL_VERB_TOKENS（禁在本类复制字面量集，F24 多源教训）。
        if (writeAllowedTools != null) {
            for (String name : writeAllowedTools) {
                if (name == null) {
                    continue;
                }
                String lower = name.toLowerCase(java.util.Locale.ROOT);
                for (String verb : com.zl.d72.tool.ToolCatalog.APPROVAL_VERB_TOKENS) {
                    if (lower.contains(verb)) {
                        throw new IllegalStateException("TOOL_CONFIG_INVALID: write-allowed-tools"
                                + " 含审批动词（I1 通道隔离违令）: " + name + "（动词=" + verb + "）");
                    }
                }
            }
        }
        // （任务书 §5.3）：审批 TTL 区间校验——无条件（审批通道不依赖工具写闸）
        if (ticketApprovalTtlMillis < com.zl.d72.tool.draft.TicketDraftExpiryPolicy.TTL_MIN_MILLIS
                || ticketApprovalTtlMillis > com.zl.d72.tool.draft.TicketDraftExpiryPolicy.TTL_MAX_MILLIS) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: 审批 TTL 越界（实测="
                    + ticketApprovalTtlMillis + "，合法 3600000..604800000 ms，禁静默回落）");
        }
        // ==== §7.2 M2：allow-write 由「恒 false 常量锁」改为「写面总闸（非单点授权）」 ====
        // 前代文案「本迭代写面结构性禁止（KP7），allow-write 不可为 true」已不适用；
        // 但 fail-closed 方向不变：空白名单/越权白名单/窗口越界一律启动失败，
        // 禁「配置读不到就按默认放行」。prod profile 判定不在本件（properties 看不到
        // Environment），落在装配点 ToolAssemblyConfiguration.isProdProfile（M4b）。
        if (allowWrite) {
            if (writeAllowedTools == null || writeAllowedTools.isEmpty()) {
                throw new IllegalStateException("TOOL_CONFIG_INVALID: allow-write=true 必须显式给出"
                        + " write-allowed-tools（空值不得靠默认放行）");
            }
            for (String name : writeAllowedTools) {
                if (!com.zl.d72.tool.ToolCatalog.WRITE_ALLOWED_TOOLS.contains(name)) {
                    throw new IllegalStateException("TOOL_CONFIG_INVALID: write-allowed-tools 越出"
                            + " Java 权威白名单: " + name);
                }
            }
            if (ticketDraftWindowMillis < com.zl.d72.tool.draft.TicketDraftIdempotencyPolicy.WINDOW_MILLIS_MIN
                    || ticketDraftWindowMillis > com.zl.d72.tool.draft.TicketDraftIdempotencyPolicy.WINDOW_MILLIS_MAX) {
                throw new IllegalStateException("TOOL_CONFIG_INVALID: 工单草稿故障窗口越界（实测="
                        + ticketDraftWindowMillis + "，合法 60000..86400000 ms）");
            }
        }
        //（§5.3-②/②A）：预算三轴区间校验，界外即启动失败，禁静默回落默认值
        //  §4 裁决二第 4 条：统一不等式一并进本校验链——
        //   acquireWait + n×timeout + Σbackoff(1..n-1) ≤ chainBudget
        // 越界＝启动失败（I8）。默认 n=1 时退化为 250+3000=3250 ≤ 10000，
        // 故既有部署零行为变化；一旦把 max-attempts 调到 2/3 而不同步抬链预算，
        // 装配期即拒，而不是等到线上最坏情况超时。
        //（§5.3-②/②A）：预算三轴区间校验，界外即启动失败，禁静默回落默认值
        //  §4 裁决二第 4 条：统一不等式一并进本校验链——
        //   acquireWait + n×timeout + Σbackoff(1..n-1) ≤ chainBudget
        // 越界＝启动失败（I8）。默认 n=1 时退化为 250+3000=3250 ≤ 10000，
        // 故既有部署零行为变化；一旦把 max-attempts 调到 2/3 而不同步抬链预算，
        // 装配期即拒，而不是等到线上最坏情况超时。
        //
        // 注（Q1 缺陷扫描结论）：exec-record-path 的"非空"硬约束<b>刻意不加</b>——
        // 在册裁决（ToolConfigValidationTest V-7）已认定"留空会每次写失败并被计数暴露"
        // 是可观测的既有设计，把它升级为启动失败门禁属"建议级规范擅自升级为强制门禁"。
        // 留空的可观测路径：service.execRecordWriteFailedTotal() 递增 ＋ ERROR 日志。
        ToolBudgetPolicy.validate(maxConcurrentInvocations, maxInvocationsPerWindow,
                invocationWindowMillis, invocationAcquireWaitMillis, timeoutMillis,
                maxAttempts, retryInitialBackoffMillis, retryMaxBackoffMillis, chainBudgetMillis);
    }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public int getTimeoutMillis() { return timeoutMillis; }
    public void setTimeoutMillis(int timeoutMillis) { this.timeoutMillis = timeoutMillis; }
    public int getTimeoutMaxMillis() { return timeoutMaxMillis; }
    public void setTimeoutMaxMillis(int timeoutMaxMillis) { this.timeoutMaxMillis = timeoutMaxMillis; }
    public int getChainBudgetMillis() { return chainBudgetMillis; }
    public void setChainBudgetMillis(int chainBudgetMillis) { this.chainBudgetMillis = chainBudgetMillis; }
    public int getMaxItems() { return maxItems; }
    public void setMaxItems(int maxItems) { this.maxItems = maxItems; }
    public String getLedgerPath() { return ledgerPath; }
    public void setLedgerPath(String ledgerPath) { this.ledgerPath = ledgerPath; }
    public boolean isAllowWrite() { return allowWrite; }
    public void setAllowWrite(boolean allowWrite) { this.allowWrite = allowWrite; }

    /** 写面白名单（新增，可空＝不放行任何工具）。 */
    public List<String> getWriteAllowedTools() { return writeAllowedTools; }
    public void setWriteAllowedTools(List<String> writeAllowedTools) {
        this.writeAllowedTools = writeAllowedTools == null ? List.of() : List.copyOf(writeAllowedTools);
    }

    /** 工单草稿故障窗口毫秒（新增）。 */
    public long getTicketDraftWindowMillis() { return ticketDraftWindowMillis; }
    public void setTicketDraftWindowMillis(long ticketDraftWindowMillis) {
        this.ticketDraftWindowMillis = ticketDraftWindowMillis;
    }

    /**  审批 TTL 毫秒。 */
    public long getTicketApprovalTtlMillis() { return ticketApprovalTtlMillis; }
    public void setTicketApprovalTtlMillis(long ticketApprovalTtlMillis) {
        this.ticketApprovalTtlMillis = ticketApprovalTtlMillis;
    }

    public int getMaxConcurrentInvocations() { return maxConcurrentInvocations; }
    public void setMaxConcurrentInvocations(int maxConcurrentInvocations) {
        this.maxConcurrentInvocations = maxConcurrentInvocations;
    }

    public int getMaxInvocationsPerWindow() { return maxInvocationsPerWindow; }
    public void setMaxInvocationsPerWindow(int maxInvocationsPerWindow) {
        this.maxInvocationsPerWindow = maxInvocationsPerWindow;
    }

    public long getInvocationWindowMillis() { return invocationWindowMillis; }
    public void setInvocationWindowMillis(long invocationWindowMillis) {
        this.invocationWindowMillis = invocationWindowMillis;
    }

    public long getInvocationAcquireWaitMillis() { return invocationAcquireWaitMillis; }
    public void setInvocationAcquireWaitMillis(long invocationAcquireWaitMillis) {
        this.invocationAcquireWaitMillis = invocationAcquireWaitMillis;
    }

    // ====  新增四键 getter/setter（Spring  relaxed binding：max-attempts / retry-initial-backoff-millis /
    //      retry-max-backoff-millis / exec-record-path）====

    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }

    public long getRetryInitialBackoffMillis() { return retryInitialBackoffMillis; }
    public void setRetryInitialBackoffMillis(long retryInitialBackoffMillis) {
        this.retryInitialBackoffMillis = retryInitialBackoffMillis;
    }

    public long getRetryMaxBackoffMillis() { return retryMaxBackoffMillis; }
    public void setRetryMaxBackoffMillis(long retryMaxBackoffMillis) {
        this.retryMaxBackoffMillis = retryMaxBackoffMillis;
    }

    public String getExecRecordPath() { return execRecordPath; }
    public void setExecRecordPath(String execRecordPath) { this.execRecordPath = execRecordPath; }

    /** 装配用快照（校验后取，禁在未 {@link #requireValid()} 的路径上直接构造策略）。 */
    public ToolRetryPolicy retryPolicySnapshot() {
        return ToolRetryPolicy.of(maxAttempts, retryInitialBackoffMillis, retryMaxBackoffMillis);
    }
}
