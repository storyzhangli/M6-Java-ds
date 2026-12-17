package com.zl.d64.tool.port.model;

/**
 * 风险声明查询入参（D64 DEC-09 乙 净新增，唯一入参 {@code toolName}）。
 *
 * <p><b>为什么只有两枚字段</b>：本端口是"读契约"，不是"读业务数据"。任何多余入参
 * （设备号、租户、角色）都会把 {@code AccessPolicyService} 的 scope 代数再实现一遍，
 * 形成第二判定权威——项目规则「核心契约使用封闭类型、显式字段白名单」与
 * 本仓 {@code forbiddenFields}（身份轴禁自报）同源禁止此事。</p>
 *
 * @param toolName 在册工具名（安全字符集 {@code ^[a-z0-9_]{1,64}$}）
 * @param runId    可选：所属工作流 run 标识，仅用于把本条视图与该次链路的节点轨迹对上账；
 *                 <b>不参与任何判定</b>，禁据此改变风险档
 */
public record RiskAssessArgs(String toolName, String runId) {
}
