# D72 幂等回归报告｜八枚键轴 × 五类故障（现算件）

- 本代模块：`D72_AW_RAIR`（主题：可恢复性与幂等回归；骨架来源：D71 迁移，零 DDL、零 MQ）
- 批次：`D72-F5-final`　生成件：`RegressDeliverablesTest#generateIdempotencyReport`
- 数字口径：以下全部数字由本件运行时现算（`RegressRound`／`RecoverableNodeCatalog`／`IdempotencyKeyLedger`），零手抄、零历史快照
- 判定四态：`HELD` 已验成立／`DRIFT` 回归漂移／`NOT_RUN` 未执行／`UNKNOWN` 依据缺失——后两态一律不计通过

## 1. 结论

- 在册键轴 8 枚，前缀互斥且互不为前缀（IK-5 现算），逐枚形态串现读在册常量或按在册常量派生（零复刻）
- 可逐字复现的稳定轴 5 枚、随机号段轴 3 枚；随机轴两次取值必不同值且仍合形态（IK-4）
- 同输入两次构造同值：五枚稳定轴全部命中（IK-3 逐枚 `matches` 现算）
- 库面兜底 7 枚 uk 名在 DDL 现扫集中（RS-4a 逐字对账）；真库冲突行为 已执行（证据件批次 `D72-F5-final`，RB 实测行 13 条，含 RB-9 清理对账）

## 2. 键轴册

| 轴 | 前缀 | 形态 | 来源 | 构造点 | 确定性 | 库面兜底 | 列宽 | 关联节点 | 重放语义 |
|---|---|---|---|---|---|---|---|---|---|
| `WS-` | 状态事件键 | `WorkflowStateEventPolicy#keyOf` | DETERMINISTIC | WS-edae8211830cfaa449fe4cb3634a2a82 | `uk_two_workflow_state_run` | 4 枚节点 |
| `WFS-` | 运行标识 | `MainlineRequest#newRunId` | NONCE_RANDOM | （随机号段，逐字不stable） | `uk_two_workflow_run_id` | 8 枚节点 |
| `DR-` | 工单草稿键 | `TicketDraftIdempotencyPolicy#keyOf` | DETERMINISTIC | DR-a7018f672be511dc4e4ea17c67335340 | `uk_two_ticket_draft_key` | 1 枚节点 |
| `AP-` | 审批幂等键 | `TicketApprovalIdempotencyPolicy#keyOf` | DETERMINISTIC | AP-17c1a132ea6d4648a37640f4b184243e | `uk_two_ticket_approval_key` | 1 枚节点 |
| `ART-` | 恢复任务键 | `ResumeTaskPolicy#taskKeyOf` | DETERMINISTIC | ART-de67b06ee28b0138392eb35919d4f731 | `uk_two_approval_resume_task_key` | 1 枚节点 |
| `WFC-` | 链尝试键 | `LoopGuard#newChainId` | NONCE_RANDOM | （随机号段，逐字不stable） | `uk_two_workflow_recovery_attempt` | 3 枚节点 |
| `RTD-` | 路由判定键 | `RouteDecisionJournal#newDecisionId` | NONCE_RANDOM | （随机号段，逐字不stable） | `uk_two_route_decision_id` | 2 枚节点 |
| `CAND-` | 候选引用位 | `SessionDerivedTicketAdapter#refOf` | DETERMINISTIC | CAND-a40e03d532f4 | `无库面落点` | 1 枚节点 |

## 3. 稳定样本键（由在册构造函数本身算出）

| 轴 | 样本键 | 合形态 | 两次同值 |
|---|---|---|---|
| `CANDIDATE_REF` | `CAND-a40e03d532f4` | 是 | 是 |
| `STATE_EVENT` | `WS-edae8211830cfaa449fe4cb3634a2a82` | 是 | 是 |
| `TICKET_APPROVAL` | `AP-17c1a132ea6d4648a37640f4b184243e` | 是 | 是 |
| `RESUME_TASK` | `ART-de67b06ee28b0138392eb35919d4f731` | 是 | 是 |
| `TICKET_DRAFT` | `DR-a7018f672be511dc4e4ea17c67335340` | 是 | 是 |

## 4. 随机号段轴（不可逐字复现，判据只在形态与不碰撞）

| 轴 | 第一次 | 第二次 | 不同值 | 合形态 |
|---|---|---|---|---|
| `RUN` | `WFS-92b505d892b443358e2d04cfcd1a3290` | `WFS-6102ca07d6014d15a2ffe6dde5dde585` | 是 | 是 |
| `CHAIN_ATTEMPT` | `WFC-dd898d664f75454ea1ec5b86ebab914a` | `WFC-3bf5302440e94928872c26879ffd61c9` | 是 | 是 |
| `ROUTE_DECISION` | `RTD-ec4811e040bb4e39b9f9952dabcd5aff` | `RTD-97ce3ff2087440948ce009fb04a20454` | 是 | 是 |

## 5. 五类故障的幂等判据回放

