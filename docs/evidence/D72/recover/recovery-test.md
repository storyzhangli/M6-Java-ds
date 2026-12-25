# D72 恢复测试｜可恢复节点与重启等价（现算件）

- 本代模块：`D72_AW_RAIR`（主题：可恢复性与幂等回归；骨架来源：D71 迁移，零 DDL、零 MQ）
- 批次：`D72-F5-final`　生成件：`RegressDeliverablesTest#generateRecoveryTest`
- 数字口径：以下全部数字由本件运行时现算（`RegressRound`／`RecoverableNodeCatalog`／`IdempotencyKeyLedger`），零手抄、零历史快照
- 判定四态：`HELD` 已验成立／`DRIFT` 回归漂移／`NOT_RUN` 未执行／`UNKNOWN` 依据缺失——后两态一律不计通过

## 1. 结论

- 用例 24 例、断言 88 条全部现算执行：本代模块=D72_AW_RAIR 批次=D72-F5-final-recover 用例=24 断言=88 HELD=24 DRIFT=0 NOT_RUN=0 UNKNOWN=0
- 两轮独立回放（同进程内二次装配）摘要串逐字相同：`D72-R01=HELD=3/D72-R02=HELD=3/D72-R03=HELD=3/D72-R04=HELD=4/D72-R05=HELD=3/D72-R06=HELD=3/D72-R07=HELD=3/D72-R08=HELD=3/D72-R09=HELD=4/D72-R10=HELD=3/D72-R11=HELD=3/D72-R12=HELD=4/D72-R13=HELD=3/D72-R14=HELD=4/D72-R15=HELD=5/D72-R16=HELD=4/D72-R17=HELD=4/D72-R18=HELD=4/D72-R19=HELD=5/D72-R20=HELD=5/D72-R21=HELD=4/D72-R22=HELD=4/D72-R23=HELD=3/D72-R24=HELD=4/`
- 重启等价口径：本代以<b>再次装配判定件与账册</b>为新进程语义（判定无内存态）。两条轴分开外显，不得互相冒充——① 真库臂（uk 真拦、重放返零、跨实例读同形）：已执行（证据件批次 `D72-F5-final`，RB 实测行 13 条，含 RB-9 清理对账）；② 真 JVM 重启臂（容器重建）：NOT RUN，仅以 ① 的 RB-2 等价替代，据此不得写「真重启已验」
- 零新增调度器与零消息队列：本包源码剥注释后零 `@Scheduled`／`@Async`／`amqp`／`kafka`／手工线程命中（RS-3b 现扫）

## 2. 可恢复节点目录（现读契约，逐枚有恢复入口与库面兜底）

| 位序节点 | 题名 | 可重放 | 幂等键字段 | 自动重试面 | 恢复入口 | 库面兜底 |
|---|---|---|---|---|---|---|
| N1 `AUTHZ` | 鉴权（服务端可信身份与角色闸） | 可重放 | 无键 | 不自动重试 | `RecoveryPolicy#standard` | `无` |
| N2 `CLASSIFY` | 问题分类（事实抽取＋澄清判定＋工单分类候选） | 可重放 | 无键 | 不自动重试 | `RecoveryPolicy#standard` | `无` |
| N3 `CONTEXT_LOAD` | 上下文装载（模板解析＋会话绑定＋轮次落库） | **不可重放** | 无键 | 不自动重试 | `ExecutionRecoveryService#recoverStale` | `uk_session_sequence` |
| N4 `RETRIEVE` | 证据检索（召回＋充分性评估门禁） | 可重放 | 无键 | [RATE_LIMITED, TIMEOUT, UPSTREAM_ERROR] | `RecoveryPolicy#decide` | `无` |
| N5 `RISK_GATE` | 风险判断（风险档×副作用×预算×越权四闸合取） | 可重放 | 无键 | 不自动重试 | `RecoveryPolicy#standard` | `无` |
| N6 `EMIT` | 回答或工单草稿（生成＋生成后校验／受控写草稿） | 可重放 | draftId | [TIMEOUT, UPSTREAM_ERROR] | `WorkflowRecoveryController#execute` | `uk_two_ticket_draft_key` |
| N7 `APPROVAL` | 审批（人工裁决＋幂等重放＋审计链） | 可重放 | tenantId／draftId／idempotencyKey | [DUPLICATE] | `ApprovalResumeOutbox#submit` | `uk_two_ticket_approval_key` |
| N8 `AUDIT` | 审计落账（链路终态与节点轨迹入账） | **不可重放** | 无键 | 不自动重试 | `ResumeDispatcher#dispatch` | `uk_two_workflow_run_id` |

