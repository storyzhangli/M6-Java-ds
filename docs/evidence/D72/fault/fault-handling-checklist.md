# D72 故障处理清单｜五类故障的恢复面与终止面（现算件）

- 本代模块：`D72_AW_RAIR`（主题：可恢复性与幂等回归；骨架来源：D71 迁移，零 DDL、零 MQ）
- 批次：`D72-F5-final`　生成件：`RegressDeliverablesTest#generateFaultChecklist`
- 数字口径：以下全部数字由本件运行时现算（`RegressRound`／`RecoverableNodeCatalog`／`IdempotencyKeyLedger`），零手抄、零历史快照
- 判定四态：`HELD` 已验成立／`DRIFT` 回归漂移／`NOT_RUN` 未执行／`UNKNOWN` 依据缺失——后两态一律不计通过

## 1. 一句话处置口径

- 可恢复＝链级重驱（新 run 同链），且必须五闸全过；表外失败码、不可重放节点、写前缀、上限耗尽、预算耗尽一律终止或受控收口（fail-closed）。
- 禁止无限循环的三层落点：`LoopGuard#assertWithinCap`（抛硬拦码）、`ChainAttemptLedger#append`（越上限拒入账）、`ResumeTaskStatus#MAX_ATTEMPTS_LIMIT`（配置硬边界）。

## 2. 逐故障清单

| 故障轴 | 题名 | 在册锚点 | 自动恢复 | 机制口径（现读在册件） | 覆盖用例 | 用例判定 |
|---|---|---|---|---|---|---|
| `PROCESS_RESTART` | 进程重启 | `com.zl.d72.workflow.execution.ExecutionRecoveryService#recoverStale` | 是 | 恢复判定与收口结论跨实例同值（判定无内存态），在册依据＝账册＋状态轨双读 | D72-R01／D72-R02／D72-R03／D72-R04／D72-R05／D72-R06 | HELD／HELD／HELD／HELD／HELD／HELD |
| `DUPLICATE_EVENT` | 重复事件 | `com.zl.d72.workflow.state.WorkflowStateEventPolicy#keyOf` | 是 | 同键同迁移＝重放，库面 uk_two_workflow_state_run(run_id)＋uk_two_mainline_step_run_seq 兜底 | D72-R07／D72-R08／D72-R09／D72-R10／D72-R11／D72-R12 | HELD／HELD／HELD／HELD／HELD／HELD |
| `DATABASE_TIMEOUT` | 数据库超时 | `com.zl.d72.workflow.resume.ResumeTaskPolicy#kindOf` | 是 | DataAccessException→RUNTIME_FAILURE→RETRY，阶梯 30s/120s/600s，达 max_attempts 转 TERMINAL | D72-R13／D72-R14／D72-R15／D72-R16／D72-R17 | HELD／HELD／HELD／HELD／HELD |
| `APPROVAL_WRITEBACK` | 审批回写 | `com.zl.d72.workflow.resume.ApprovalResumeOutbox#submit` | 是 | ART- 任务键唯一（uk_two_approval_resume_task_key）＋ResumeTaskStatus 终态不可再写 | D72-R18／D72-R19／D72-R20／D72-R21 | HELD／HELD／HELD／HELD |
| `TOOL_DUPLICATE_RESPONSE` | 工具重复响应 | `com.zl.d72.tool.ToolFailureKind#DUPLICATE` | 是 | APPROVAL.retryableOn={DUPLICATE} 与 APPROVAL_IDEMPOTENCY_CONFLICT 分治（重放 vs 409） | D72-R22／D72-R23／D72-R24 | HELD／HELD／HELD |

## 3. 每枚用例的处置与判定权威