| 用例 | 故障轴 | 判定 | 已执行／总数 | 期望探针 | 首条实值 |
|---|---|---|---|---|---|
| D72-R01 | PROCESS_RESTART | HELD | 3/3 | NA(自标记号) | `AUTHZ|1|SAFE|0|0|com.zl.d72.workflow.failure.RecoveryPolicy#standard|-;CLASSIFY|2|SAFE|0|0|com.zl.d72.workflow.failure.RecoveryPolicy#standard|-;CONTEXT_LOAD|3|UNSAFE|0|0|com.zl.d72.workflow.execution.ExecutionRecoveryService#recoverStale|uk_session_sequence;RETRIEVE|4|SAFE|0|3|com.zl.d72.workflow.failure.RecoveryPolicy#decide|-;RISK_GATE|5|SAFE|0|0|com.zl.d72.workflow.failure.RecoveryPolicy#standard|-;EMIT|6|SAFE|1|2|com.zl.d72.workflow.failure.WorkflowRecoveryController#execute|uk_two_ticket_draft_key;APPROVAL|7|SAFE|3|1|com.zl.d72.workflow.resume.ApprovalResumeOutbox#submit|uk_two_ticket_approval_key;AUDIT|8|UNSAFE|0|0|com.zl.d72.workflow.resume.ResumeDispatcher#dispatch|uk_two_workflow_run_id` |
| D72-R02 | PROCESS_RESTART | HELD | 3/3 | HIT | `RETRY_REDRIVE|REDRIVE_ALLOWED|RUNNING` |
| D72-R03 | PROCESS_RESTART | HELD | 3/3 | NA(自标记号) | `1:TOOL_TIMEOUT:RETRY_REDRIVE:RUNNING/2:TOOL_UPSTREAM_ERROR:TERMINATE:FAILED/` |
| D72-R04 | PROCESS_RESTART | HELD | 4/4 | NA(自标记号) | `2026-12-25T12:02` |
| D72-R05 | PROCESS_RESTART | HELD | 3/3 | NA(自标记号) | `NONE` |
| D72-R06 | PROCESS_RESTART | HELD | 3/3 | HIT | `NO_FAILURE` |
| D72-R07 | DUPLICATE_EVENT | HELD | 3/3 | NA(自标记号) | `WS-edae8211830cfaa449fe4cb3634a2a82` |
| D72-R08 | DUPLICATE_EVENT | HELD | 3/3 | NA(自标记号) | `distinct` |
| D72-R09 | DUPLICATE_EVENT | HELD | 4/4 | NA(自标记号) | `DR-a7018f672be511dc4e4ea17c67335340` |
| D72-R10 | DUPLICATE_EVENT | HELD | 3/3 | NA(自标记号) | `1+0` |
| D72-R11 | DUPLICATE_EVENT | HELD | 3/3 | HIT | `WF_ATTEMPT_REJECT_GAP: chain=WFC-a529375527776908a4f2b61b50cc536f 期望尝试号 2，实=6（尝试号必须连续，跳号＝伪造进度）` |
| D72-R12 | DUPLICATE_EVENT | HELD | 4/4 | HIT | `uk_two_workflow_state_run∈轴册=true` |
| D72-R13 | DATABASE_TIMEOUT | HELD | 3/3 | HIT | `RUNTIME_FAILURE` |
| D72-R14 | DATABASE_TIMEOUT | HELD | 4/4 | HIT | `RETRY` |
| D72-R15 | DATABASE_TIMEOUT | HELD | 5/5 | HIT | `TERMINATE` |
| D72-R16 | DATABASE_TIMEOUT | HELD | 4/4 | HIT | `WF_LOOP_GUARD_TRIP: chainId 轴尝试号 3 超过允许 run 数 2（首跑 1＋重驱 1）——重驱预算已尽，必须终止而非继续循环` |
| D72-R17 | DATABASE_TIMEOUT | HELD | 4/4 | NA(自标记号) | `3` |
| D72-R18 | APPROVAL_WRITEBACK | HELD | 4/4 | NA(自标记号) | `ART-de67b06ee28b0138392eb35919d4f731` |
| D72-R19 | APPROVAL_WRITEBACK | HELD | 5/5 | NA(自标记号) | `2` |
| D72-R20 | APPROVAL_WRITEBACK | HELD | 5/5 | NA(自标记号) | `true` |
| D72-R21 | APPROVAL_WRITEBACK | HELD | 4/4 | HIT | `STATE_CONFLICT` |
| D72-R22 | TOOL_DUPLICATE_RESPONSE | HELD | 4/4 | NA(自标记号) | `AP-17c1a132ea6d4648a37640f4b184243e` |
| D72-R23 | TOOL_DUPLICATE_RESPONSE | HELD | 3/3 | NA(自标记号) | `distinct` |
| D72-R24 | TOOL_DUPLICATE_RESPONSE | HELD | 4/4 | NA(自标记号) | `[DUPLICATE]` |

## 6. 与库面对齐的兜底清单（现扫 DDL）

- DDL 现扫去重 uk 枚数=22
- 轴册登记 7 枚，全部命中现扫集：true
- 目录登记 4 枚，全部命中现扫集：true
- 两集同名 3 枚（会话轮次序 `uk_session_sequence` 属重复落库兜底而非幂等键轴，故只在目录出现——这是刻意差异，不是漏登记）

## 7. 未验证项

- 已执行（证据件批次 `D72-F5-final`，RB 实测行 13 条，含 RB-9 清理对账）
- 跨进程（真 JVM 重启）幂等：真重启臂仍为 NOT RUN（需容器重建门禁位）；已跑的是 RB-2 的「第二个账册实例重读同链」等价替代，同库同表不同装配——据此不得外推为「真重启已验」
