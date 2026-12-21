package com.zl.d68.tool.adapter;

import com.zl.d68.access.AuthContext;
import com.zl.d68.access.AuthContextHolder;
import com.zl.d68.common.ResultCode;
import com.zl.d68.knowledge.retrieval.RetrievalException;
import com.zl.d68.tool.ToolCallContext;
import com.zl.d68.tool.ToolInvokeService;
import com.zl.d68.tool.config.ToolProperties;
import com.zl.d68.tool.draft.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/**
 * 第 7 枚工具 {@code create_ticket_draft}：只产「待审批工单草稿」的受限写端口
 * （任务书 §7.1 N8、§5 目标、§6.2 键构成、§6.4 边界）。
 *
 * <p><b>本类为什么存在（§1.2 真实缺口）</b>：{@code query_ticket} 只出会话派生候选
 * （{@code candidateOnly} 恒 true，非正式工单），候选随会话结束即失。本工具把一次已澄清的
 * 故障事实固化成<b>可寻址、可审批</b>的一行草稿，同时<b>不</b>触碰任何工单主数据——
 * 主数据在本仓不存在（F05/F06），因此"建草稿"是本代唯一合法的写语义落点。</p>
 *
 * <p><b>四条不变式的物理落点（不是注释承诺）</b>：</p>
 * <ul>
 * <li><b>I1 只 INSERT 一张新表</b>：写面唯一入口是
 * {@link TicketDraftRepository#insertReturningExisting}，本类零 SQL、零其它仓储引用；</li>
 * <li><b>I2 身份只来自服务端</b>：{@code tenantId/actorUserId} 只取
 * {@link ToolCallContext}（或单参兼容面的 {@link AuthContextHolder} 快照），
 * 请求体里的同名字段连读取都不做——掺入自报身份即等于攻击者可自选幂等键分区；</li>
 * <li><b>I3 键不可变</b>：键由 {@link TicketDraftIdempotencyPolicy} 现算，
 * 本类不接受外部传入的 {@code idempotencyKey/draftId}（{@code N7} 还会二次校验
 * {@code draftId == draftIdOf(key)}）；</li>
 * <li><b>I4 状态单调</b>：{@code status} 恒取 {@link TicketDraftStatus#PENDING_APPROVAL}，
 * 本类无任何"审批/取消/关闭"方法——那样会把"待审批"变成可流转的业务对象（任务书
 * §13-13 明令本轮不提供）。</li>
 * </ul>
 *
 * <p><b>幂等命中不是失败</b>（§6.3、§13-2）：同键第二次调用返回同一 {@code draftId} 且
 * {@code reused=true}，状态仍是 {@code OK}。把它写成 {@code DENIED}/{@code ARGS_INVALID}
 * 会让"重复提交"在审计上伪装成"越权"，是四态互洗的形态之一。</p>
 *
 * <p><b>视图白名单</b>：{@link DraftView} 只暴露 draftId/状态/是否复用/桶/业务键，
 * <b>不含</b> {@code symptomSummary} 正文（KP6 同源：台账与返回面禁正文）。
 * 需要正文的场景属审批面能力，本轮不提供。</p>
 */
public class CreateTicketDraftToolAdapter {

    private static final Logger LOG = LoggerFactory.getLogger(CreateTicketDraftToolAdapter.class);

    public static final String TOOL_NAME = "create_ticket_draft";

    private final TicketDraftRepository repository;
    private final ToolProperties properties;

