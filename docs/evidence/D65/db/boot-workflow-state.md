# SM-B 真库臂证据（DEC-01 甲 建表落地 ＋ DEC-10 甲 容器轮）

生成时刻=2026-12-18 15:34:46　门控=`D65_BOOT_RUN=true`　测试类=`WorkflowStateBootTest`

统计口径：本表行数按 `tenant_id LIKE 'two-fixture-%'` 区分「本代合成行」与「同表其它行」；列名/列序/索引集/COLLATE 均来自 `information_schema` 现查，非 DDL 转述。索引比对用字典序（`information_schema` 返回序与 DDL 声明序不同轴）。

## 逐帧

```
2026-12-18 15:34:46  容器已启动（profile=tool、app.tool.enabled=false、spring.ai.mcp.server.enabled=false）
2026-12-18 15:34:46  仓储实现类 = com.zl.d65.workflow.state.MybatisWorkflowStateRepository$$SpringCGLIB$$0
2026-12-18 15:34:46  前态对账：本代合成行（tenant_id LIKE 'two-fixture-%'）= 0 行
2026-12-18 15:34:46  前态既有表行数基线 = {two_workflow_run=0, two_ticket_approval=41, two_auth_principal=0, two_ticket_draft=0, two_spare_part_stock=0, two_vector_chunk_index=8, two_vector_index_task=3}
2026-12-18 15:34:46  SM-B-7 PASS error_summary 落库长度=512（上限 512）error_code=TOOL_UPSTREAM_ERROR
2026-12-18 15:34:46  SM-B-4 PASS 两步 CAS 后 version=2 state=FAILED error_code=TOOL_UPSTREAM_ERROR
2026-12-18 15:34:46  SM-B-2 PASS run_id=WFS-935a08d0123456789abcdef012345678 id=27 session_id=two-fixture-session-b2 draft_id=DR-bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb state=CREATED step_seq=1 version=0
2026-12-18 15:34:46  SM-B-1 PASS 列数=16（全 NOT NULL）索引=[PRIMARY, idx_two_workflow_state_event, idx_two_workflow_state_session, idx_two_workflow_state_tenant, uk_two_workflow_state_run] collate=utf8mb4_0900_ai_ci
2026-12-18 15:34:46  SM-B-6 PASS 非法建行零落库；错误版本判负且行数不变=4
2026-12-18 15:34:46  SM-B-8 PASS countByTenant(two-fixture-tenant-sm)=5，空租户=0，不存在 run_id=空集
2026-12-18 15:34:46  SM-B-5 PASS 重放零变化 version=1；重复建行 rootCause=java.sql.SQLIntegrityConstraintViolationException: Duplicate entry 'WFS-935a0900123456789abcdef012345678' for key 'two_workflow_state.uk_two_workflow_state_run'
2026-12-18 15:34:46  SM-B-3 PASS 胜者=1 落库 version=1 step_seq=2 state=RUNNING
2026-12-18 15:34:46  清理：DELETE tenant_id LIKE 'two-fixture-%' 影响 7 行；本代残留 0 行
2026-12-18 15:34:46  既有表零改动核对：two_workflow_run 前=0 后=0 一致
2026-12-18 15:34:46  既有表零改动核对：two_ticket_approval 前=41 后=41 一致
2026-12-18 15:34:46  既有表零改动核对：two_auth_principal 前=0 后=0 一致
2026-12-18 15:34:46  既有表零改动核对：two_ticket_draft 前=0 后=0 一致
2026-12-18 15:34:46  既有表零改动核对：two_spare_part_stock 前=0 后=0 一致
2026-12-18 15:34:46  既有表零改动核对：two_vector_chunk_index 前=8 后=8 一致
2026-12-18 15:34:46  既有表零改动核对：two_vector_index_task 前=3 后=3 一致
```

## 边界声明

- 本代 DDL 只在 `ai_db` 建 `two_workflow_state` 一张表，其它 `two_` 表零改动（建表前后对账见同目录 `ddl-workflow-state.md`；本类 @AfterAll 再核一次行数基线）。
- 数据源连接串与口令由容器 yml ＋ 环境变量提供；本件不落任何凭据明文或摘要（本表亦无凭据列，DEC-08 实质读法）。
- 合成行以 `two-fixture-` 租户标记，收尾按该谓词 DELETE 归零；本类除该谓词清理外不做 UPDATE/ALTER。
- 并发臂线程数 N=8，取虚拟线程（JDK 21 基线），每线程独占一条连接。
