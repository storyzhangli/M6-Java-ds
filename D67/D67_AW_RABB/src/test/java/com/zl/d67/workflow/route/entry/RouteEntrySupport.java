package com.zl.d67.workflow.route.entry;

import com.zl.d67.access.AuthContext;
import com.zl.d67.equipment.EquipmentFacts;
import com.zl.d67.workflow.route.RouteBranch;
import com.zl.d67.workflow.route.RouteDecisionPO;
import com.zl.d67.workflow.route.RouteDecisionRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/**
 * 入口族（RE-*）共享夹具（D67-R2）。
 *
 * <p><b>样例唯一数据源仍是 {@code RouteFixture} 的名册</b>：本件只按在册样例号取文本，
 * 绝不另立一份样例表（DEC-09 甲 同源纪律）。四分支的文本取高置信样例
 * {@code S03}/{@code S05}/{@code S10}/{@code S15}，不支持轨取零锚样例 {@code S17}，
 * 并列歧义取 {@code S18}。</p>
 *
 * <p><b>执行体替身是计数替身</b>：{@link RecordingExecutor} 记录调用次数与最后一次入参，
 * 使"拒绝出口执行体调用次数为 0"成为可断言的观测对象，而不是读代码推断。</p>
 *
 * @author  项目迭代 R2（路由接管真实入口）
 */
public final class RouteEntrySupport {

    /** 合成数据租户前缀（与 D66/D67 在册形制一致，零真值）。 */
    public static final String TENANT = "two-fixture-d67r2";

    /** 合成用户。 */
    public static final String USER_ID = "two-fixture-user";

    /** 合成管理员。 */
    public static final String ADMIN_ID = "two-fixture-admin";

    /** 台账追踪轴前缀（每例独立，避免同 trace 幂等位互相污染）。 */
    public static final String TRACE_PREFIX = "two-fixture-trace-";

    /** 知识问答分支的高置信在册样例号。 */
    public static final String KNOWLEDGE_SAMPLE = "S03";

    /** 设备状态分支的高置信在册样例号。 */
    public static final String DEVICE_SAMPLE = "S05";

    /** 工单查询分支的高置信在册样例号（需 ADMIN）。 */
    public static final String TICKET_QUERY_SAMPLE = "S10";

    /** 工单草稿分支的高置信在册样例号（需写面放行）。 */
    public static final String TICKET_DRAFT_SAMPLE = "S15";

    /** 零锚在册样例号（UNSUPPORTED 出口的正样本）。 */
    public static final String SILENT_SAMPLE = "S17";

    /** 并列歧义在册样例号（仍须落澄清轨的反样本）。 */
    public static final String TIE_SAMPLE = "S18";

    private RouteEntrySupport() {
    }

    /** 按样例号取在册文本（唯一数据源，禁在测试里重抄话语文本）。 */
    public static String textOf(String sampleId) {
        for (Object sample : com.zl.d67.workflow.route.RouteFixture.SAMPLES) {
            if (sample instanceof com.zl.d67.workflow.route.RouteFixture.Sample s && s.id().equals(sampleId)) {
                return s.text();
            }
        }
        throw new IllegalArgumentException("RE_FIXTURE_SAMPLE_ABSENT: 在册样例号不存在：" + sampleId);
    }

    /** 服务端可信身份（ADMIN＋设备范围开放）。 */
    public static AuthContext adminContext() {
        return new AuthContext(ADMIN_ID, TENANT, "dept-a", java.util.Set.of("ALL"), AuthContext.ROLE_ADMIN);
    }

    /** 服务端可信身份（USER＋设备范围开放＋非管理员）。 */
    public static AuthContext userContext() {
        return new AuthContext(USER_ID, TENANT, "dept-a",
                java.util.Set.of("SN-88213"), AuthContext.ROLE_USER);
    }

    /** 服务端可信身份（USER＋设备范围为空＝范围未开放）。 */
    public static AuthContext userWithoutScope() {
        return new AuthContext(USER_ID, TENANT, "dept-a", java.util.Set.of(), AuthContext.ROLE_USER);
    }

    /** 计数替身。 */
    public static final class RecordingExecutor implements RouteEntryDispatcher.BranchExecutor {

        private final String name;
        private final AtomicLong calls = new AtomicLong();
        private volatile String lastMessage = "";
        private volatile String lastBranch = "";
        private RuntimeException failure;

        RecordingExecutor(String name) {
            this.name = name;
        }

        @Override
        public String execute(com.zl.d67.workflow.route.RouteRequest request,
                              com.zl.d67.workflow.route.RouteDecision decision) {
            calls.incrementAndGet();
            lastMessage = request.message();
            lastBranch = decision.branch().name();
            if (failure != null) {
                throw failure;
            }
            return "payload-" + name;
        }

