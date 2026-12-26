package com.zl.d73.workflow.route;

import com.zl.d73.workflow.mainline.MainlineClock;
import com.zl.d73.workflow.route.IntentRouter;
import com.zl.d73.workflow.route.MybatisRouteDecisionRepository;
import com.zl.d73.workflow.route.RouteDecision;
import com.zl.d73.workflow.route.RouteDecisionPO;
import com.zl.d73.workflow.route.RouteDecisionRepository;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * 判定入账器（DEC-08 乙：把 {@link RouteDecision} 变成 {@code two_route_decision} 的一行）。
 *
 * <p><b>本件是"结论轴 → 列"的唯一换算点</b>：证据件、第 10 枚工具回读、以及 RT-8 的
 * 前后对账读到的都是同一份换算结果。放在路由器之外而不是路由器之内，是因为
 * {@link IntentRouter} 必须保持零副作用（R3／R4 的可断言前提就是"它想调也没有可调的东西"）；
 * 一旦路由器自己写库，"低置信零执行体"这条断言就得改成"零端口调用"这种弱化表述。</p>
 *
 * <p><b>时钟注入</b>：{@code decided_at} 只能来自 {@link MainlineClock}
 * （沿用 D66 组件内禁自取系统时钟的在册纪律），单测用 {@link MainlineClock#fixed(long, long)}
 * 让同一入参的判定行可逐字重放。</p>
 *
 * <p><b>不落原文</b>：{@link #toRow} 的签名里根本没有文本参数，只有标识与决策对象——
 * 文本进不了台账不是靠"记得不调用"，而是<b>没有入口</b>。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
public final class RouteDecisionJournal {

    /** 行标识前缀（与 {@code MainlineRequest.newRunId()} 的 {@code WFS-} 同族形制）。 */
    public static final String DECISION_ID_PREFIX = MybatisRouteDecisionRepository.DECISION_ID_PREFIX;

    private final RouteDecisionRepository repository;
    private final MainlineClock clock;

    public RouteDecisionJournal(RouteDecisionRepository repository, MainlineClock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * 生成行标识。
     *
     * <p>形制权威在 {@link MybatisRouteDecisionRepository}（前缀常量＋长度下限），
     * 本方法只做一次拼接，不给它加任何业务语义（号段、日期前缀之类一律不做）。</p>
     */
    public static String newDecisionId() {
        return DECISION_ID_PREFIX + UUID.randomUUID().toString().replace("-", "");
    }

    /**
     * 结论 → 行（无副作用，可单测；{@code anchor_count} 取快照去重后的锚枚数）。
     *
     * @param decision  路由决策
     * @param traceId   追踪轴（与工具台账同轴，本表唯一键）
     * @param tenantId  服务端租户（禁自报）
     * @param sessionId 会话标识，{@code null} 写空串
     */
    public RouteDecisionPO toRow(RouteDecision decision, String traceId, String tenantId, String sessionId) {
        Objects.requireNonNull(decision, "decision");
        RouteSignals signals = decision.signals();
        RouteDecisionPO row = new RouteDecisionPO();
        row.setDecisionId(newDecisionId());
        row.setTraceId(Objects.requireNonNull(traceId, "traceId"));
        row.setTenantId(Objects.requireNonNull(tenantId, "tenantId"));
        row.setSessionId(sessionId == null ? "" : sessionId);
        row.setBranchCode(decision.branch().name());
        row.setConfidenceCode(decision.confidence().name());
        row.setVerdictCode(decision.verdict().name());
        row.setFailureCode(decision.failureCodeOrBlank());
        row.setTopScore(Integer.valueOf(signals.topScore()));
        row.setMargin(Integer.valueOf(signals.margin()));
        row.setAnchorCount(Integer.valueOf(signals.anchors().size()));
        row.setInputChars(Integer.valueOf(signals.inputChars()));
        row.setDecidedAt(clockTime());
        return row;
    }

    /**
     * 判定入账（一次请求一行；同 trace 幂等重放由仓储处置，本方法只透传影响行数）。
     *
     * @return {@code 1}＝新行，{@code 0}＝同 trace 同结论的幂等重放
     */
    public int record(RouteDecision decision, String traceId, String tenantId, String sessionId) {
        return repository.append(toRow(decision, traceId, tenantId, sessionId));
    }

    /** 墙钟读数（唯一时间来源）。 */
    public LocalDateTime clockTime() {
        return clock.now();
    }

    /** 台账端口是否可用（供装配自检与 boot 臂断言，不改变判定结论）。 */
    public RouteDecisionRepository repository() {
        return repository;
    }
}
