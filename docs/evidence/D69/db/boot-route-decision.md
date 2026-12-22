# D69 RT-B 族 boot 证据（DEC-08 乙 ＋ DEC-10 乙 ＋ DEC-12 甲 只读臂）　生成时刻=2026-12-22 20:17:04
# 门控：D69_BOOT_RUN=true；本族零库面写入（DEC-12 甲），只读臂取证件

容器已启动（profile=tool、app.tool.enabled=true、mcp.server.enabled=false、app.ai.mode=mock、app.access.enabled=false、台账文件面重定向至 boot 子目录）
台账实现类 = com.zl.d69.workflow.route.MybatisRouteDecisionRepository$$SpringCGLIB$$0
工具门面实现类 = com.zl.d69.tool.ToolInvokeService
前态全部 two_ 表行数基线 = {two_approval_resume_task=0, two_auth_principal=0, two_mainline_step=0, two_route_decision=0, two_spare_part_stock=0, two_ticket_approval=0, two_ticket_draft=0, two_vector_chunk_index=8, two_vector_index_task=3, two_workflow_recovery=0, two_workflow_run=0, two_workflow_state=0}
列宽实测 = {branch_code=32, confidence_code=16, decision_id=64, failure_code=48, session_id=64, tenant_id=64, trace_id=64, verdict_code=32}
在册最长串：分支 13／档位 6／裁决 14／失败码 29（18 值枚名最长者）／行标识 36
口径声明：本臂是<b>列宽对账</b>（information_schema ＋ Java 现算枚名长度），非写入行为验证——DEC-12 甲 禁本族写库，写入面由 RT-4-10 的替身取证
后态全部 two_ 表行数 = {two_approval_resume_task=0, two_auth_principal=0, two_mainline_step=0, two_route_decision=0, two_spare_part_stock=0, two_ticket_approval=0, two_ticket_draft=0, two_vector_chunk_index=8, two_vector_index_task=3, two_workflow_recovery=0, two_workflow_run=0, two_workflow_state=0}
只读追踪轴名册（无一行入库）= []
RouteDecisionMapper bean 名册 = [routeDecisionMapper]
MainlineClock 同型 bean 名册 = [mainlineClock]
RT-B-4 真库回读：枚数=1 traceId=rtb-trace-missing-2 found=false
会话轴三态：未报=null／报而不中=false（true 态需真库有行，被 DEC-12 甲 零写入排除，由 RT-4-10 替身臂代证）
空串追踪轴：status=ARGS_INVALID reason=TOOL_ARGS_INVALID
旧契约版本 v9：status=ARGS_INVALID reason=TOOL_ARGS_INVALID
RT-B-6 append 负向臂：端口前置校验即抛 ⇒ RT_LEDGER_REJECT_ID_FORM: decisionId 须为 RTD-＋32 
越白名单入参：status=ARGS_INVALID reason=TOOL_ARGS_UNKNOWN_FIELD
RT-B-3 端口读面：findByDecisionId/findByTraceId 空集，countByTenant/countByBranch 归零
RT-B-8 枚数轴：目录 10／暴露 9／执行器 10
RT-B-5 容器门面（app.access.enabled=false）：status=DENIED reason=TOOL_DENIED_CONTEXT items=0
库面列轴 = [id, decision_id, trace_id, tenant_id, session_id, branch_code, confidence_code, verdict_code, failure_code, top_score, margin, anchor_count, input_chars, decided_at]
口径② 有数据 = false（COUNT(*)=0）
口径③ 可查询 = 9 列投影执行成功，列数=9

## 结论

- 装配轴：台账实现 bean／mapper 单枚／路由四 bean／MainlineClock 单例——全部实测在册。
- 三口径：表存在＝真、有数据＝假、可查询＝真（列投影与未知列拒读双向取证）。
- 第 10 枚端口真库回读：未登记追踪轴回显 found=false；会话轴未报＝null、报而不中＝false。
- 门面门形：app.access.enabled=false 时 G3 必拦（TOOL_DENIED_CONTEXT、零数据出栈、不触库）；
  端到端放行臂需真主体（写 two_auth_principal），由在册 McpTransportCallFlowTest 的 B/D 族承担。
- 枚数轴：目录 10／MCP 暴露 9／执行器 10，写面唯一枚不在暴露面。
- 写入轴：前后全部 two_ 表行数逐项相等，本表收尾 0 行，无需清理件。
- 未验证（NOT RUN，交由后续代次或授权）：found=true 的读回臂与 uk_two_route_decision_trace 的真库重复拦——二者都需要真实写入行，被 DEC-12 甲 的零写入约束排除，现由 RT-4-10 的仓储替身与 RT-7-05 的列轴三向对账代证。
