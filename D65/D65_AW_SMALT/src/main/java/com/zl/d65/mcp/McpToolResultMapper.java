package com.zl.d65.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.spec.McpSchema;
import com.zl.d65.tool.ToolExecutionResult;
import com.zl.d65.tool.ToolReasonCode;
import com.zl.d65.tool.ToolStatus;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * R01｜代次归属：本代新增主源码件（I8 注记制；任务书 §6.2 件2，D-02 甲 ≤4 件之一）。
 * 判据来源：§4 裁决三（12 码映射，零新语义）/ §6.3（唯一合规出口）/ §15-5（EMPTY 与
 * DENIED_SCOPE 同形，结构 diff 为空仅 reasonCode/status/message 值差）。
 * 关联实物锚：ToolInvokeService.java:655-661（码→态映射表，本件逐字复用不另立）、
 * ToolInvokeController.java:56-68（HTTP 面 OK/EMPTY 分流形态，MCP 面与之同语义）。
 *
 * <p>{@link ToolExecutionResult} → MCP {@link McpSchema.CallToolResult} 的<b>纯函数</b>映射。
 * 本件零权限判断、零业务分支、零第四方依赖——判定权威全部留在
 * {@code ToolInvokeService} 的 G0–G4（「委托不换脑」，§16-1）。</p>
 *
 * <p>content 文本 = 固定 6 键 JSON（键集与顺序恒定：toolName/status/reasonCode/message/
 * items/totalCount）。isError 仅 {@code OK}/{@code EMPTY} 为 false；拒绝与异常恒 true，
 * message 取稳定词（零堆栈、零绝对路径，继承 D56 {@code illegal-args.jsonl} 三臂纪律）。
 * EMPTY 与 DENIED_* 的 content 结构逐字同形（items 恒空数组、totalCount 恒 0），
 * 差异只在值轴；isError 的 false/true 差为协议层字段，理由已在契约件写明：
 * 前者是「合法空集」，后者是「治理面拒绝」。</p>
 */
public final class McpToolResultMapper {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 工具名缺省位（toolName 为 null/空时的稳定占位，不泄露内部对象状态）。 */
    static final String UNKNOWN_TOOL = "unknown";

    private McpToolResultMapper() {
    }

    /**
     * 唯一映射入口。输入为委托链产出，本件不再调用任何服务。
     *
     * @param r 委托结果（非 null；null 视为上游契约破坏，出 ERROR 形而不抛）
     * @return MCP 工具调用结果（content 单件 TextContent，isError 按裁决三）
     */
    public static McpSchema.CallToolResult toCallToolResult(ToolExecutionResult r) {
        boolean success = r != null
                && (r.status() == ToolStatus.OK || r.status() == ToolStatus.EMPTY);
        final LinkedHashMap<String, Object> body = new LinkedHashMap<>();
        body.put("toolName", r == null || r.toolName() == null || r.toolName().isBlank()
                ? UNKNOWN_TOOL : r.toolName());
        body.put("status", r == null ? ToolStatus.ERROR.name() : name(r.status()));
        body.put("reasonCode", r == null ? ToolReasonCode.TOOL_UPSTREAM_ERROR.code()
                : codeOf(r));
        body.put("message", stableMessage(r));
        body.put("items", r == null || r.items() == null ? List.of() : r.items());
        body.put("totalCount", r == null ? 0 : r.totalCount());
        String json = write(body);
        // run10 实测修正：CallToolResult(List,Boolean) 第二分量是 **isError**
        // （record 组件名 javap 实证），非 success——传反致 OK 臂 isError=true。
        // isError 语义=「工具执行在协议层失败」，故取 success 的反值。
        return new McpSchema.CallToolResult(List.of(new McpSchema.TextContent(json)),
                Boolean.valueOf(!success));
    }

    /** reasonCode 取值：与 ToolExecutionResult 逐字同源，禁在本件重新推导。 */
    private static String codeOf(ToolExecutionResult r) {
        return r.reasonCode() == null ? "" : r.reasonCode().code();
    }

    /**
     * 稳定词表（按 status 单轴取值；同一 status 恒同一词，跨码不混用不细分）。
     * 词集封闭——新增 status 语义必须先扩枚举（I3 禁第 13 码），本表随之扩行。
     */
    static String stableMessage(ToolExecutionResult r) {
        if (r == null) {
            return "mcp_mapping_result_absent";
        }
        ToolStatus s = r.status() == null ? ToolStatus.ERROR : r.status();
        return switch (s) {
            case OK -> "ok";
            case EMPTY -> "ok_empty";
            case ARGS_INVALID -> "args_invalid";
            case DENIED -> "denied";
            case UNSUPPORTED -> "data_unavailable";
            case TIMEOUT -> "timeout";
            case ERROR -> "upstream_error";
        };
    }

    private static String write(Map<String, Object> m) {
        try {
            return MAPPER.writeValueAsString(m);
        } catch (Exception e) {
            // 序列化自身失败：仍必须返回可解析 JSON（禁把异常文本外带）。
            return "{\"toolName\":\"" + UNKNOWN_TOOL + "\",\"status\":\"ERROR\","
                    + "\"reasonCode\":\"TOOL_UPSTREAM_ERROR\",\"message\":\"mapping_failed\","
                    + "\"items\":[],\"totalCount\":0}";
        }
    }

    private static String name(Enum<?> value) {
        return value == null ? "" : value.name();
    }
}
