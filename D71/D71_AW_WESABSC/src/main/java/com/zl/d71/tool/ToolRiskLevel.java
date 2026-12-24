package com.zl.d71.tool;

import com.zl.d71.tool.ToolCatalog;

/**
 * 工具风险等级（契约冻结级，任务书 §6.1）。
 *
 * <p>R3_WRITE_FORBIDDEN 仅存在于分类学：任何目录条目声明 R3 将在
 * {@link ToolCatalog} 构造期被拒绝（KP7 注册期零写面），运行期不可达。</p>
 *
 * <p><b>扩值（用户 2026-12-04 显式授权，任务书 §14 D-01「全批」）</b>：
 * 追加 {@code R4_WRITE_SCOPED}，位于枚举<b>末位</b>——既有三值名与序数零改动
 * （序数变更会同时打乱 {@code values()} 遍历序与任何按 ordinal 落盘的旧台账行）。
 * 语义不是「R3 的弱化版」，而是与 R3 正交的一类：<b>受限写</b>——只产生待审批草稿、
 * 不改既有业务行、必须同时满足 {@code ToolCatalog} 三闸。R3 的拒载与拒执文案逐字保留。</p>
 */
public enum ToolRiskLevel {

    /** 只读、静态语料面（无跨租户资源标识入参，仍过全部门禁）。 */
    R1_READONLY_STATIC,

    /** 只读、含可寻址资源标识（设备/工单），跨租户敏感，设备轴精确命中。 */
    R2_READONLY_SCOPED,

    /** 写语义。不注册、不装配、无端点；请求即 TOOL_SIDE_EFFECT_FORBIDDEN。 */
    R3_WRITE_FORBIDDEN,

    /**
     * 受限写（新增）：只 INSERT 一张新表、只产待审批草稿、不改既有业务行。
     *
     * <p>使用约束（由 {@code ToolCatalog} 构造期强制，违反即拒载）：
     * ① 必与 {@code ToolSideEffect.DB_WRITE} 成对；② 工具名必在
     * {@code ToolCatalog.WRITE_ALLOWED_TOOLS} 内；③ 运行期放行还要
     * {@code allow-write=true} 且非 prod profile。三闸缺一即 {@code TOOL_SIDE_EFFECT_FORBIDDEN}。</p>
     */
    R4_WRITE_SCOPED
}
