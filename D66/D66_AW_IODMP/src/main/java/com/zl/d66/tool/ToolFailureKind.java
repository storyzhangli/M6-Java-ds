package com.zl.d66.tool;

import com.zl.d66.tool.ToolReasonCode;
import com.zl.d66.tool.ToolRiskLevel;
import com.zl.d66.tool.ToolSideEffect;
import com.zl.d66.tool.ToolStatus;

/**
 * 工具调用失败<b>内部</b>分类（ 任务书 §5.1）。
 *
 * <p>定位（务必与本代其余封闭枚举区分）：本枚举是 <b>Java 侧的失败归因分类</b>，
 * 只用于「是否允许再试一次」的判定与执行记录账的观测字段，
 * <b>不是</b> catalog 字段、<b>不是</b>对外响应码、<b>不参与</b> I5「四封闭枚举不扩」口径
 * （I5 约束的是 {@link ToolStatus}/{@link ToolReasonCode}/{@link ToolSideEffect}/
 * {@link ToolRiskLevel} 四件契约枚举，本枚举为第五件 Java 侧封闭枚举，
 * 对外仍复用既有 12 枚 {@link ToolReasonCode}）。</p>
 *
 * <p>对外码映射（唯一映射点＝{@code ToolInvokeService#outcomeOf}，
 * 逐字复用既有三分支 L287/L302/L307，禁在本代新增 {@link ToolReasonCode} 值，KP01）：</p>
 * <table border="1">
 *   <caption>分类 → 既有码/态（12 码封闭集内）</caption>
 *   <tr><th>本枚举</th><th>reasonCode</th><th>status</th><th>依据</th></tr>
 *   <tr><td>{@link #TIMEOUT}</td><td>TOOL_TIMEOUT</td><td>TIMEOUT</td><td>既有 L287</td></tr>
 *   <tr><td>{@link #OFFLINE}</td><td>TOOL_DATA_UNAVAILABLE</td><td>UNSUPPORTED</td>
 *       <td>既有 L302（<b>注意</b>：非 DENIED，见下）</td></tr>
 *   <tr><td>{@link #UPSTREAM_ERROR}</td><td>TOOL_UPSTREAM_ERROR</td><td>ERROR</td><td>既有 L307</td></tr>
 *   <tr><td>{@link #RATE_LIMITED}</td><td>TOOL_UPSTREAM_ERROR</td><td>ERROR</td>
 *       <td>§5.1 允许 TOOL_TIMEOUT 或 TOOL_UPSTREAM_ERROR，本代取后者（理由见下）</td></tr>
 *   <tr><td>{@link #DUPLICATE}</td><td>TOOL_UPSTREAM_ERROR</td><td>ERROR</td><td>§5.1 明令</td></tr>
 *   <tr><td>{@link #RETRY_EXHAUSTED}</td><td>沿用最后一次真实失败的码</td><td>同上</td>
 *       <td>仅内部记账语义，<b>无对外映射</b></td></tr>
 * </table>
 *
 * <p><b>为何 {@link #RATE_LIMITED} 不映射 {@code TOOL_TIMEOUT}</b>：{@code TOOL_TIMEOUT} 在既有
 * 台账/响应口径中同时承担「超过超时预算」与「预算闸拒绝」（{@code ToolBudgetPolicy
 * #BUDGET_REASON_CODE}）两义，把限流再压进同一码会使「超时类」与「配额类」事件在
 * 台账里不可分（违反 §13 结论真实性的"不同成因不得互洗"纪律）。取
 * {@code TOOL_UPSTREAM_ERROR} 后，限流事件在执行记录账里靠 {@code faultKind} 轴细分、
 * 在权威台账里靠既有码表达，两轴各自单一含义。</p>
 *
 * <p><b>{@link #OFFLINE} 不得映射 DENIED（I7）</b>：「数据面不可用」是能力/依赖问题，
 * 不是权限判定；把不可达伪装成越权会让审计面出现假越权事件（与 §13-8「非 {@code AUTH_}
 * 前缀禁映射 DENIED」同纪律）。</p>
 */
public enum ToolFailureKind {

    /** 依赖不可达/端口未装配/服务离线（对应既有 {@code TOOL_DATA_UNAVAILABLE}）。 */
    OFFLINE,

    /** 单工具等待超预算（对应既有 {@code TOOL_TIMEOUT}；调用方已放弃等待，副作用未知）。 */
    TIMEOUT,

    /** 端口抛出的其它异常（对应既有 {@code TOOL_UPSTREAM_ERROR}，禁降级为 EMPTY/OK）。 */
    UPSTREAM_ERROR,

    /** 上游限流（429 / Retry-After / quota 族），退避后允许再试。 */
    RATE_LIMITED,

    /** 重复响应（端口自带幂等冲突标记，或同载荷重放）。任何 sideEffect 均<b>不重试</b>。 */
    DUPLICATE,

    /** 允许重试的分类但次数已用尽——<b>仅内部/执行记录账可见，无对外码</b>。 */
    RETRY_EXHAUSTED
}
