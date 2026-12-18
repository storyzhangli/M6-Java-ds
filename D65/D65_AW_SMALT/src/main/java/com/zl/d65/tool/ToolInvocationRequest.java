package com.zl.d65.tool;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具调用请求（任务书 §6.1）。
 *
 * <p>args 做防御性不可变拷贝（允许 null 值进入，由校验门判 ARGS_INVALID，
 * 禁在构造期抛 NPE 逃逸成 500）。dryRun=true：过完 G1–G4 全部四门后停止，
 * 不触端口执行（结果面 items=[]、resultCount=0，台账正常留痕）。</p>
 *
 * @param toolName       目标工具名
 * @param catalogVersion 调用方声明的契约版本（与目录不符→ARGS_INVALID，KP10）
 * @param args           原始参数（白名单校验前）
 * @param dryRun         演练模式
 */
public record ToolInvocationRequest(
        String toolName,
        String catalogVersion,
        Map<String, Object> args,
        boolean dryRun
) {

    public ToolInvocationRequest {
        args = Collections.unmodifiableMap(new LinkedHashMap<>(args == null ? Map.of() : args));
    }
}