- 目录行数＝契约行数＝节点枚数＝8（三方现算同值，口径：`WorkflowContracts#size`／`WorkflowNode#values`）
- 不可重放节点=[CONTEXT_LOAD, AUDIT]；有写侧节点=[CONTEXT_LOAD, EMIT, APPROVAL, AUDIT]；声明自动重试节点=[RETRIEVE, EMIT, APPROVAL]
- 库面兜底去重=4 枚：`uk_session_sequence`,`uk_two_ticket_approval_key`,`uk_two_ticket_draft_key`,`uk_two_workflow_run_id`

## 3. 用例清单与逐例实值

| 用例 | 故障轴 | 题名 | 执行位点 | 期望结论 | 判定 | 实值（含分母与期望探针） |
|---|---|---|---|---|---|---|
| D72-R01 | PROCESS_RESTART | 目录重建等价（二次装配＝新进程语义） | `RecoverableNodeCatalog#machineCodes` | `RG_CATALOG_EQ` | HELD | AUTHZ|1|SAFE|0|0|com.zl.d72.workflow.failure.RecoveryPolicy#standard|-;CLASSIFY|2|SAFE|0|0|com.zl.d72.workflow.failure.RecoveryPolicy#standard|-;CONTEXT_LOAD|3|UNSAFE|0|0|com.zl.d72.workflow.execution.ExecutionRecoveryService#recoverStale|uk_session_sequence;RETRIEVE|4|SAFE|0|3|com.zl.d72.workflow.failure.RecoveryPolicy#decide|-;RISK_GATE|5|SAFE|0|0|com.zl.d72.workflow.failure.RecoveryPolicy#standard|-;EMIT|6|SAFE|1|2|com.zl.d72.workflow.failure.WorkflowRecoveryController#execute|uk_two_ticket_draft_key;APPROVAL|7|SAFE|3|1|com.zl.d72.workflow.resume.ApprovalResumeOutbox#submit|uk_two_ticket_approval_key;AUDIT|8|UNSAFE|0|0|com.zl.d72.workflow.resume.ResumeDispatcher#dispatch|uk_two_workflow_run_id　[3/3 已执行｜期望=NA(自标记号)] |
| D72-R02 | PROCESS_RESTART | 恢复判定与实例无关（判定件双实例同判） | `RecoveryPolicy#decide` | `RETRY_REDRIVE` | HELD | RETRY_REDRIVE|REDRIVE_ALLOWED|RUNNING　[3/3 已执行｜期望=HIT] |
| D72-R03 | PROCESS_RESTART | 链尝试账册跨实例读同形 | `ChainAttemptLedger.InMemory#findByChainId` | `RG_LEDGER_EQ` | HELD | 1:TOOL_TIMEOUT:RETRY_REDRIVE:RUNNING/2:TOOL_UPSTREAM_ERROR:TERMINATE:FAILED/　[3/3 已执行｜期望=NA(自标记号)] |
| D72-R04 | PROCESS_RESTART | 退避排程只依赖时钟入参（禁组件自取时间） | `ResumeTaskPolicy#nextAttemptAt` | `RG_BACKOFF_EQ` | HELD | 2026-12-25T12:02　[4/4 已执行｜期望=NA(自标记号)] |
| D72-R05 | PROCESS_RESTART | 恢复入口是显式调用而非静默调度 | `ResumeDispatcher#dispatchDue` | `RG_NO_SCHEDULER` | HELD | NONE　[3/3 已执行｜期望=NA(自标记号)] |
| D72-R06 | PROCESS_RESTART | 无失败不空转（恢复判定不吞状态） | `RecoveryContext#noFailure` | `NO_FAILURE` | HELD | NO_FAILURE　[3/3 已执行｜期望=HIT] |
| D72-R07 | DUPLICATE_EVENT | 事件键同轴重放同值（幂等锚点） | `WorkflowStateEventPolicy#keyOf` | `RG_KEY_DETERMINISTIC` | HELD | WS-edae8211830cfaa449fe4cb3634a2a82　[3/3 已执行｜期望=NA(自标记号)] |
| D72-R08 | DUPLICATE_EVENT | 步序入键使同边不同步可分辨 | `WorkflowStateEventPolicy#keyOf` | `RG_KEY_DISTINCT` | HELD | distinct　[3/3 已执行｜期望=NA(自标记号)] |
| D72-R09 | DUPLICATE_EVENT | 草稿键同窗口重放同值 | `TicketDraftIdempotencyPolicy#keyOf` | `RG_KEY_DETERMINISTIC` | HELD | DR-a7018f672be511dc4e4ea17c67335340　[4/4 已执行｜期望=NA(自标记号)] |
| D72-R10 | DUPLICATE_EVENT | 重复尝试同结论幂等入账 | `ChainAttemptLedger.InMemory#append` | `RG_APPEND_ZERO` | HELD | 1+0　[3/3 已执行｜期望=NA(自标记号)] |
| D72-R11 | DUPLICATE_EVENT | 跳号入账被拒（禁伪造进度） | `ChainAttemptLedger.InMemory#append` | `WF_ATTEMPT_REJECT_GAP` | HELD | WF_ATTEMPT_REJECT_GAP: chain=WFC-a529375527776908a4f2b61b50cc536f 期望尝试号 2，实=6（尝试号必须连续，跳号＝伪造进度）　[3/3 已执行｜期望=HIT] |
| D72-R12 | DUPLICATE_EVENT | 库面 run 轴唯一是最终兜底 | `IdempotencyKeyLedger#dbUkNames` | `uk_two_workflow_state_run` | HELD | uk_two_workflow_state_run∈轴册=true　[4/4 已执行｜期望=HIT] |
| D72-R13 | DATABASE_TIMEOUT | 库访问异常归为可重试（瞬时故障） | `ResumeTaskPolicy#kindOf` | `RUNTIME_FAILURE` | HELD | RUNTIME_FAILURE　[3/3 已执行｜期望=HIT] |
| D72-R14 | DATABASE_TIMEOUT | 瞬时族处置为 RETRY 且阶梯严格递增 | `ResumeTaskPolicy#dispositionOf` | `RETRY` | HELD | RETRY　[4/4 已执行｜期望=HIT] |
| D72-R15 | DATABASE_TIMEOUT | 达上限即终止（禁无限循环） | `ResumeTaskPolicy#exhausted` | `TERMINATE` | HELD | TERMINATE　[5/5 已执行｜期望=HIT] |
| D72-R16 | DATABASE_TIMEOUT | 链级重驱超上限被硬拦 | `LoopGuard#assertWithinCap` | `WF_LOOP_GUARD_TRIP` | HELD | WF_LOOP_GUARD_TRIP: chainId 轴尝试号 3 超过允许 run 数 2（首跑 1＋重驱 1）——重驱预算已尽，必须终止而非继续循环　[4/4 已执行｜期望=HIT] |
| D72-R17 | DATABASE_TIMEOUT | 瞬态码表外一律不重驱（fail-closed） | `RecoveryPolicy#kindOf` | `RG_UNMAPPED_NO_REDRIVE` | HELD | 3　[4/4 已执行｜期望=NA(自标记号)] |
| D72-R18 | APPROVAL_WRITEBACK | 恢复任务键三轴确定性 | `ResumeTaskPolicy#taskKeyOf` | `RG_KEY_DETERMINISTIC` | HELD | ART-de67b06ee28b0138392eb35919d4f731　[4/4 已执行｜期望=NA(自标记号)] |
| D72-R19 | APPROVAL_WRITEBACK | 终态无出边（回写重放不再推进） | `ResumeTaskStatus#legalSuccessors` | `RG_TERMINAL_NO_EDGE` | HELD | 2　[5/5 已执行｜期望=NA(自标记号)] |
| D72-R20 | APPROVAL_WRITEBACK | 非法迁移被闸拒（与 CAS 判负同轴） | `ResumeTaskStatus#isLegal` | `RG_ILLEGAL_REJECTED` | HELD | true　[5/5 已执行｜期望=NA(自标记号)] |
| D72-R21 | APPROVAL_WRITEBACK | 唯一键冲突归状态冲突（不重试） | `ResumeTaskPolicy#kindOf` | `STATE_CONFLICT` | HELD | STATE_CONFLICT　[4/4 已执行｜期望=HIT] |
| D72-R22 | TOOL_DUPLICATE_RESPONSE | 审批键同键同载荷重放同值 | `TicketApprovalIdempotencyPolicy#keyOf` | `RG_KEY_DETERMINISTIC` | HELD | AP-17c1a132ea6d4648a37640f4b184243e　[4/4 已执行｜期望=NA(自标记号)] |
| D72-R23 | TOOL_DUPLICATE_RESPONSE | 审批键异裁决异值（冲突面可分辨） | `TicketApprovalIdempotencyPolicy#keyOf` | `RG_KEY_DISTINCT` | HELD | distinct　[3/3 已执行｜期望=NA(自标记号)] |
| D72-R24 | TOOL_DUPLICATE_RESPONSE | DUPLICATE 是审批节点唯一可自动重试种类 | `WorkflowContracts#of` | `RG_RETRYABLE_ON_CLOSED` | HELD | [DUPLICATE]　[4/4 已执行｜期望=NA(自标记号)] |

