package com.zl.d65.tool;

import com.zl.d65.tool.ToolReasonCode;

/**
 * 工具执行状态（传输形态层；机器细分见 {@link ToolReasonCode}，KP5 三分码不可混用）。
 */
public enum ToolStatus {

    /** 成功且有命中。 */
    OK,

    /** 数据源可达、零命中（≠失败，≠无权限）。 */
    EMPTY,

    /** 参数门拒绝（含未知字段细分）。 */
    ARGS_INVALID,

    /** 身份/范围/角色任一权限门拒绝（细分 DENIED_CONTEXT/SCOPE/ROLE）。 */
    DENIED,

    /** 数据面在本仓不存在（恒配 TOOL_DATA_UNAVAILABLE，G-2）。 */
    UNSUPPORTED,

    /** 超预算，不重试（KP8）。 */
    TIMEOUT,

    /** 适配器异常（禁降级为 OK/EMPTY，H8/T-P10）。 */
    ERROR
}
