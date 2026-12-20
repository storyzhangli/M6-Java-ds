package com.zl.d67.tool.adapter;

import com.zl.d67.access.AuthContext;
import com.zl.d67.access.AuthContextHolder;
import com.zl.d67.common.ResultCode;
import com.zl.d67.knowledge.retrieval.RetrievalException;
import com.zl.d67.tool.ToolCallContext;
import com.zl.d67.tool.port.RouteDecisionQueryPort;
import com.zl.d67.tool.port.model.RouteDecisionQueryArgs;
import com.zl.d67.tool.port.model.RouteDecisionView;
import com.zl.d67.workflow.model.WorkflowVerdict;
import com.zl.d67.workflow.route.RouteBranch;
import com.zl.d67.workflow.route.RouteDecisionPO;
import com.zl.d67.workflow.route.RouteDecisionRepository;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 分支决策台账适配器（D67 第 10 枚工具 {@code query_route_decision}，DEC-10 乙）。
 *
 * <p><b>零第二套逻辑的构造性说明</b>：本类只做三件事——按 {@code traceId} 取行
 * （{@link RouteDecisionRepository#findByTraceId}，该方法在 {@code METHOD_SURFACE} 注册表在册，
 * 本代不新增查询方法）、把 PO 的列逐列搬到视图、做租户与会话两项对账。<b>没有任何"读到账之后再判一次"
 * 的分支</b>：分支码／档位码／裁决码／失败码原样透传，因为判定权威在
 * {@code IntentRouter} 与 {@code RouteDecision}，不在这里。仓储方法面由 RT-8 反射钉死。</p>
 *
 * <p><b>{@code dispatched} 不是列，是派生值</b>：台账刻意没有"是否派发"列——
 * 派发与否可由在册两轴唯一推出（{@code branch != CLARIFY ∧ verdict != DENIED}）。
 * 加一列等于加一个可能与结论轴矛盾的权威位（写侧漏更新即账面自相矛盾），
 * 而派生永远不可能矛盾。这是本枚与第 9 枚在列设计上唯一的不同，理由记在此处而非注释里。</p>
 *
 * <p><b>租户硬边界（本枚唯一的判定分支，且它不是业务判定）</b>：账上 {@code tenant_id}
 * 与服务端 {@code ctx.tenantId()} 不一致即抛 {@code AUTH_FORBIDDEN}，由 service 单点映射为
 * {@code TOOL_DENIED_SCOPE}（同型先例＝{@code CatalogMainlineQueryAdapter:135} 与
 * {@code SessionDerivedTicketAdapter:138}）。跨租户与"不存在"<b>不同型</b>：本枚是对账读面，
 * 把越权静默成空账会让人以为"这句话没被路由过"。{@code ctx} 为 {@code null}
 * （{@code app.access.enabled=false} 的本地形态）时不做租户核验，此时唯一边界是
 * {@code trace_id} 的不可猜测性，该处置逐字登记在权限矩阵本行 {@code crossTenantHandling}，
 * 禁被读成"无鉴权通道"。</p>
 *
 * <p><b>三处描述逐字</b>：{@code @Tool description} ＝ catalog 条目 ＝ schema，
 * 单点常量 {@link #DESCRIPTION}（在册纪律，改一处必改三处；长度受
 * {@code ToolCatalog.DESCRIPTION_MAX_CHARS} 约束）。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
public class CatalogRouteDecisionAdapter implements RouteDecisionQueryPort {

    /** 三处逐字共用的描述串（单点常量，禁散落三份手抄）。 */
    public static final String DESCRIPTION = "只读查询路由层的分支判定台账：按追踪轴回显被判到的分支码、"
            + "置信档、裁决码、失败码、主名分、领先幅度、命中锚枚数与入参字符数。"
            + "何时用：核对一句话为何走澄清或被判拒绝。"
            + "何时不该用：本工具不触发判定、不写台账，也不返回任何用户原文（输入只回显字符数）；"
            + "未登记的追踪轴只回显 found=false。";

    private final RouteDecisionRepository repository;

    public CatalogRouteDecisionAdapter(RouteDecisionRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository 不可为 null");
    }

    @Override
    public List<RouteDecisionView> queryRouteDecision(RouteDecisionQueryArgs args, ToolCallContext ctx) {
        String traceId = args == null ? null : trimToNull(args.traceId());
        if (traceId == null) {
            // G1 的 schema 已拦空串；此处只兜直调路径（@Tool 面不经 service 时的退化入口）。
            return List.of(RouteDecisionView.empty(null, null));
        }
        List<RouteDecisionPO> rows = repository.findByTraceId(traceId);
        if (rows == null) {
            rows = List.of();
        }
        enforceTenantBoundary(rows, ctx);

        String claimedSession = trimToNull(args.sessionId());
        Boolean sessionMatched = null;
        if (claimedSession != null) {
            // 对账位：只判"所报会话是否与账上一致"，不参与鉴权（鉴权轴只有 ctx）。
            sessionMatched = matchesSession(rows, claimedSession);
            if (!sessionMatched) {
                return List.of(RouteDecisionView.empty(traceId, Boolean.FALSE));
            }
        }
        if (rows.isEmpty()) {
            return List.of(RouteDecisionView.empty(traceId, null));
        }
        return List.of(toView(traceId, rows.get(0), sessionMatched));
    }

    /**
     * @Tool 平铺面（与第 8／9 枚同范式）。执行链路由 {@code ToolInvokeService} 走 executors，
     * 不经本方法；本方法供原生 Tool Calling 直调与注解发现
     * （{@code ToolRegistrationGuard} 三方对账要求注解集含本枚）。
     */
    @Tool(name = "query_route_decision", description = DESCRIPTION)
    public List<RouteDecisionView> queryRouteDecisionTool(
            @ToolParam(description = "追踪轴标识（必填，与工具台账 trace_id 同轴）。"
                    + "未登记时返回 found=false 的空视图，不报错。") String traceId,
            @ToolParam(required = false, description = "可选：调用方所报会话号，仅用于与账上"
                    + " session_id 对账（不一致返回空视图），不参与鉴权。") String sessionId) {
        return queryRouteDecision(new RouteDecisionQueryArgs(traceId, sessionId), currentContext());
    }

    /** 单参兼容面上下文（同 {@code CatalogMainlineQueryAdapter#currentContext} 形制）。 */
    public static ToolCallContext currentContext() {
        AuthContext auth = AuthContextHolder.get();
        if (auth == null) {
            return null;
        }
        return new ToolCallContext("NA", auth.userId(), auth.tenantId(),
                auth.isAdmin() ? "ADMIN" : "USER", null, "NA", Instant.now());
    }

    // ==== 支撑 ====

    /** 租户硬边界：账上行租户与服务端身份不一致即拒读（同型先例＝主链台账面）。 */
    private static void enforceTenantBoundary(List<RouteDecisionPO> rows, ToolCallContext ctx) {
        if (ctx == null || rows.isEmpty()) {
            return;
        }
        String callerTenant = trimToNull(ctx.tenantId());
        if (callerTenant == null) {
            return;
        }
        for (RouteDecisionPO row : rows) {
            if (!callerTenant.equals(trimToNull(row.getTenantId()))) {
                throw new RetrievalException(ResultCode.PARAM_INVALID, "无权访问该资源", "AUTH_FORBIDDEN");
            }
        }
    }

    private static RouteDecisionView toView(String traceId, RouteDecisionPO row, Boolean sessionMatched) {
        String branch = blankToEmpty(row.getBranchCode());
        String verdict = blankToEmpty(row.getVerdictCode());
        // dispatched 为派生值（见类注释）：业务分支 且 非拒绝 ⇒ 已派发
        boolean dispatched = !branch.isEmpty()
                && RouteBranch.of(branch).isExecutable()
                && !WorkflowVerdict.DENIED.name().equals(verdict);
        return new RouteDecisionView(traceId, true, branch,
                blankToEmpty(row.getConfidenceCode()), verdict,
                blankToEmpty(row.getFailureCode()),
                intOrZero(row.getTopScore()), intOrZero(row.getMargin()),
                intOrZero(row.getAnchorCount()), intOrZero(row.getInputChars()),
                dispatched, sessionMatched);
    }

    private static boolean matchesSession(List<RouteDecisionPO> rows, String claimedSession) {
        for (RouteDecisionPO row : rows) {
            if (claimedSession.equals(trimToNull(row.getSessionId()))) {
                return true;
            }
        }
        return false;
    }

    private static int intOrZero(Integer value) {
        return value == null ? 0 : value;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String blankToEmpty(String value) {
        return value == null ? "" : value;
    }
}