## 4. 分轴计数（现算）

| 故障轴 | 中文题名 | 用例数 | 在册锚点 |
|---|---|---|---|
| `PROCESS_RESTART` | 进程重启 | 6 | `com.zl.d72.workflow.execution.ExecutionRecoveryService#recoverStale` |
| `DUPLICATE_EVENT` | 重复事件 | 6 | `com.zl.d72.workflow.state.WorkflowStateEventPolicy#keyOf` |
| `DATABASE_TIMEOUT` | 数据库超时 | 5 | `com.zl.d72.workflow.resume.ResumeTaskPolicy#kindOf` |
| `APPROVAL_WRITEBACK` | 审批回写 | 4 | `com.zl.d72.workflow.resume.ApprovalResumeOutbox#submit` |
| `TOOL_DUPLICATE_RESPONSE` | 工具重复响应 | 3 | `com.zl.d72.tool.ToolFailureKind#DUPLICATE` |

## 5. 断言明细（全量 88 条，不抽样）

| 断言 | 判定 | 期望 | 实值 | 判定权威 |
|---|---|---|---|---|
| D72-R01 | `R01-装配两次同码` | HELD | AUTHZ\|1\|SAFE\|0\|0\|com.zl.d72.workflow.failure.RecoveryPolicy#standard\|-;CLASSIFY\|2\|SAFE\|0\|0\|com.zl.d72.workflow.failure.RecoveryPolicy#standard\|-;CONTEXT_LOAD\|3\|UNS… | AUTHZ\|1\|SAFE\|0\|0\|com.zl.d72.workflow.failure.RecoveryPolicy#standard\|-;CLASSIFY\|2\|SAFE\|0\|0\|com.zl.d72.workflow.failure.RecoveryPolicy#standard\|-;CONTEXT_LOAD\|3\|UNS… | RecoverableNodeCatalog#machineCodes |
| D72-R01 | `R01-行数与契约同值` | HELD | 8 | 8 | WorkflowContracts#size |
| D72-R01 | `R01-一致性自证轴数` | HELD | 6 | 6 | RecoverableNodeCatalog#assertConsistent |
| D72-R02 | `R02-双实例判定同码` | HELD | RETRY_REDRIVE\|REDRIVE_ALLOWED\|RUNNING | RETRY_REDRIVE\|REDRIVE_ALLOWED\|RUNNING | RecoveryPolicy#decide |
| D72-R02 | `R02-瞬态码在可重放节点上放行重驱` | HELD | RETRY_REDRIVE | RETRY_REDRIVE\|REDRIVE_ALLOWED\|RUNNING | RecoveryDecision#permitsRedrive |
| D72-R02 | `R02-含不可重放前缀即判写前缀闸` | HELD | BLOCKED_BY_WRITE_PREFIX | BLOCKED_BY_WRITE_PREFIX | RecoveryPolicy#decide |
| D72-R03 | `R03-两次读取同序同行` | HELD | 1:TOOL_TIMEOUT:RETRY_REDRIVE:RUNNING/2:TOOL_UPSTREAM_ERROR:TERMINATE:FAILED/ | 1:TOOL_TIMEOUT:RETRY_REDRIVE:RUNNING/2:TOOL_UPSTREAM_ERROR:TERMINATE:FAILED/ | ChainAttemptLedger#findByChainId |
| D72-R03 | `R03-两行各自入账` | HELD | 1+1 | 1+1 | ChainAttemptLedger#append |
| D72-R03 | `R03-尝试计数与行数一致` | HELD | 2 | 2 | ChainAttemptLedger#attemptsOf |
| D72-R04 | `R04-同入参同排程` | HELD | 2026-12-25T12:02 | 2026-12-25T12:02 | ResumeTaskPolicy#nextAttemptAt |
| D72-R04 | `R04-第二档等于在册阶梯` | HELD | 120000 | 120000 | ResumeTaskPolicy#backoffMillis |
| D72-R04 | `R04-越界取末档不抛` | HELD | 600000 | 600000 | ResumeTaskPolicy#backoffMillis |
| D72-R04 | `R04-租约回收排程不叠加阶梯` | HELD | 30000 | 30000 | ResumeTaskPolicy#reclaimNextAttemptAt |
| D72-R05 | `R05-本包零调度注解` | HELD | NONE | NONE | RegressReplayRunner#scanScheduling |
| D72-R05 | `R05-在册恢复入口可反射定位（dispatchDue＋reclaimStale）` | HELD | 2 | 2 | ResumeDispatcher#dispatchDue |
| D72-R05 | `R05-状态轨收口入口可反射定位` | HELD | 2 | 2 | ExecutionRecoveryService#recoverStale |
| D72-R06 | `R06-理由为 NO_FAILURE` | HELD | NO_FAILURE | NO_FAILURE | RecoveryPolicy#decide |
| D72-R06 | `R06-处置为以既有产出收口` | HELD | CLOSE_WITH_ANSWER | CLOSE_WITH_ANSWER | RecoveryDisposition#name |
| D72-R06 | `R06-不放行重驱` | HELD | false | false | RecoveryDecision#permitsRedrive |
| D72-R07 | `R07-同六轴同键` | HELD | WS-edae8211830cfaa449fe4cb3634a2a82 | WS-edae8211830cfaa449fe4cb3634a2a82 | WorkflowStateEventPolicy#keyOf |
| D72-R07 | `R07-合在册形态` | HELD | true | true | WorkflowStateEventPolicy#isValidKey |
| D72-R07 | `R07-与键轴册样本同值` | HELD | WS-edae8211830cfaa449fe4cb3634a2a82 | WS-edae8211830cfaa449fe4cb3634a2a82 | IdempotencyKeyLedger#stableSamples |
| D72-R08 | `R08-步序异则键异` | HELD | distinct | distinct | WorkflowStateEventPolicy#keyOf |
| D72-R08 | `R08-两键均合形态` | HELD | true | true | WorkflowStateEventPolicy#isValidKey |
| D72-R08 | `R08-裸散列运行标识被在册闸拒` | HELD | 抛含 WF_STATE_REJECT_ILLEGAL_TRANSITION | WF_STATE_REJECT_ILLEGAL_TRANSITION: runId 形态非法，应为 ^WFS-[0-9a-f]{32}$ | WorkflowStateEventPolicy#requireValidRunId |
| D72-R09 | `R09-同五轴同键` | HELD | DR-a7018f672be511dc4e4ea17c67335340 | DR-a7018f672be511dc4e4ea17c67335340 | TicketDraftIdempotencyPolicy#keyOf |
| D72-R09 | `R09-draftId 与键同值` | HELD | DR-a7018f672be511dc4e4ea17c67335340 | DR-a7018f672be511dc4e4ea17c67335340 | TicketDraftIdempotencyPolicy#draftIdOf |
| D72-R09 | `R09-窗口滑动则键变` | HELD | distinct | distinct | TicketDraftIdempotencyPolicy#bucketOf |
| D72-R09 | `R09-越字符集设备标识被拒` | HELD | 抛含 轴字段非法 | 轴字段非法（禁空值/禁 \| 注入/禁超列宽）: deviceIdentifier | TicketDraftIdempotencyPolicy#keyOf |
| D72-R10 | `R10-首写一行重放零行` | HELD | 1+0 | 1+0 | ChainAttemptLedger#append |
| D72-R10 | `R10-重放后行数不变` | HELD | 1 | 1 | ChainAttemptLedger#attemptsOf |
| D72-R10 | `R10-同尝试号异结论被拒` | HELD | 抛含 WF_ATTEMPT_REJECT_REROLL | WF_ATTEMPT_REJECT_REROLL: chain=WFC-a529375527776908a4f2b61b50cc536f 尝试号 1 已存在且结论不同——同一次尝试出现两种判定，说明恢复层有隐藏可变态 | ChainAttemptLedger#append |
| D72-R11 | `R11-跳号即拒` | HELD | 抛含 WF_ATTEMPT_REJECT_GAP | WF_ATTEMPT_REJECT_GAP: chain=WFC-a529375527776908a4f2b61b50cc536f 期望尝试号 2，实=6（尝试号必须连续，跳号＝伪造进度） | ChainAttemptLedger#append |
| D72-R11 | `R11-越上限 run 数被在册判据认定超限` | HELD | true | true | LoopGuard#runCountExceeded |
| D72-R11 | `R11-首跑不判超限` | HELD | false | false | LoopGuard#runCountExceeded |
| D72-R12 | `R12-状态轨兜底在轴册内` | HELD | 在册含唯一键 | uk_two_workflow_state_run∈轴册=true | IdempotencyKeyLedger#dbUkNames |
| D72-R12 | `R12-两集同名兜底枚数` | HELD | 3 | 3 | IdempotencyKeyLedger#dbUkNames∩RecoverableNodeCatalog#dbGuards |
| D72-R12 | `R12-目录兜底去重枚数` | HELD | 4 | 4 | RecoverableNodeCatalog#dbGuards |
| D72-R12 | `R12-非键轴兜底恰为会话轮次序` | HELD | [uk_session_sequence] | [uk_session_sequence] | RecoverableNodeCatalog#anchor |
| D72-R13 | `R13-查询超时归瞬时` | HELD | RUNTIME_FAILURE | RUNTIME_FAILURE | ResumeTaskPolicy#kindOf |
| D72-R13 | `R13-库访问基类同样归瞬时` | HELD | RUNTIME_FAILURE | RUNTIME_FAILURE | ResumeTaskPolicy#kindOf |
| D72-R13 | `R13-空失败保守判业务拒绝` | HELD | BUSINESS_REJECT | BUSINESS_REJECT | ResumeTaskPolicy#kindOf |
| D72-R14 | `R14-瞬时族处置 RETRY` | HELD | RETRY | RETRY | ResumeTaskPolicy#dispositionOf |
| D72-R14 | `R14-阶梯严格递增` | HELD | true | true | ResumeTaskPolicy#BACKOFF_LADDER_MILLIS |
| D72-R14 | `R14-阶梯档数覆盖默认上限` | HELD | true | true | ResumeTaskPolicy#DEFAULT_MAX_ATTEMPTS |
| D72-R14 | `R14-封闭集自证不抛` | HELD | OK | OK | ResumeTaskPolicy#assertClosedSet |
| D72-R15 | `R15-达上限即终止` | HELD | TERMINATE | TERMINATE | ResumeTaskPolicy#exhausted |
| D72-R15 | `R15-循环次数等于默认上限` | HELD | 3 | 3 | ResumeTaskPolicy#DEFAULT_MAX_ATTEMPTS |
| D72-R15 | `R15-未触保险上限` | HELD | true | true | RegressReplayRunner#SIMULATION_STEP_GUARD |
| D72-R15 | `R15-零上限被拒` | HELD | 抛含 RS_REJECT_MAX_ATTEMPTS_RANGE | RS_REJECT_MAX_ATTEMPTS_RANGE: 上限应属 1..9（实测=0） | ResumeTaskPolicy#requireMaxAttempts |
| D72-R15 | `R15-超硬边界上限被拒` | HELD | 抛含 RS_REJECT_MAX_ATTEMPTS_RANGE | RS_REJECT_MAX_ATTEMPTS_RANGE: 上限应属 1..9（实测=10） | ResumeTaskStatus#MAX_ATTEMPTS_LIMIT |
| D72-R16 | `R16-越上限抛硬拦码` | HELD | 抛含 WF_LOOP_GUARD_TRIP | WF_LOOP_GUARD_TRIP: chainId 轴尝试号 3 超过允许 run 数 2（首跑 1＋重驱 1）——重驱预算已尽，必须终止而非继续循环 | LoopGuard#assertWithinCap |
| D72-R16 | `R16-允许范围内不抛` | HELD | OK | OK | LoopGuard#assertWithinCap |
| D72-R16 | `R16-链步上界＝节点数×允许run数` | HELD | 16 | 16 | LoopGuard#chainStepUpperBound |
| D72-R16 | `R16-越界上限值被拒` | HELD | 抛含 WF_LOOP_GUARD_CAP_RANGE | WF_LOOP_GUARD_CAP_RANGE: 重驱上限必须在 [0,2]（实=3） | LoopGuard#validateCap |
| D72-R17 | `R17-在册瞬态码数与映射表同值` | HELD | 3 | 3 | RecoveryPolicy#mappedCodeCount |
| D72-R17 | `R17-表外码不放行重驱` | HELD | false | false | RecoveryDecision#permitsRedrive |
| D72-R17 | `R17-空证据理由为受控收口` | HELD | FALLBACK_BY_EMPTY_EVIDENCE | FALLBACK_BY_EMPTY_EVIDENCE | RecoveryReason#name |
| D72-R17 | `R17-不可重放节点上的失败不自动重试` | HELD | TERMINATE | TERMINATE | RecoveryDisposition#name |
| D72-R18 | `R18-同三轴同键` | HELD | ART-de67b06ee28b0138392eb35919d4f731 | ART-de67b06ee28b0138392eb35919d4f731 | ResumeTaskPolicy#taskKeyOf |
| D72-R18 | `R18-合在册任务键形态` | HELD | true | true | ResumeTaskPolicy#isTaskKey |
| D72-R18 | `R18-轴含分隔符被拒` | HELD | 抛含 RS_REJECT_AXIS_FORM | RS_REJECT_AXIS_FORM: tenantId 含幂等分隔符即歧义键（禁入键轴） | ResumeTaskPolicy#taskKeyOf |
| D72-R18 | `R18-审批标识异则任务键异` | HELD | distinct | distinct | ResumeTaskPolicy#taskKeyOf |
| D72-R19 | `R19-终态枚数现算` | HELD | 2 | 2 | ResumeTaskStatus#terminal |
| D72-R19 | `R19-非终态枚数现算` | HELD | 3 | 3 | ResumeTaskStatus#terminal |
| D72-R19 | `R19-成功态无后继` | HELD | [] | [] | ResumeTaskStatus#legalSuccessors |
| D72-R19 | `R19-终止态无后继` | HELD | [] | [] | ResumeTaskStatus#legalSuccessors |
| D72-R19 | `R19-边数与在册宽度同值` | HELD | 7 | 7 | ResumeTaskStatus#edges |
| D72-R20 | `R20-待处理→处理中合法` | HELD | true | true | ResumeTaskStatus#isLegal |
| D72-R20 | `R20-待处理直接成功非法` | HELD | false | false | ResumeTaskStatus#isLegal |
| D72-R20 | `R20-待处理可直落终止（在册快速失败边）` | HELD | true | true | ResumeTaskStatus#isLegal |
| D72-R20 | `R20-终态逆向非法` | HELD | false | false | ResumeTaskStatus#isLegal |
| D72-R20 | `R20-跳过处理态直接成功被硬拦` | HELD | 抛含 RS_REJECT_EDGE_ILLEGAL | RS_REJECT_EDGE_ILLEGAL: 恢复任务态迁移不合法（PENDING→SUCCEEDED），禁绕过状态机推进 | ResumeTaskStatus#assertLegal |
| D72-R21 | `R21-唯一键冲突归状态冲突` | HELD | STATE_CONFLICT | STATE_CONFLICT | ResumeTaskPolicy#kindOf |
| D72-R21 | `R21-该族处置为终止` | HELD | TERMINATE | TERMINATE | ResumeTaskPolicy#dispositionOf |
| D72-R21 | `R21-安全摘要零堆栈零原文` | HELD | true | true | ResumeTaskPolicy#summaryOf |
| D72-R21 | `R21-封闭码长度受列宽约束` | HELD | true | true | ResumeTaskPolicy#codeOf |
| D72-R22 | `R22-同四轴同键` | HELD | AP-17c1a132ea6d4648a37640f4b184243e | AP-17c1a132ea6d4648a37640f4b184243e | TicketApprovalIdempotencyPolicy#keyOf |
| D72-R22 | `R22-approvalId 与键同值` | HELD | AP-17c1a132ea6d4648a37640f4b184243e | AP-17c1a132ea6d4648a37640f4b184243e | TicketApprovalIdempotencyPolicy#approvalIdOf |
| D72-R22 | `R22-与键轴册样本同值` | HELD | AP-17c1a132ea6d4648a37640f4b184243e | AP-17c1a132ea6d4648a37640f4b184243e | IdempotencyKeyLedger#stableSamples |
| D72-R22 | `R22-裸散列键形态越界即拒推导` | HELD | 抛含 审批键形态非法 | 审批键形态非法，禁推导 approvalId: ed319fed2db0…(len=64) | TicketApprovalIdempotencyPolicy#approvalIdOf |
| D72-R23 | `R23-异裁决异键` | HELD | distinct | distinct | TicketApprovalIdempotencyPolicy#keyOf |
| D72-R23 | `R23-非终态裁决入键被拒` | HELD | 抛含 decision 轴非法 | decision 轴非法（仅 APPROVED/REJECTED 可入键） | TicketApprovalIdempotencyPolicy#keyOf |
| D72-R23 | `R23-键轴册样本合本轴形态` | HELD | true | true | IdempotencyKeyLedger#of |
| D72-R24 | `R24-审批节点重试面恰为 DUPLICATE` | HELD | [DUPLICATE] | [DUPLICATE] | WorkflowContracts#of |
| D72-R24 | `R24-其余节点均不含 DUPLICATE` | HELD | [] | [] | WorkflowContracts#all |
| D72-R24 | `R24-目录行重试面与契约同值` | HELD | true | true | RecoverableNodeCatalog#of |
| D72-R24 | `R24-TOOL_DUPLICATE 故障轴锚在册枚上` | HELD | ToolFailureKind#DUPLICATE | ToolFailureKind#DUPLICATE | RegressFaultKind#authority |

