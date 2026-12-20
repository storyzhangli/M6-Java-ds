# RE-B 容器与真库臂证据（D67-R2 入口接管）

生成时刻=2026-12-20 23:47:51　门控=`D67_BOOT_RUN=true`　测试类=`RouteEntryBootTest`

统计口径：本族合成判定行按 `trace_id LIKE 'two-fixture-d67r2b-%'` 区分；容器形状 `profile=tool / app.tool.enabled=true / app.access.enabled=false / app.ai.mode=mock / MCP 端点关闭`；执行体调用次数取派发器自记总账（{@code executorInvocationTotals}）。

写面清单：仅 `two_route_decision` 的 `two-fixture-d67r2b-` 谓词行；不调容器业务链，故零 `chat_*`／零 `two_mainline_step`／零工单写。

## 逐帧

```
2026-12-20 23:47:51  容器已启动（profile=tool、app.tool.enabled=true、spring.ai.mcp.server.enabled=false、app.ai.mode=mock、app.access.enabled=false）
2026-12-20 23:47:51  派发器实现类 = com.zl.d67.workflow.route.entry.RouteEntryDispatcher
2026-12-20 23:47:51  判定台账实现类 = com.zl.d67.workflow.route.RouteDecisionJournal
2026-12-20 23:47:51  前态既有表行数基线 = {two_mainline_step=0, two_workflow_state=0, two_ticket_draft=0, two_auth_principal=0}
2026-12-20 23:47:51  RE-B-2 入口字段 routeEntryDispatcher 与容器 bean 同实例=true
2026-12-20 23:47:51  RE-B-3 AccessGuard bean=0 枚，trustedPrincipal.present=false
2026-12-20 23:47:51  RE-B-6 真表行：branch=CLARIFY failure=
2026-12-20 23:47:51  RE-B-7 派发行 failure_code 空串同值，decided_at=2026-12-20 23:47:51.586878，投影行=route-dispatch tool=search_fault_manual status=DENIED reason=TOOL_DENIED_CONTEXT items=0
2026-12-20 23:47:51  RE-B-4 真表行：decision_id=RTD-6088d0d1ff6e4cd8bf5d230ad377cd32 branch=TICKET_QUERY failure=TOOL_DENIED_ROLE tenant=two-fixture-d67r2 verdict=DENIED
2026-12-20 23:47:51  RE-B-1 登记分支=[KNOWLEDGE_QA, DEVICE_STATUS, TICKET_QUERY, TICKET_DRAFT]，事实投影位=true
2026-12-20 23:47:51  RE-B-5 派发投影行 = route-dispatch tool=search_fault_manual status=DENIED reason=TOOL_DENIED_CONTEXT items=0
2026-12-20 23:47:51  清理：two_route_decision 按 trace_id LIKE 'two-fixture-d67r2b-%' 删 4 行 → 残留 0
2026-12-20 23:47:51  既有表零改动核对：two_mainline_step 前=0 后=0 一致
2026-12-20 23:47:51  既有表零改动核对：two_workflow_state 前=0 后=0 一致
2026-12-20 23:47:51  既有表零改动核对：two_ticket_draft 前=0 后=0 一致
2026-12-20 23:47:51  既有表零改动核对：two_auth_principal 前=0 后=0 一致
```

## 边界声明

- 建表与前代口径的列形制核验在 R1 的 `frames/db` 证据内，本件不重复执行 DDL。
- 凭据只经环境变量与既有本机配置注入，本件不落任何口令明文或摘要。
- 收尾按 `trace_id` 谓词 DELETE 归零并复扫；除该谓词外零 DML。
- `app.access.enabled=false` 下的 `ADVISORY_DENIED` 属建议形制：结论入账、执行体零调用、由调用方回落主链，<b>不等于</b>放行。
