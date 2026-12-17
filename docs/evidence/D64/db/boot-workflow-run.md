# D64 WF-B 真库臂证据（DEC-11 乙 建表落地 + DEC-10 甲 容器轮）

生成时刻=2026-12-17 16:50:30　门控=`D64_BOOT_RUN=true`　测试类=`WorkflowRunBootTest`

统计口径：本表行数按 `tenant_id LIKE 'two-fixture-%'` 区分「本代合成行」与「同表其它行」；列名/列序/索引集/COLLATE 均来自 `information_schema` 现查，非 DDL 转述。

## 逐帧

```
2026-12-17 16:50:29  容器已启动（profile=tool、app.tool.enabled=false、spring.ai.mcp.server.enabled=false）
2026-12-17 16:50:29  仓储实现类 = com.zl.d64.workflow.run.MybatisWorkflowRunRepository$$SpringCGLIB$$0
2026-12-17 16:50:29  前态对账：本代合成行（tenant_id LIKE 'two-fixture-%'）= 0 行；同表其它行 = 0 行
2026-12-17 16:50:29  B4 PASS 列数=15（全 NOT NULL） collate=utf8mb4_0900_ai_ci 索引=[PRIMARY, idx_two_workflow_run_tenant, idx_two_workflow_run_trace, uk_two_workflow_run_id]
2026-12-17 16:50:29  B1 PASS run_id=two-fixture-run-b1-17809247994100 id=16 node_path=AUTHZ>CLASSIFY>CONTEXT_LOAD>RETRIEVE>RISK_GATE>EMIT>APPROVAL>AUDIT node_count=8 verdict=ANSWER final_stage=APPROVED failure_code=[] audited=true started_at=2026-12-17T16:50:27.804572 finished_at=2026-12-17T16:50:29.806573
2026-12-17 16:50:29  B5 PASS countByTenant(two-fixture-tenant-wf)=2，空租户=0，不存在 run_id=空集
2026-12-17 16:50:30  B3 PASS 重复写被拒（异常类=org.springframework.dao.DuplicateKeyException），表内该 run_id 仍 1 行
2026-12-17 16:50:30  B2 PASS run_id=two-fixture-run-b2-17809855605200 node_path=AUTHZ>AUDIT verdict=DENIED final_stage=DENIED failure_code=TOOL_DENIED_ROLE（收口轴=ANSWER/TOOL_OK，未入表）
2026-12-17 16:50:30  清理：DELETE tenant_id LIKE 'two-fixture-%' 影响 4 行；本代残留 0 行；同表其它行 0 行
```

## 边界声明

- 本代 DDL 只在 `ai_db` 建 `two_workflow_run` 一张表，其它 `two_` 表零改动（前后行数见同目录 `ddl-workflow-run.md`）。
- 数据源连接串与口令由容器 yml + 环境变量提供；本件不落任何凭据明文或摘要（本表亦无凭据列）。
- 合成行以 `two-fixture-` 租户标记，收尾按该谓词 DELETE 归零；本类不做 UPDATE/ALTER。