## 6. 五闸判定序（在册件原文口径，本代零改判据）

1. 闸 0 失败码可映射性（表外即终止，fail-closed）；2. 闸 1 节点契约 `retryableOn`；3. 闸 2 节点自身 `replaySafe`；4. 闸 3 失败前缀含不可重放节点即判写前缀；5. 闸 4 重驱上限；6. 闸 5 链墙钟预算。全过才产 `RETRY_REDRIVE`。
- 本代实测：在册映射瞬态码 3 枚；重驱上限 1 次（允许 run 2）；链步上界 16 步＝节点枚 8 × 允许 run 数（硬天花板 64）

## 7. 未验证项

- 真 JVM 重启臂（容器重建）：NOT RUN——本代只做「第二次装配同一批在册判定件与账册」的等价替代，同库同表不同装配，不等于跨进程状态真的被重建过
- 真库臂（库面唯一键冲突行为、跨实例读同形、跳号与上限双闸、零 DDL 对账）：已执行（证据件批次 `D72-F5-final`，RB 实测行 13 条，含 RB-9 清理对账）
- 库面唯一键的实际冲突行为：见 `db/boot-regress-replay.md`（门控同件）
- 本代零 DDL：目录与轴册登记的 uk 名全部来自 DDL 现扫（RS-4a），未新增任何库对象
