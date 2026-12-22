# D69 RB 族｜two_workflow_recovery 真容器臂证据

- 生成方式：`RecoveryBootTest`（门控 `D69_BOOT_RUN=true`）
- 表名：`two_workflow_recovery`；夹具租户前缀：`two-fixture-`

## 过程留痕

- DDL 已执行两次（幂等自证）：two_workflow_recovery
- 前态全部 two_ 表行数基线 = {two_approval_resume_task=0, two_auth_principal=0, two_mainline_step=0, two_route_decision=0, two_spare_part_stock=0, two_ticket_approval=0, two_ticket_draft=0, two_vector_chunk_index=8, two_vector_index_task=3, two_workflow_recovery=0, two_workflow_run=0, two_workflow_state=0}
- 本表前态全表行数 = 0（含其它 boot 用例经入口落的真实行）
- 台账实现类 = com.zl.d69.workflow.failure.MybatisChainAttemptLedger
- 控制器 = MybatisChainAttemptLedger，重驱上限=1，最坏链步数=16，链预算=16000ms
- 入口接线自证：EquipmentChatService.recoveryController == 容器单例
- MainlineClock bean 名册 = [mainlineClock]
- 库面列轴 = [id, chain_id, run_id, tenant_id, attempt_no, source_code, failure_code, failed_node, disposition_code, reason_code, closing_state, executed_nodes, budget_remained_ms, decided_at]
- 列宽轴 = {id=0, chain_id=64, run_id=64, tenant_id=64, attempt_no=0, source_code=32, failure_code=48, failed_node=32, disposition_code=32, reason_code=48, closing_state=32, executed_nodes=0, budget_remained_ms=0, decided_at=0}

## 收尾与清理

- 夹具清理 DELETE 影响行数 = 4（口径：tenant_id LIKE 'two-fixture-%'）
- 清理后本表行数 = 0
- 其余 two_ 表行数漂移集 = []（必须空集）
- 本族写入过的链 = [WFC-35b45ba8fa47418faaa768f70cff1e8d, WFC-8bec4fb1de5b4c2aaf425306032aed7d, WFC-b4887826564d430686b9ffff47b737c9]
