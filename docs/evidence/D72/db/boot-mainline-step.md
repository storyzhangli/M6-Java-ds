# ML-B 真库臂证据（DEC-06 乙 建表落地 ＋ DEC-14 乙 状态轴联动）

生成时刻=2026-12-25 14:54:14　门控=`D72_BOOT_RUN=true`　测试类=`WorkflowMainlineBootTest`

统计口径：本代合成行按 `tenant_id LIKE 'two-fixture-%'` 区分；列名／列序／索引集／COLLATE 均取 `information_schema` 现查值，索引比对用字典序（`information_schema` 返回序≠DDL 声明序）；步行数用 `COUNT(*)` 与端口 `countByRunId` 双口径互检，不用 TABLE_ROWS 估算。

写面清单：仅 `two_mainline_step`（DEC-06 乙 新建）与 `two_workflow_state`（DEC-14 乙 状态轴联动）；上游 18 位协作者一律取 MainlineFixture 桩，故本轮零 `chat_*`／零 `knowledge_*`／零 `two_ticket_*` 写入。

## 逐帧

```
2026-12-25 14:54:13  容器已启动（profile=tool、app.tool.enabled=true、spring.ai.mcp.server.enabled=false、app.ai.mode=mock、app.access.enabled=false）——工具域必须开，否则主链的 ToolCatalog／ToolCallLedger 两位无 bean（mvn-32 实测）
2026-12-25 14:54:13  步骤账实现类 = com.zl.d72.workflow.mainline.MybatisMainlineStepRepository$$SpringCGLIB$$0
2026-12-25 14:54:13  状态轴实现类 = com.zl.d72.workflow.state.MybatisWorkflowStateRepository$$SpringCGLIB$$0
2026-12-25 14:54:13  前态既有表行数基线 = {two_workflow_run=0, two_ticket_approval=0, two_auth_principal=0, two_ticket_draft=0, two_spare_part_stock=0, two_vector_chunk_index=8, two_vector_index_task=3}
2026-12-25 14:54:13  ML-B-7 状态轴计数：写入尝试=8，失败=0，库面回读=1 行
2026-12-25 14:54:13  ML-B-7 四轨同轴：链长=7，步行=[AUTHZ, CLASSIFY, CONTEXT_LOAD, RETRIEVE, RISK_GATE, EMIT, AUDIT]，状态行=SUCCEEDED/AUDIT/stepSeq=8，台账行=1
2026-12-25 14:54:13  ML-B-5 最长在册码=APPROVAL_IDEMPOTENCY_CONFLICT(29 字符)，18 枚逐枚落库成功；非在册 60 字符码被应用层在册闸先拒（闸序＝在册校验先于列宽）
2026-12-25 14:54:13  ML-B-2 列=14，索引=[PRIMARY, idx_two_mainline_step_session, idx_two_mainline_step_tenant, idx_two_mainline_step_trace, uk_two_mainline_step_run_seq]，collation=[utf8mb4_0900_ai_ci]，ON UPDATE 列=0
2026-12-25 14:54:13  ML-B-8 越权臂：步行=[AUTHZ, AUDIT]，身份列=UNATTRIBUTED，状态行=SUCCEEDED/TOOL_DENIED_CONTEXT
2026-12-25 14:54:14  ML-B-9 真表行内容零原文零凭据（列拼接 2366 字符，逐词面核验通过）
2026-12-25 14:54:14  ML-B-3 写入→回读 14 字段逐值一致，id=2130，started_at 微秒=123456000
2026-12-25 14:54:14  ML-B-4 重复步序被拒：DuplicateKeyException；同 run 下一步可写
2026-12-25 14:54:14  ML-B-1 mapper bean = [mainlineStepMapper]，步骤账=MybatisMainlineStepRepository$$SpringCGLIB$$0，状态轴=MybatisWorkflowStateRepository$$SpringCGLIB$$0
2026-12-25 14:54:14  ML-B-6 端口方法面=[append/1, countByTenant/1, countByRunId/1, findByRunId/1]；只追加两行回读升序成立
2026-12-25 14:54:14  ML-B-10 双 run 各 7 行、步序独立、节点序逐值复现
2026-12-25 14:54:14  按 run_id 兜底清理：登记链 run=5 枚，two_mainline_step 删 30 行，two_workflow_state 删 5 行
2026-12-25 14:54:14  清理：two_mainline_step 删 24 行 → 残留 0；two_workflow_state 删 0 行 → 残留 0
2026-12-25 14:54:14  既有表零改动核对：two_workflow_run 前=0 后=0 一致
2026-12-25 14:54:14  既有表零改动核对：two_ticket_approval 前=0 后=0 一致
2026-12-25 14:54:14  既有表零改动核对：two_auth_principal 前=0 后=0 一致
2026-12-25 14:54:14  既有表零改动核对：two_ticket_draft 前=0 后=0 一致
2026-12-25 14:54:14  既有表零改动核对：two_spare_part_stock 前=0 后=0 一致
2026-12-25 14:54:14  既有表零改动核对：two_vector_chunk_index 前=8 后=8 一致
2026-12-25 14:54:14  既有表零改动核对：two_vector_index_task 前=3 后=3 一致
```

## 边界声明

- 建表本身的前后对账见同目录 `ddl-mainline-step.md`（本类不重复执行 DDL）。
- 凭据只经环境变量注入，本件不落任何口令明文或摘要。
- 收尾按 `two-fixture-` 谓词 DELETE 归零并复扫；除该谓词外零 DML。
- 本类断言的"四轨"＝内存链（图）／文件台账（ToolCallLedger）／状态行（two_workflow_state）／步行（two_mainline_step），四者同 run_id 互检。
