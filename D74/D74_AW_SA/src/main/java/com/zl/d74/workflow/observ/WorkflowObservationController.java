package com.zl.d74.workflow.observ;

import com.zl.d74.common.Result;
import com.zl.d74.common.ResultCode;
import com.zl.d74.knowledge.retrieval.RetrievalException;
import com.zl.d74.workflow.observ.WorkflowObservationQueryService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 流程实例观测 API（R1 新增，<b>只读</b>，DEC-R1-09）。
 *
 * <p><b>为什么必须是一个真 HTTP 端点而不是纯 service</b>：任务书 P0-2 要求"从实际 HTTP
 * 日志出口验证脱敏"，P0-3 要求"伪造请求体身份无效"。这两条只有在请求真的过
 * {@code TraceIdFilter} ＋ {@code AuthContextFilter} ＋ 访问日志过滤器这条链时才成立；
 * 纯单测直接调 service 会得到"看起来通过、链上其实没跑"的假绿。故本控制器是验收面的一部分，
 * 不是装饰。</p>
 *
 * <p><b>只读纪律</b>：本类无任何写侧映射（无 {@code @PostMapping}/{@code @PutMapping}/
 * {@code @DeleteMapping}），且 {@code R1-只读面闸} 由测试反射断言——观测通道一旦长出写侧，
 * 就等于给流程执行开了第二条入口，绕开主链的全部安全闸。</p>
 *
 * <p><b>身份只来自服务端</b>：查询参数与请求体里出现身份字段名（租户、用户、审批人、角色）
 * 一律显式拒绝（{@code OBS_IDENTITY_FORBIDDEN}），不是"忽略"——忽略会让攻击面在日志里隐身，
 * 与 {@code TicketApprovalController} 的 I2 同一取向。租户边界取自
 * {@code AuthContext}，见 {@link WorkflowObservationQueryService}。</p>
 *
 * <p><b>返回态</b>：沿用全仓"HTTP 恒 200 ＋ Result.code"契约；越权与不存在合成同一提示，
 * 不泄露他租户资源存在性。</p>
 *
 * @author 项目迭代（R1：可观测性真实运行接入与安全整改）
 */
@RestController
@RequestMapping("/api/v1/workflow-runs")
public class WorkflowObservationController {

    private static final Logger LOG = LoggerFactory.getLogger(WorkflowObservationController.class);

    /** 身份字段名黑名单（出现在查询参数即拒；与审批通道 SELF_REPORTED_IDENTITY_KEYS 同族）。 */
    public static final List<String> SELF_REPORTED_IDENTITY_KEYS =
            List.of("tenantId", "tenant", "userId", "actor", "actorUserId", "approverUserId", "role",
                    "owner");

    /** 拒绝态机读码（测试与交付物按此断言，禁改文案匹配）。 */
    public static final String CODE_IDENTITY_FORBIDDEN = "OBS_IDENTITY_FORBIDDEN";

    private final WorkflowObservationQueryService queryService;

    public WorkflowObservationController(WorkflowObservationQueryService queryService) {
        this.queryService = queryService;
    }

    /**
     * 按 run 读取九轨观测记录（唯一端点，只读）。
     *
     * @param runId  运行标识（路径参数）
     * @param chainId 链标识（可选；缺省时恢复轨记为不可达并给原因）
     */
    @GetMapping("/{runId}/observation")
    public Result<Map<String, Object>> observe(@PathVariable String runId,
                                               @RequestParam(required = false) String chainId,
                                               HttpServletRequest request) {
        String forged = firstIdentityKey(request);
        if (forged != null) {
            LOG.warn("观测查询携带自报身份参数，拒绝：键名={}（身份只来自服务端凭据）", forged);
            return Result.fail(ResultCode.PARAM_INVALID.getCode(),
                    "观测查询禁止携带身份参数: " + forged + "（" + CODE_IDENTITY_FORBIDDEN + "）");
        }
        try {
            return Result.success(queryService.observeRun(runId, chainId).toPayload());
        } catch (RetrievalException e) {
            // 统一拒绝通道：HTTP 200 + 业务码，禁把内部细分码洗成不同的对外码
            LOG.warn("观测查询被拒：code={}，细分码={}", e.getResultCode().getCode(), e.getErrorCode());
            return Result.fail(e.getResultCode().getCode(), e.getMessage() + "（" + e.getErrorCode() + "）");
        }
    }

    /** 首个命中的自报身份参数名（大小写不敏感；无则返回 {@code null}）。 */
    private static String firstIdentityKey(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        for (String name : request.getParameterMap().keySet()) {
            for (String forbidden : SELF_REPORTED_IDENTITY_KEYS) {
                if (forbidden.equalsIgnoreCase(name)) {
                    return name;
                }
            }
        }
        return null;
    }
}
