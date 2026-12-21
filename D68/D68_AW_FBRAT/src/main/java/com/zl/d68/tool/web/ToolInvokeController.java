package com.zl.d68.tool.web;

import com.zl.d68.common.Result;
import com.zl.d68.tool.ToolExecutionResult;
import com.zl.d68.tool.ToolInvocationRequest;
import com.zl.d68.tool.ToolInvokeService;
import com.zl.d68.tool.ToolReasonCode;
import com.zl.d68.tool.config.ToolBudgetDecision;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具调用唯一 HTTP 面（只读语义，POST 仅因请求体传参；无写路径，H3）。
 *
 * <p>响应纪律（KP4 同型）：所有拒绝恒 4001 + "机器码: 中文描述"（对齐 Result.fail 与
 * Rerank 断言范式），无资源存在性信息；items 拒绝态恒空（G-4 零数据出栈）。
 * 身份缺失=ThreadLocal 空→TOOL_DENIED_CONTEXT（access.enabled=false 部署下
 * 全部调用被拒，属 fail-closed 预期而非缺陷）。</p>
 */
@RestController
@RequestMapping("/api/v1/tools")
@ConditionalOnBean(ToolInvokeService.class)
public class ToolInvokeController {

    private final ToolInvokeService invokeService;

    public ToolInvokeController(ToolInvokeService invokeService) {
        this.invokeService = invokeService;
    }

    @PostMapping("/invoke")
    public Result<Map<String, Object>> invoke(@RequestBody ToolInvocationRequest request) {
        ToolExecutionResult result = invokeService.invoke(request);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("toolName", result.toolName());
        data.put("status", result.status().name());
        data.put("reasonCode", result.reasonCode().code());
        data.put("items", result.items());
        data.put("totalCount", result.totalCount());
        data.put("elapsedMillis", result.elapsedMillis());
        data.put("timeoutMillis", result.timeoutMillis());
        // F23：响应体透传 traceId（D-08 三处一致成立的前提；骨架 controller 原缺该字段）
        data.put("traceId", result.auditEntry() == null ? null : result.auditEntry().traceId());
        // §7.2-①/④：预算三字段进响应体（禁进台账），键数 8→11，既有 8 键名与顺序逐字不变。
        // 命中哪道闸只进拒绝文案——禁自造第 12 键破 ①B-2（服务层可直接断言 record 组件）。
        ToolBudgetDecision budget = result.budgetOrNotEvaluated();
        data.put("budgetUsed", budget.budgetUsed());
        data.put("budgetLimit", budget.budgetLimit());
        data.put("perTurn", budget.perTurn());
        if (result.status() == com.zl.d68.tool.ToolStatus.OK
                || result.status() == com.zl.d68.tool.ToolStatus.EMPTY) {
            return Result.success(data);
        }
        // 拒绝/异常态：机器码前缀 + 枚举中文描述，无细节（探针面最小化）
        if (budget.admitted()) {
            return Result.fail(4001, result.reasonCode().code() + ": "
                    + ToolReasonCode.valueOf(result.reasonCode().name()).description());
        }
        // 预算闸拒绝：码表仍是 TOOL_TIMEOUT（禁新码），仅把"命中哪道闸"补进同一格式
        return Result.fail(4001, result.reasonCode().code() + ": "
                + ToolReasonCode.valueOf(result.reasonCode().name()).description()
                + "（" + budget.denyMessage() + "）");
    }
}
