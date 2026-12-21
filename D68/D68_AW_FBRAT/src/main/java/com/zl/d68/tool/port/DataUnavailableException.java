package com.zl.d68.tool.port;

/**
 * 数据面不存在信号（D2/KP3/H4：禁为演示造数据）。
 *
 * <p>适配器抛此异常 → {@code ToolInvokeService} 映射
 * status=UNSUPPORTED + reason=TOOL_DATA_UNAVAILABLE；
 * 与"可达但零命中"（返回空列表→EMPTY）严格分码（KP5）。</p>
 */
public class DataUnavailableException extends RuntimeException {

    public DataUnavailableException(String message) {
        super(message);
    }
}
