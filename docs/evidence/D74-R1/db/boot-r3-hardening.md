# R3｜D74-R1 整改真库证据（驳回零任务／重试到顶／迟到 CAS／终态排除／双租户／并发修复形／台账对账／调度边界）

## 批次与环境

- 批次 ID：`D74-R1-r3boot-06`
- 生成方式：`ApprovalResumeHardeningBootTest`（JUnit，门控 `D74_BOOT_RUN=true`）
- 执行时刻：2026-12-27T10:00:36.065669600Z（UTC）
- 环境：JDK 21.0.7；Spring Profile `tool`；`app.ai.mode=mock`；`app.access.enabled=false`；数据库非 Mock（真 ai_db）
- 夹具租户：`two-fixture-d74-r3`／`two-fixture-d74-r3-b`（回收与对账的唯一作用域）
- 涉及表：`two_approval_resume_task`、`two_ticket_draft`、`two_ticket_approval`、`two_workflow_state`

## 用例账（口径分离，禁混计）

| 口径 | 数 | 说明 |
| --- | --- | --- |
| 本族 @Test 枚数 | 7 | E2E-15～E2E-22（E2E-21 与 20 共窗登记） |
| 跑到收尾登记的臂数 | 8 | 臂末登记＝该臂全部断言通过；不足即有臂中断 |
| 是否真库 | 是 | 非 Testcontainers、非 H2、非替身 |
| 是否 Mock | 仅模型面 | `app.ai.mode=mock`；事务与约束为真 |

## 过程留痕

- 前态全部 two_ 表行数基线（枚数=12） = {two_approval_resume_task=0, two_auth_principal=0, two_mainline_step=0, two_route_decision=0, two_spare_part_stock=0, two_ticket_approval=0, two_ticket_draft=0, two_vector_chunk_index=8, two_vector_index_task=3, two_workflow_recovery=0, two_workflow_run=0, two_workflow_state=0}
- 容器事务管理器 = JdbcTransactionManager；恢复任务仓储 = MybatisResumeTaskRepository$$SpringCGLIB$$0
- E2E-16 建线现形：同步首试后行态=FAILED 已试=1/3 码=RS_EX_RUNTIMEEXCEPTION
- E2E-16 第 2 轮派发：结果=RS-OUT|FAILED|try=2|writes=0|claimed=true|reason=RS_EX_RUNTIMEEXCEPTION 行态=FAILED 已试=2/3 码=RS_EX_RUNTIMEEXCEPTION
- E2E-16 第 3 轮派发：结果=RS-OUT|TERMINAL|try=3|writes=0|claimed=true|reason=RS_EX_RUNTIMEEXCEPTION 行态=TERMINAL 已试=3/3 码=RS_EX_RUNTIMEEXCEPTION
- E2E-19 双租户隔离：dispatchDue(A)=1 时 B 行 PENDING ver=0 零触达；dispatchDue(B)=1 收口 SUCCEEDED（P0-3 派发侧收敛的真库实证）
- E2E-21 对账窗口：并发臂审批行增量=1，台账行增量=1（差值＝DB 回滚后文件不参与回滚的鬼影行口径，P1-1 实测形）
- E2E-21 鬼影行实数=0（台账含本草稿 1 行 vs 库内 1 行；鬼影形＝事务回滚不参与文件撤销的在册风险，reconcile 口径：逐行按 approval_id 回查 two_ticket_approval，缺席即审计待核销项）
- E2E-22 调度边界四事实：类缺失=true、嫌疑 bean=0、@Scheduled 方法=0、显式 dispatchDue 推进 1 行
- E2E-17 迟到写全判负＋正形双对照通过（边闸先于 CAS 的在册形制已实测钉死）
- E2E-18 findDue 四形：PENDING 到期取／SUCCEEDED 不取／TERMINAL 不取／FAILED 到期取（真库现算）
- E2E-15 驳回臂真库形：审批+1、任务+0、轴=WAITING_APPROVAL、草稿=REJECTED
- 按租户回收删除：[two_approval_resume_task@two-fixture-d74-r3=6, two_approval_resume_task@two-fixture-d74-r3-b=1, two_ticket_approval@two-fixture-d74-r3=5, two_ticket_approval@two-fixture-d74-r3-b=1, two_ticket_draft@two-fixture-d74-r3=7, two_ticket_draft@two-fixture-d74-r3-b=1, two_workflow_state@two-fixture-d74-r3=12, two_workflow_state@two-fixture-d74-r3-b=2]

## 收尾与对账

- 收尾残留（按两夹具租户） = A:{two_approval_resume_task=6, two_ticket_approval=5, two_ticket_draft=7, two_workflow_state=12} B:{two_approval_resume_task=1, two_ticket_approval=1, two_ticket_draft=1, two_workflow_state=2}
- 回收后残留 = A:{} B:{}（除刻意保留外应为 0；非 0＝本族漏清）
- 其余 two_ 表全局行数漂移 = []（口径：本族行已回收；漂移只可能来自其它会话，非本族写入）
- 臂收口登记（臂末登记即该臂全部断言通过） = {E2E-16=true, E2E-19=true, E2E-20=true, E2E-21=true, E2E-22=true, E2E-17=true, E2E-18=true, E2E-15=true}，枚数 = 8/8
- MySQL 版本 = 9.7.0-commercial；库名 = ai_db
- 是否 Mock：app.ai.mode=mock（仅模型面）；数据库与容器事务<b>非</b> Mock

## 覆盖边界

- 已验：驳回臂真库零任务；重试预算到顶转 TERMINAL 且不再排重试；陈旧版本写全判负且行零覆盖；findDue 对 SUCCEEDED／TERMINAL 的排除（含 FAILED 到期阳性对照）；dispatchDue 的租户收敛（异租户到期行零触达）；同键并发败方收口（无异常透穿、续链恰 1）；台账鬼影行口径实测；容器无调度 bean／派发器无 @Scheduled。
- 未验：跨进程 kill -9（真崩溃臂为独立 driver，见 P2-2 件）；PG 真库矩阵（凭据缺失，见 p2-pg-compat.md 的 NOT RUN 登记）；调度器定时轮询（触发＝显式调用，容器面已实证）。
