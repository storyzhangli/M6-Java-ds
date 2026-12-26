package com.zl.d73.tool.approval;

import com.zl.d73.access.AccessGuard;
import com.zl.d73.access.AuthContext;
import com.zl.d73.common.Result;
import com.zl.d73.common.ResultCode;

import com.zl.d73.knowledge.retrieval.RetrievalException;
import com.zl.d73.logging.TraceIdFilter;
import com.zl.d73.tool.approval.TicketApprovalResult;
import com.zl.d73.tool.approval.TicketApprovalService;
import com.zl.d73.tool.draft.TicketApprovalIdempotencyPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 工单草稿人工审核 API（任务书 §6，A10；I1「审批只存在于人类通道」的唯一入口）。
 *
 * <p><b>同构与偏离（均申报）</b>：端点结构、{@code ObjectProvider} 注入与
 * 「requireAdmin 先于一切业务读」复刻 F18 {@code KnowledgeDocumentLifecycleController}；
 * 两处<b>有意不照搬</b>：</p>
 * <ol>
 * <li>M3（任务书原文）：前代 {@code auditIfPresent} 静默跳过 → 本通道审计缺件/写失败
 *     = {@code APPROVAL_AUDIT_UNAVAILABLE(5003)} fail-closed——需求③要审计记录，
 *     静默跳过等于审计丢失不可见；</li>
 * <li>M-A（P0 复扫新发现，用户已确认知悉）：前代 {@code requireAdmin} 在
 *     {@code AccessGuard} Bean 缺失（access 关闭态）时<b>放行</b>（开发态语义）。
 *     审批通道禁止照搬：guard 缺席=不存在任何「经认证的用户」，放行即等于允许
 *     匿名 HTTP 调用者批准——直接违需求①「模型/无人身份不能自行批准」。
 *     故本控制器 guard==null → 4031 拒绝。</li>
 * </ol>
 *
 * <p>返回态：全仓统一「HTTP 恒 200 + Result.code」契约（用户拍板：§6.3 表
 * 403/409/404/500 语义落 {@link ResultCode} 审批号段，四码不互洗）。</p>
 */
@RestController
@RequestMapping("/api/v1/ticket-drafts")
public class TicketApprovalController {

    private static final Logger LOG = LoggerFactory.getLogger(TicketApprovalController.class);

    /** 审批体唯一合法键集（§6.2：其他任意键全部拒绝）。 */
    private static final List<String> ALLOWED_KEYS = List.of("decision", "comment");

    /** 自报身份键（命中即 4031——I2 显式拒绝面，与「未知键 4003」分级）。 */
    private static final List<String> SELF_REPORTED_IDENTITY_KEYS =
            List.of("approverUserId", "approver", "role", "tenantId", "actor", "userId");

    private final TicketApprovalService approvalService;
    private final ObjectProvider<AccessGuard> accessGuardProvider;

    public TicketApprovalController(TicketApprovalService approvalService,
                                    ObjectProvider<AccessGuard> accessGuardProvider) {
        this.approvalService = approvalService;
        this.accessGuardProvider = accessGuardProvider;
    }

    /** 裁决入口（§6.3 九行表的写入面；模型侧无任何等价通道——T1 P-3 反证对象）。 */
    @PostMapping("/{draftId}/approval")
    public Result<Map<String, Object>> approve(@PathVariable String draftId,
                                               @RequestBody Map<String, Object> body) {
        String traceId = approvalTraceId();
        String requestId = newTrace();
        // ① 鉴权先于一切业务读（含 path 形态校验——无权者连「形态是否合法」都探不到）
        AuthContext actor = requireAdminOrFail();
        if (actor == null) {
            return Result.fail(ResultCode.APPROVAL_FORBIDDEN.getCode(),
                    ResultCode.APPROVAL_FORBIDDEN.getMsg());
        }
        // ② path 形态
        if (!TicketApprovalIdempotencyPolicy.isValidDraftId(draftId)) {
            return Result.fail(ResultCode.APPROVAL_ARGS_INVALID.getCode(),
                    "draftId 形态非法（要求 DR- + 32 位小写 hex）");
        }
        // ③ body 白名单
        Result<Map<String, Object>> whitelistFailure = validateBodyKeys(body);
        if (whitelistFailure != null) {
            return whitelistFailure;
        }
        Object decision = body.get("decision");
        Object comment = body.get("comment");
        if (decision == null || !(decision instanceof String)) {
            return Result.fail(ResultCode.APPROVAL_ARGS_INVALID.getCode(),
                    "decision 必填且必须是字符串（APPROVED|REJECTED）");
        }
        if (comment != null && !(comment instanceof String)) {
            return Result.fail(ResultCode.APPROVAL_ARGS_INVALID.getCode(),
                    "comment 若提供必须是字符串");
        }
        TicketApprovalResult outcome = approvalService.approve(
                actor.tenantId(), actor.userId(), draftId, (String) decision,
                (String) comment, traceId, requestId);
        return toResult(outcome);
    }