    public CreateTicketDraftToolAdapter(TicketDraftRepository repository, ToolProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    /**
     * 主面（经 {@code ToolInvokeService} 调用，args 已过 G1）。
     *
     * @param ctx 服务端上下文；{@code null} 时回落 ThreadLocal，两者皆空即拒（I2）
     * @return 单元素视图列表（{@code maxResultItems=1}，禁返回多行——多行即幂等失效）
     */
    public List<DraftView> createDraft(Map<String, Object> args, ToolCallContext ctx) {
        ToolCallContext resolved = ctx != null ? ctx : currentContext();
        String tenantId = resolved == null ? null : resolved.tenantId();
        String actorUserId = resolved == null ? null : resolved.actorUserId();

        String deviceIdentifier = text(args, "deviceIdentifier");
        String faultCode = text(args, "faultCode");
        String symptomSummary = text(args, "symptomSummary");
        String sourceRef = text(args, "sourceCandidateRef");
        Instant faultOccurredAt = instant(args.get("faultOccurredAt"));

        long windowMillis = properties == null
                ? TicketDraftIdempotencyPolicy.WINDOW_MILLIS_DEFAULT
                : properties.getTicketDraftWindowMillis();

        TicketDraftDecision decision = TicketDraftIdempotencyPolicy.evaluate(
                tenantId, actorUserId, deviceIdentifier, faultCode, faultOccurredAt, windowMillis);
        if (!decision.admitted()) {
            // 建键前置拒绝：不落库、不编造标识（§6.4-3/§6.4-4）。异常通道交 service 映射，
            // 本类零权限码、零状态码（H5 判定权威单点）：
            //   IDENTITY → RetrievalException(AUTH_*) → TOOL_DENIED_CONTEXT
            //   ARGS/WINDOW → IllegalArgumentException → TOOL_ARGS_INVALID（经 G1 兜不住的路径）
            LOG.warn("ticket-draft 建键拒绝 gate={} draftId={} windowMillis={}（正文与身份明细不入日志）",
                    decision.gate(), decision.draftId(), windowMillis);
            throw contextOrArgsReject(decision);
        }

        TwoTicketDraftPO row = new TwoTicketDraftPO();
        row.setDraftId(decision.draftId());
        row.setIdempotencyKey(decision.draftId());
        row.setTenantId(tenantId);
        row.setActorUserId(actorUserId);
        row.setDeviceIdentifier(deviceIdentifier);
        row.setFaultCode(faultCode);
        row.setFaultWindowBucket(TicketDraftIdempotencyPolicy.bucketOf(faultOccurredAt, windowMillis));
        row.setStatus(TwoTicketDraftPO.statusColumnValue());
        row.setSymptomSummary(symptomSummary);
        row.setSourceRef(blankToNull(sourceRef));
        row.setFaultOccurredAt(LocalDateTime.ofInstant(faultOccurredAt, ZoneOffset.UTC));

        TicketDraftDecision written = repository.insertReturningExisting(row);
        // reused 位是 §9.3 分支证明的一路证据源（另一路是 N7 的 duplicateCaught 计数）
        LOG.info("ticket-draft 端口完成 draftId={} reused={} gate={} status={} 桶={}（正文不入日志）",
                written.draftId(), written.reused(), written.gate(), row.getStatus(),
                row.getFaultWindowBucket());
        return List.of(new DraftView(written.draftId(), row.getStatus(), written.reused(),
                row.getFaultWindowBucket(), deviceIdentifier, faultCode, sourceRef));
    }

    /**
     * 台账寻址面（§5.2 I5 / §7.2 M4c）：草稿视图自带标识，
     * 由 {@code ToolInvokeService#targetRef(Map, List, ToolDefinitionSpec)} 摘要后写入
     * {@code target_ref} 列。被拒路径没有视图，因此没有标识可记（禁编造）。
     */
    public record DraftView(
            String draftId,
            String status,
            boolean reused,
            long faultWindowBucket,
            String deviceIdentifier,
            String faultCode,
            String sourceRef
    ) implements ToolInvokeService.LedgerTarget {

        @Override
        public String ledgerTargetRef() {
            return draftId;
        }
    }

    // ==================== @Tool 说明面（与 catalog v7 / schema 三方逐字，T6 锁定） ====================

    /**
     * 模型面声明（平铺入参，无 ctx 形参——身份由 {@code AuthContextHolder} 现取）。
     *
     * <p>description 三处口径纪律：本串与 {@code tool-catalog.json} 的 {@code description}
     * 及 {@code create_ticket_draft.schema.json} 顶层 {@code description} 逐字相同
     * （{@code ToolCatalog:136} 在装载期强校验后两者，第三处由 T6 断言）。</p>
     */
    @Tool(name = TOOL_NAME,
            description = "创建待审批工单草稿（受限写面：仅新增草稿行，不改既有工单或设备数据，不产生正式工单）。"
                    + "同一租户、用户、设备、故障码在同一故障窗口内重复调用返回同一 draftId（DR- 前缀），"
                    + "重复不是失败；正文与来源候选不参与幂等判定。何时用：故障事实已澄清、需留可审批草稿。"
                    + "何时不该用：审批、关闭或查工单进度。")
    public List<DraftView> createTicketDraftTool(
            @ToolParam(description = "设备标识。安全字符集 [A-Za-z0-9_.:-]，最长 128，必填。") String deviceIdentifier,
            @ToolParam(description = "故障码。大写字母数字与 . _ -，最长 64，必填。") String faultCode,
            @ToolParam(description = "故障发生业务时点，ISO-8601（如 2026-12-04T09:30:00 或带 Z/偏移）。"
                    + "必填：缺失时不取服务器当前时间补位。") String faultOccurredAt,
            @ToolParam(description = "草稿正文（症状摘要），最长 512，必填。不参与幂等键。") String symptomSummary,
            @ToolParam(required = false, description = "来源候选标识（query_ticket 返回的 CAND- 引用），可选。") String sourceCandidateRef) {
        return createDraft(Map.of(
                "deviceIdentifier", nullToEmpty(deviceIdentifier),
                "faultCode", nullToEmpty(faultCode),
                "faultOccurredAt", nullToEmpty(faultOccurredAt),
                "symptomSummary", nullToEmpty(symptomSummary),
                "sourceCandidateRef", nullToEmpty(sourceCandidateRef)), null);
    }

    // ==================== 内部件 ====================

    /** 单参兼容面上下文（与 {@code SessionDerivedTicketAdapter.currentContext} 同型）。 */
    public static ToolCallContext currentContext() {
        AuthContext auth = AuthContextHolder.get();
        if (auth == null) {
            return null;
        }
        return new ToolCallContext("NA", auth.userId(), auth.tenantId(),
                auth.isAdmin() ? "ADMIN" : "USER", null, "NA", Instant.now());
    }

    /**
     * 拒绝通道选择（判定权威仍在 service，本方法只负责"用哪条既有异常"表达）。
     *
     * <p>{@code IDENTITY} 必须走 {@code AUTH_} 前缀的 {@link RetrievalException}：
     * service 的 ExecutionException 分支对 {@code AUTH_*} 前缀复用 G3 同一码表
     * （{@code ToolInvokeService:267-275}），从而落 {@code TOOL_DENIED_CONTEXT}，
     * 零新码、零 service 改动；其余闸走 {@link IllegalArgumentException}
     * （参数/配置面语义）。</p>
     */
    private static RuntimeException contextOrArgsReject(TicketDraftDecision decision) {
        if (TicketDraftIdempotencyPolicy.GATE_IDENTITY.equals(decision.gate())) {
            return new RetrievalException(ResultCode.PARAM_INVALID, "缺少调用身份上下文",
                    "AUTH_CONTEXT_MISSING");
        }
        return new IllegalArgumentException("工单草稿建键被拒（gate=" + decision.gate() + "）："
                + decision.denyMessage());
    }

    private static String text(Map<String, Object> args, String key) {
        Object v = args == null ? null : args.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    /**
     * 业务时点解析（口径与 {@link TicketDraftIdempotencyPolicy}#parseInstantOrNull 同源，
     * G1 的 {@code format=date-time} 已挡掉日历非法值，此处为二次防御）。
     */
    private static Instant instant(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Instant instant) {
            return instant;
        }
        if (raw instanceof LocalDateTime local) {
            return local.toInstant(ZoneOffset.UTC);
        }
        return TicketDraftIdempotencyPolicy.parseInstantOrNull(String.valueOf(raw));
    }

    /** 状态列合法值单一源转发（禁在本类拼字面量）。 */
    public static String statusValue() {
        return TicketDraftStatus.PENDING_APPROVAL.name();
    }
}
