package com.zl.d66.tool.adapter;

import com.zl.d66.access.AuthContext;
import com.zl.d66.access.AuthContextHolder;
import com.zl.d66.common.ResultCode;
import com.zl.d66.knowledge.retrieval.RetrievalException;
import com.zl.d66.tool.ToolCallContext;
import com.zl.d66.tool.port.MainlineQueryPort;
import com.zl.d66.tool.port.model.MainlineQueryArgs;
import com.zl.d66.tool.port.model.MainlineQueryView;
import com.zl.d66.tool.port.model.MainlineStepView;
import com.zl.d66.workflow.mainline.MainlineStepPO;
import com.zl.d66.workflow.mainline.MainlineStepRepository;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 主链台账适配器（第 9 枚工具 {@code query_workflow_mainline}，DEC-13 乙）。
 *
 * <p><b>零第二套逻辑的构造性说明</b>：本类只做三件事——按 {@code runId} 取行
 * （{@link MainlineStepRepository#findByRunId}，该方法在 {@code METHOD_SURFACE} 注册表在册，
 * 本代不新增查询方法）、把 PO 的列逐列搬到视图、按在册上限截断。
 * <b>没有任何"读到账之后再判定"的分支</b>：结论轴（stage/verdict/failure）原样透传，
 * 因为判定权威在 {@code WorkflowMainline} 与状态轴，不在这里。
 * 仓储方法面由 {@code ML-1} 反射钉死，本类若被改成调其它方法会当场红。</p>
 *
 * <p><b>租户硬边界（本枚唯一的判定分支，且它不是业务判定）</b>：账上 {@code tenant_id}
 * 与服务端 {@code ctx.tenantId()} 不一致即抛 {@code AUTH_FORBIDDEN}，
 * 由 service 单点映射为 {@code TOOL_DENIED_SCOPE}（在册同型先例＝
 * {@code SessionDerivedTicketAdapter:138}）。跨租户与"不存在"<b>不同型</b>——这是刻意的：
 * 本枚是运维/对账读面，把越权静默成空账会让人以为链没跑，而留一条拒绝记录才是真信号。
 * {@code ctx} 为 {@code null}（{@code app.access.enabled=false} 的本地形态）时不做租户核验，
 * 此时唯一边界是 {@code run_id} 的 128-bit 随机性（{@code MainlineRequest.newRunId()}），
 * 该处置逐字登记在权限矩阵本行 {@code crossTenantHandling}，禁被读成"无鉴权通道"。</p>
 *
 * <p><b>三处描述逐字</b>：{@code @Tool description} ＝ catalog 条目 ＝ schema，
 * 单点常量 {@link #DESCRIPTION}（在册纪律，改一处必改三处）。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
public class CatalogMainlineQueryAdapter implements MainlineQueryPort {

    /** 在册返回条数上限（＝主链最大步数，见 {@code WorkflowMainline} 的 8 节点口径）。 */
    public static final int MAX_STEPS = 8;

    /** 三处逐字共用的描述串（单点常量，禁散落三份手抄）。 */
    public static final String DESCRIPTION = "只读查询确定性主流程（Workflow 主链）的步骤台账："
            + "按链标识回显每一步的节点码、阶段码、对外结论码、裁决码、失败码、入参字符数与耗时。"
            + "何时用：核对一条链是否按在册步序执行、某步为何判为拒答或超时。"
            + "何时不该用：本工具不触发执行、不推进状态轴、不写台账，也不返回任何提示词原文"
            + "或输入正文（输入只回显字符数）；未登记的链只回显 stepCount=0。";

    private final MainlineStepRepository repository;

    public CatalogMainlineQueryAdapter(MainlineStepRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository 不可为 null");
    }

    @Override
    public List<MainlineQueryView> queryMainline(MainlineQueryArgs args, ToolCallContext ctx) {
        String runId = args == null ? null : trimToNull(args.runId());
        if (runId == null) {
            // G1 的 schema 已拦空串；此处只兜直调路径（@Tool 面不经 service 时的退化入口）。
            return List.of(MainlineQueryView.empty(null, null));
        }
        List<MainlineStepPO> rows = repository.findByRunId(runId);
        if (rows == null) {
            rows = List.of();
        }
        enforceTenantBoundary(rows, ctx);

        String claimedSession = trimToNull(args.sessionId());
        Boolean sessionMatched = null;
        if (claimedSession != null) {
            // 对账位：只判定"调用方所报会话是否与账上一致"，不参与鉴权（鉴权轴只有 ctx）。
            sessionMatched = matchesSession(rows, claimedSession);
            if (!sessionMatched) {
                return List.of(MainlineQueryView.empty(runId, Boolean.FALSE));
            }
        }

        int limit = resolveLimit(args.limit());
        int total = rows.size();
        List<MainlineStepView> steps = new ArrayList<>(Math.min(total, limit));
        for (MainlineStepPO row : rows) {
            if (steps.size() >= limit) {
                break;
            }
            steps.add(toView(row));
        }
        boolean truncated = total > steps.size();
        return List.of(new MainlineQueryView(runId, total, steps.size(), truncated, steps,
                sessionMatched));
    }

    /**
     * @Tool 平铺面（与 {@code assess_request_risk} 同范式）。执行链路由
     * {@code ToolInvokeService} 走 executors，不经本方法；本方法供原生 Tool Calling 直调
     * 与注解发现（{@code ToolRegistrationGuard} 三方对账要求注解集含本枚）。
     */
    @Tool(name = "query_workflow_mainline", description = DESCRIPTION)
    public List<MainlineQueryView> queryWorkflowMainlineTool(
            @ToolParam(description = "链标识（必填，形如 WFS-＜32 位十六进制＞）。"
                    + "未登记时返回 stepCount=0 的空视图，不报错。") String runId,
            @ToolParam(required = false, description = "可选：调用方所报会话号，仅用于与账上"
                    + " session_id 对账（不一致返回空视图），不参与鉴权。") String sessionId,
            @ToolParam(required = false, description = "可选：返回步数上限，越界时取在册上限 8。")
                    Integer limit) {
        return queryMainline(new MainlineQueryArgs(runId, sessionId, limit), currentContext());
    }

    /**
     * 单参兼容面上下文（与 {@code SessionDerivedTicketAdapter#currentContext} 同型：
     * 身份唯一来源是服务端 {@link AuthContextHolder}，模型侧无任何注入通道）。
     */
    public static ToolCallContext currentContext() {
        AuthContext auth = AuthContextHolder.get();
        if (auth == null) {
            return null;
        }
        return new ToolCallContext("NA", auth.userId(), auth.tenantId(),
                auth.isAdmin() ? "ADMIN" : "USER", null, "NA", Instant.now());
    }

    // ==== 支撑 ====

    /** 租户硬边界：账上任一行租户与服务端身份不一致即整链拒绝（同型先例＝工单详情面）。 */
    private static void enforceTenantBoundary(List<MainlineStepPO> rows, ToolCallContext ctx) {
        if (ctx == null || rows.isEmpty()) {
            return;
        }
        String callerTenant = trimToNull(ctx.tenantId());
        if (callerTenant == null) {
            return;
        }
        for (MainlineStepPO row : rows) {
            String rowTenant = trimToNull(row.getTenantId());
            // 哨兵行（身份缺失时主链写的 UNATTRIBUTED）对任何已认证租户都视为不可归属，
            // 按越权处置比按"公开账"处置更安全——它意味着写侧当时就没有身份轴。
            boolean sameTenant = callerTenant.equals(rowTenant);
            if (!sameTenant) {
                throw new RetrievalException(ResultCode.PARAM_INVALID, "无权访问该资源",
                        "AUTH_FORBIDDEN");
            }
        }
    }

    private static boolean matchesSession(List<MainlineStepPO> rows, String claimedSession) {
        for (MainlineStepPO row : rows) {
            if (claimedSession.equals(trimToNull(row.getSessionId()))) {
                return true;
            }
        }
        return false;
    }

    private static int resolveLimit(Integer limit) {
        if (limit == null || limit < 1) {
            return MAX_STEPS;
        }
        return Math.min(limit, MAX_STEPS);
    }

    private static MainlineStepView toView(MainlineStepPO row) {
        return new MainlineStepView(
                row.getStepSeq() == null ? 0 : row.getStepSeq(),
                blankToEmpty(row.getNodeCode()),
                blankToEmpty(row.getPhaseCode()),
                blankToEmpty(row.getStageCode()),
                blankToEmpty(row.getVerdictCode()),
                blankToEmpty(row.getFailureCode()),
                row.getInputChars() == null ? 0 : row.getInputChars(),
                elapsedMillis(row.getStartedAt(), row.getFinishedAt()));
    }

    private static long elapsedMillis(LocalDateTime startedAt, LocalDateTime finishedAt) {
        if (startedAt == null || finishedAt == null) {
            return MainlineStepView.ELAPSED_UNKNOWN;
        }
        return Duration.between(startedAt, finishedAt).toMillis();
    }

    private static String trimToNull(String v) {
        if (v == null) {
            return null;
        }
        String t = v.trim();
        return t.isEmpty() ? null : t;
    }

    private static String blankToEmpty(String v) {
        return v == null ? "" : v;
    }
}