| 用例 | 故障轴 | 触达节点 | 键轴 | 期望结论 | 判定 | 判定权威（首条） |
|---|---|---|---|---|---|---|
| D72-R01 | PROCESS_RESTART | N1,N2,N3,N4,N5,N6,N7,N8 | `-` | `RG_CATALOG_EQ` | HELD | `RecoverableNodeCatalog#machineCodes` |
| D72-R02 | PROCESS_RESTART | N4 | `-` | `RETRY_REDRIVE` | HELD | `RecoveryPolicy#decide` |
| D72-R03 | PROCESS_RESTART | N4,N8 | `WFC-` | `RG_LEDGER_EQ` | HELD | `ChainAttemptLedger#findByChainId` |
| D72-R04 | PROCESS_RESTART | N7 | `ART-` | `RG_BACKOFF_EQ` | HELD | `ResumeTaskPolicy#nextAttemptAt` |
| D72-R05 | PROCESS_RESTART | N6,N7 | `-` | `RG_NO_SCHEDULER` | HELD | `RegressReplayRunner#scanScheduling` |
| D72-R06 | PROCESS_RESTART | N1,N2,N3,N4,N5,N6,N7,N8 | `-` | `NO_FAILURE` | HELD | `RecoveryPolicy#decide` |
| D72-R07 | DUPLICATE_EVENT | N6 | `WS-` | `RG_KEY_DETERMINISTIC` | HELD | `WorkflowStateEventPolicy#keyOf` |
| D72-R08 | DUPLICATE_EVENT | N6 | `WS-` | `RG_KEY_DISTINCT` | HELD | `WorkflowStateEventPolicy#keyOf` |
| D72-R09 | DUPLICATE_EVENT | N6 | `DR-` | `RG_KEY_DETERMINISTIC` | HELD | `TicketDraftIdempotencyPolicy#keyOf` |
| D72-R10 | DUPLICATE_EVENT | N4 | `WFC-` | `RG_APPEND_ZERO` | HELD | `ChainAttemptLedger#append` |
| D72-R11 | DUPLICATE_EVENT | N4 | `WFC-` | `WF_ATTEMPT_REJECT_GAP` | HELD | `ChainAttemptLedger#append` |
| D72-R12 | DUPLICATE_EVENT | N3,N8 | `WFS-` | `uk_two_workflow_state_run` | HELD | `IdempotencyKeyLedger#dbUkNames` |
| D72-R13 | DATABASE_TIMEOUT | N7 | `ART-` | `RUNTIME_FAILURE` | HELD | `ResumeTaskPolicy#kindOf` |
| D72-R14 | DATABASE_TIMEOUT | N7 | `ART-` | `RETRY` | HELD | `ResumeTaskPolicy#dispositionOf` |
| D72-R15 | DATABASE_TIMEOUT | N7 | `ART-` | `TERMINATE` | HELD | `ResumeTaskPolicy#exhausted` |
| D72-R16 | DATABASE_TIMEOUT | N4 | `WFC-` | `WF_LOOP_GUARD_TRIP` | HELD | `LoopGuard#assertWithinCap` |
| D72-R17 | DATABASE_TIMEOUT | N4,N6 | `WFC-` | `RG_UNMAPPED_NO_REDRIVE` | HELD | `RecoveryPolicy#mappedCodeCount` |
| D72-R18 | APPROVAL_WRITEBACK | N7 | `ART-` | `RG_KEY_DETERMINISTIC` | HELD | `ResumeTaskPolicy#taskKeyOf` |
| D72-R19 | APPROVAL_WRITEBACK | N7 | `ART-` | `RG_TERMINAL_NO_EDGE` | HELD | `ResumeTaskStatus#terminal` |
| D72-R20 | APPROVAL_WRITEBACK | N7 | `ART-` | `RG_ILLEGAL_REJECTED` | HELD | `ResumeTaskStatus#isLegal` |
| D72-R21 | APPROVAL_WRITEBACK | N7 | `ART-` | `STATE_CONFLICT` | HELD | `ResumeTaskPolicy#kindOf` |
| D72-R22 | TOOL_DUPLICATE_RESPONSE | N7 | `AP-` | `RG_KEY_DETERMINISTIC` | HELD | `TicketApprovalIdempotencyPolicy#keyOf` |
| D72-R23 | TOOL_DUPLICATE_RESPONSE | N7 | `AP-` | `RG_KEY_DISTINCT` | HELD | `TicketApprovalIdempotencyPolicy#keyOf` |
| D72-R24 | TOOL_DUPLICATE_RESPONSE | N7 | `AP-` | `RG_RETRYABLE_ON_CLOSED` | HELD | `WorkflowContracts#of` |

## 4. 恢复入口面（本代只做引用，零改语义）

| 入口（FQCN#method） | 被哪些节点引用 | 类与方法是否在册 |
|---|---|---|
| `com.zl.d72.workflow.execution.ExecutionRecoveryService#recoverStale` | CONTEXT_LOAD | 在册 |
| `com.zl.d72.workflow.failure.RecoveryPolicy#decide` | RETRIEVE | 在册 |
| `com.zl.d72.workflow.failure.RecoveryPolicy#standard` | AUTHZ／CLASSIFY／RISK_GATE | 在册 |
| `com.zl.d72.workflow.failure.WorkflowRecoveryController#execute` | EMIT | 在册 |
| `com.zl.d72.workflow.resume.ApprovalResumeOutbox#submit` | APPROVAL | 在册 |
| `com.zl.d72.workflow.resume.ResumeDispatcher#dispatch` | AUDIT | 在册 |

## 5. 库面兜底与终止证据

| uk 名 | 来源 | 是否在 DDL 现扫集 |
|---|---|---|
| `uk_session_sequence` | 仅目录（非键轴兜底） | 在册 |
| `uk_two_approval_resume_task_key` | 仅轴册 | 在册 |
| `uk_two_route_decision_id` | 仅轴册 | 在册 |
| `uk_two_ticket_approval_key` | 目录＋轴册 | 在册 |
| `uk_two_ticket_draft_key` | 目录＋轴册 | 在册 |
| `uk_two_workflow_recovery_attempt` | 仅轴册 | 在册 |
| `uk_two_workflow_run_id` | 目录＋轴册 | 在册 |
| `uk_two_workflow_state_run` | 仅轴册 | 在册 |

- 终止判据现算：映射内瞬态码 3 枚 / 失败码全集 18 枚 / 失败源族 4 枚 / 处置 4 枚 / 判定理由 10 枚

## 6. 本轮遗留与建议

- 零新增调度器：在册显式入口已覆盖三类恢复面（状态轨收口、链级重驱、审批续链派发）。若后续确需后台扫，最小形制是「显式入口＋租约」而非 `@Scheduled`——本仓 `@Scheduled` 相关键实测为 false，加了不跑即假绿。
- 本包不复用 D71 `EvalVerdict`（DEC-04 甲）：本代四态是回归判定语义，与评测判定分桶不同，跨代复用会把上一代分桶带进本代。
- 已执行（证据件批次 `D72-F5-final`，RB 实测行 13 条，含 RB-9 清理对账）