        /** 本替身被调用次数（拒绝与不支持出口对它的贡献必须断言为 0）。 */
        public long calls() {
            return calls.get();
        }

        /** 令下一次调用抛错（验证受控收口）。 */
        public void failWith(RuntimeException ex) {
            this.failure = ex;
        }

        /** 最后一次收到的原文（无调用时为空串）。 */
        public String lastMessage() {
            return lastMessage;
        }

        /** 最后一次判到的分支名。 */
        public String lastBranch() {
            return lastBranch;
        }
    }

    /** 四分支执行体替身集（本件登记四枚，装配自检用）。 */
    public static Map<RouteBranch, RecordingExecutor> fourExecutors() {
        Map<RouteBranch, RecordingExecutor> map = new LinkedHashMap<>();
        for (RouteBranch branch : RouteBranch.BUSINESS_BRANCHES) {
            map.put(branch, new RecordingExecutor(branch.name().toLowerCase(Locale.ROOT)));
        }
        return map;
    }

    /** 造一个登记了四枚替身执行体的派发器（身份基线在册、写面由入参决定）。 */
    public static RouteEntryDispatcher dispatcher(boolean writeAdmitted, boolean identityRequired,
                                                  RouteEntryDispatcher.FactsProbe probe,
                                                  Map<RouteBranch, RecordingExecutor> executors,
                                                  RouteDecisionRepository repository) {
        RouteEntryDispatcher dispatcher = new RouteEntryDispatcher(
                new com.zl.d67.workflow.route.IntentRouter(),
                new com.zl.d67.workflow.route.IntentScorer(),
                repository == null ? null : new com.zl.d67.workflow.route.RouteDecisionJournal(
                        repository, com.zl.d67.workflow.mainline.MainlineClock.fixed(1_700_000_000_000L, 0L)),
                () -> writeAdmitted,
                () -> identityRequired);
        for (Map.Entry<RouteBranch, RecordingExecutor> entry : executors.entrySet()) {
            dispatcher.register(entry.getKey(), entry.getValue());
        }
        if (probe != null) {
            dispatcher.withFactsProbe(probe);
        }
        return dispatcher;
    }

    /** 恒返回"无任何设备事实"的投影位（用于验证 UNSUPPORTED 的零事实前提）。 */
    public static RouteEntryDispatcher.FactsProbe emptyFactsProbe() {
        return (message, previous) -> new EquipmentFacts("", "", "", "", List.of(), "", "", "", false);
    }

    /** 恒返回"有故障码＋现象＋状态"的投影位（验证有事实时不得判不支持）。 */
    public static RouteEntryDispatcher.FactsProbe faultFactsProbe() {
        return (message, previous) -> com.zl.d67.workflow.route.RouteFixture.faultAndSymptom();
    }

    /** 只记录不校验的台账替身（{@code RouteDecisionRepository} 五法全实现）。 */
    public static final class RecordingRepository implements RouteDecisionRepository {

        /** 追加进来的判定行（顺序即判定顺序）。 */
        public final List<RouteDecisionPO> rows = new ArrayList<>();

        private final BooleanSupplier failOnAppend;

        RecordingRepository(BooleanSupplier failOnAppend) {
            this.failOnAppend = failOnAppend;
        }

        /** 造一个正常追加的替身。 */
        public static RecordingRepository capturing() {
            return new RecordingRepository(() -> false);
        }

        /** 造一个每次追加都抛错的替身（验证"尽力写入＋失败可见"）。 */
        public static RecordingRepository alwaysFailing() {
            return new RecordingRepository(() -> true);
        }

        @Override
        public int append(RouteDecisionPO row) {
            if (failOnAppend.getAsBoolean()) {
                throw new IllegalStateException("RE_FIXTURE_APPEND_FAILED: 替身强制写失败");
            }
            rows.add(row);
            return 1;
        }

        @Override
        public List<RouteDecisionPO> findByDecisionId(String decisionId) {
            return rows.stream().filter(row -> java.util.Objects.equals(row.getDecisionId(), decisionId)).toList();
        }

        @Override
        public List<RouteDecisionPO> findByTraceId(String traceId) {
            return rows.stream().filter(row -> java.util.Objects.equals(row.getTraceId(), traceId)).toList();
        }

        @Override
        public long countByTenant(String tenantId) {
            return rows.stream().filter(row -> java.util.Objects.equals(row.getTenantId(), tenantId)).count();
        }

        @Override
        public long countByBranch(String branchCode) {
            return rows.stream().filter(row -> java.util.Objects.equals(row.getBranchCode(), branchCode)).count();
        }
    }
}