    /** 当前态视图：stored + view + deadline + 生效审批（§5.3 三字段齐，禁只返视图态）。 */
    @GetMapping("/{draftId}/approval")
    public Result<Map<String, Object>> view(@PathVariable String draftId) {
        String traceId = approvalTraceId();
        String requestId = newTrace();
        AuthContext actor = requireAdminOrFail();
        if (actor == null) {
            return Result.fail(ResultCode.APPROVAL_FORBIDDEN.getCode(),
                    ResultCode.APPROVAL_FORBIDDEN.getMsg());
        }
        if (!TicketApprovalIdempotencyPolicy.isValidDraftId(draftId)) {
            return Result.fail(ResultCode.APPROVAL_ARGS_INVALID.getCode(),
                    "draftId 形态非法（要求 DR- + 32 位小写 hex）");
        }
        return toResult(approvalService.view(actor.tenantId(), draftId, traceId, requestId));
    }

    /** 审批链全量（只追加审计视图；跨租户与不存在同型 4042）。 */
    @GetMapping("/{draftId}/audit-trail")
    public Result<List<Map<String, Object>>> trail(@PathVariable String draftId) {
        String traceId = approvalTraceId();
        AuthContext actor = requireAdminOrFail();
        if (actor == null) {
            return Result.fail(ResultCode.APPROVAL_FORBIDDEN.getCode(),
                    ResultCode.APPROVAL_FORBIDDEN.getMsg());
        }
        if (!TicketApprovalIdempotencyPolicy.isValidDraftId(draftId)) {
            return Result.fail(ResultCode.APPROVAL_ARGS_INVALID.getCode(),
                    "draftId 形态非法（要求 DR- + 32 位小写 hex）");
        }
        TicketApprovalResult visibility = approvalService.view(
                actor.tenantId(), draftId, traceId, traceId);
        if (visibility.code() != ResultCode.SUCCESS) {
            return Result.fail(visibility.code().getCode(), visibility.code().getMsg());
        }
        return Result.success(approvalService.auditTrail(actor.tenantId(), draftId));
    }

    /**
     * fail-closed 鉴权（M-A 偏离点）：guard 缺席=无认证体系=一律拒绝，
     * 区别于前代模板的「开发放行」。
     */
    private AuthContext requireAdminOrFail() {
        AccessGuard guard = accessGuardProvider.getIfAvailable();
        if (guard == null) {
            LOG.warn("ticket-approval AccessGuard 未装配（app.access.enabled=false）——"
                    + "审批通道 fail-closed 拒绝（M-A：不照搬前代开发放行语义）");
            return null;
        }
        try {
            return guard.requireAdmin();
        } catch (RetrievalException e) {
            return null;
        }
    }

    private static Result<Map<String, Object>> validateBodyKeys(Map<String, Object> body) {
        if (body == null) {
            return Result.fail(ResultCode.APPROVAL_ARGS_INVALID.getCode(),
                    "审批请求体必须是含 decision 的 JSON 对象");
        }
        for (String key : body.keySet()) {
            if (SELF_REPORTED_IDENTITY_KEYS.contains(key)) {
                // 自报身份零参与（I2）：不是「忽略」而是显式拒绝——让攻击面在日志可见
                return Result.fail(ResultCode.APPROVAL_FORBIDDEN.getCode(),
                        "请求体禁止携带身份字段: " + key + "（审批人只来自服务端凭据）");
            }
            if (!ALLOWED_KEYS.contains(key)) {
                return Result.fail(ResultCode.APPROVAL_ARGS_INVALID.getCode(),
                        "审批请求体含未允许字段: " + key);
            }
        }
        return null;
    }

    /** 终判 → 统一 Result（响应体带三态字段，§5.3/§6.3 的对外可核对面）。 */
    private static Result<Map<String, Object>> toResult(TicketApprovalResult outcome) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("draftId", outcome.draftId());
        data.put("approvalId", outcome.approvalId());
        data.put("storedStatus", outcome.storedStatus());
        data.put("viewStatus", outcome.viewStatus());
        data.put("deadline", outcome.deadlineIso());
        data.put("effective", outcome.effective());
        data.put("traceId", outcome.traceId());
        data.put("requestId", outcome.requestId());
        ResultCode code = outcome.code();
        // 201 重放位走构造器直填（Result.success 硬编码 200；不改公共 Result 件）
        return new Result<>(code.getCode(), code.getMsg(), data);
    }

    /**
     * 审批轨关联号取号（R1／P1-1，DEC-R1-03）。
     *
     * <p>基线三端点各自 {@code newTrace()} 自 mint，使审批单 {@code two_ticket_approval.trace_id}
     * 与被审批流程的 trace 天然断轴——「这条审批属于哪条链」只能靠 draftId 反查。
     * 本口取入站可信 TraceId（{@code TraceIdFilter} 已过形制闸），取不到才自 mint：
     * 调用方若在同一 HTTP 轴上带 {@code X-Request-Id} 贯穿「首问→审批→恢复」，
     * 三轨即同桶（TP 跨请求族逐臂断言）。{@code requestId} 仍独立自 mint——
     * 它标「本次审批请求」，与 traceId（本次用户请求）互不替代。</p>
     */
    private static String approvalTraceId() {
        String inbound = TraceIdFilter.currentTraceId();
        return inbound == null || inbound.isBlank() ? newTrace() : inbound;
    }

    private static String newTrace() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
