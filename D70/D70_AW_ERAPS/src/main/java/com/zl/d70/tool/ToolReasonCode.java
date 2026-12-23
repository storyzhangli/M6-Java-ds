package com.zl.d70.tool;

/**
 * 工具面机器可读原因码（12 码冻结，对齐 E2eReasonCode 形状：code()=name()）。
 *
 * <p>收口 O-06：拒绝响应必须携带本枚举 code()，禁只给中文。</p>
 */
public enum ToolReasonCode {

    TOOL_OK("执行成功且有命中"),
    TOOL_EMPTY("数据源可达但零命中"),
    TOOL_ARGS_INVALID("参数越界、格式非法或 oneOf 不满足"),
    TOOL_ARGS_UNKNOWN_FIELD("白名单外字段（schema additionalProperties=false）"),
    TOOL_UNKNOWN("未注册工具名"),
    TOOL_DENIED_CONTEXT("服务端可信身份缺失（AUTH_CONTEXT_MISSING 映射）"),
    TOOL_DENIED_SCOPE("越权：跨租户或设备轴不命中（与不存在同型，KP4）"),
    TOOL_DENIED_ROLE("角色不足（requireAdmin 拒绝）"),
    TOOL_SIDE_EFFECT_FORBIDDEN("写语义请求（R3/DB_WRITE/写动词名，KP7）"),
    TOOL_DATA_UNAVAILABLE("该数据面在本仓不存在（KP3，禁返推测值）"),
    TOOL_TIMEOUT("超过超时预算，不重试（KP8）"),
    TOOL_UPSTREAM_ERROR("适配器异常（T-P10，禁降级）");

    private final String description;

    ToolReasonCode(String description) {
        this.description = description;
    }

    /** 机器码即枚举名（台账/响应/测试断言共用单一来源）。 */
    public String code() {
        return name();
    }

    public String description() {
        return description;
    }
}
