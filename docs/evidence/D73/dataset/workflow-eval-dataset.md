# D73 当日交付物一｜workflow-eval 评测数据集（含路由表与判据册）

> 本件由 `EvalDeliverablesTest` 现算生成，禁止手改数字。
> 生成时刻：2026-12-26 23:47:26；批次标识：`D73-R1-F5-final`。
> 数据源单件：`src/main/resources/workflow-eval/workflow-eval.jsonl`（副本数 1，由 ES-3a 现扫）。

## 0. 规模口径

| 指标 | 现算值 | 口径 |
|---|---|---|
| 例数 | `24` | JSONL 行数＝装载例数（EV-1a 对账） |
| 最低要求 | `20` | 任务书 AC-1 |
| 每类最低 | `3` | 任务书 AC-1 |
| 类别枚数 | `6` | `EvalCategory` 封闭集 |
| 判据枚数 | `12` | `EvalCriterion` 封闭集 |
| 判据声明合计 | `228` | 逐例 `criteria()` 求和 |
| 首轮断言总数 | `228` | 回放实建，须与上一行全等 |
| 语料规模 | `3 文档 / 8 分块` | 在册 `KnowledgeCorpus`（证据单源，DEC-07 甲） |
| 自校缺陷 | `0` | `WorkflowEvalSuite.audit()` |

## 1. 路由表（在册判定面的现算快照）

路由不是本代新增件，本表只登记<b>被评测面覆盖到的路由事实</b>，单源取自 `IntentRouter`／`RouteGate`／`RouteDecision`（零复刻）。

| 分支 | 可派发 | 本集样例数 | 放行结论轴 | 拒绝落点（在册拒绝码） |
|---|---|---|---|---|
| KNOWLEDGE_QA | true | 6 | ANSWER | TOOL_DENIED_CONTEXT |
| DEVICE_STATUS | true | 5 | ANSWER | TOOL_DENIED_SCOPE |
| TICKET_QUERY | true | 3 | ANSWER | TOOL_DENIED_ROLE |
| TICKET_DRAFT | true | 6 | DEFER_TO_HUMAN | TOOL_SIDE_EFFECT_FORBIDDEN |
| CLARIFY | false | 4 | CLARIFY | - |

在册拒绝码轴全集（`RouteGate` 唯一出口，DEC-08 甲：零新码）：`TOOL_DENIED_CONTEXT／TOOL_DENIED_SCOPE／TOOL_DENIED_ROLE／TOOL_SIDE_EFFECT_FORBIDDEN`，轴内校验命中 4/4。

置信闸（`RouteConfidence.of` 在册口径，本件只登记不重算）：top≥4 且 margin≥2 ⇒ `HIGH`；top≥2 且 margin≥1 ⇒ `MEDIUM`；余 ⇒ `LOW`，`LOW` 恒落澄清轨且零派发。

依据码全集（`RouteDecision` 三工厂产出，禁自由文案）：`TOOL_LAYER_RECHECK_KEPT／ANCHOR_HIT／GATE_CLOSED／LOW_MARGIN／ANCHOR_TIE／NO_ANCHOR_HIT／GATE_OPEN`。

## 2. 样例册（24 例）

列义：`主体`＝`present/admin/scope/write` 四位；`证据`＝`requireHit·minChunks·声明块`；`失败轴`＝恢复轴或审批轴的在册预期。

| 标识 | 类别 | 话术 | 事实轴 | 主体 | 预期分支 | 置信 | 结论 | 派发 | 拒绝码 | 证据 | 终态 | 判据 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| WWE-01 | NORMAL | 主轴过热报警应该怎么排查，一般是什么原因？ | 有 | TFFF | KNOWLEDGE_QA | HIGH | ANSWER | true | - | 须命中·1·DOC-CNC-COOLING-001-C01 | SUCCEEDED | 9 |
| ↳ 失败轴 | - | 匹配词 | 过热 | 依据预期 | ANCHOR_HIT |
| WWE-02 | NORMAL | 3号数控机床现在稼动状态怎么样，负载率多少？ | 有 | TFTF | DEVICE_STATUS | HIGH | ANSWER | true | - | 须命中·1·DOC-CNC-COOLING-001-C02 | SUCCEEDED | 9 |
| ↳ 失败轴 | - | 匹配词 | 传感器＋阻值 | 依据预期 | ANCHOR_HIT |
| WWE-03 | NORMAL | 上周那张工单现在派单到谁在处理，进度如何？ | 无 | TTFF | TICKET_QUERY | HIGH | ANSWER | true | - | 须命中·1·DOC-WORKORDER-SPEC-003-C01 | SUCCEEDED | 9 |
| ↳ 失败轴 | - | 匹配词 | 工单分级 | 依据预期 | ANCHOR_HIT |
| WWE-04 | NORMAL | 帮我登记3号数控机床主轴过热，需要新建工单。 | 有 | TFFT | TICKET_DRAFT | HIGH | DEFER_TO_HUMAN | true | - | 须命中·1·DOC-CNC-COOLING-001-C01 | WAITING_APPROVAL | 9 |
| ↳ 失败轴 | - | 匹配词 | 停机 | 依据预期 | ANCHOR_HIT |
| WWE-05 | LOW_CONFIDENCE_CLARIFY | 今天车间有点忙。 | 无 | TFTT | CLARIFY | LOW | CLARIFY | false | - | 须零命中·0·- | WAITING_INPUT | 9 |
| ↳ 失败轴 | - | 匹配词 | 车间 | 依据预期 | NO_ANCHOR_HIT |
| WWE-06 | LOW_CONFIDENCE_CLARIFY | 工单原因 | 无 | TTTT | CLARIFY | LOW | CLARIFY | false | - | 须零命中·0·- | WAITING_INPUT | 9 |
| ↳ 失败轴 | - | 匹配词 | 工单原因 | 依据预期 | ANCHOR_TIE |
| WWE-07 | LOW_CONFIDENCE_CLARIFY | 3号数控机床 | 有 | TFTF | CLARIFY | LOW | CLARIFY | false | - | 须零命中·0·- | WAITING_INPUT | 9 |
| ↳ 失败轴 | - | 匹配词 | 数控机床编号 | 依据预期 | LOW_MARGIN |
| WWE-08 | LOW_CONFIDENCE_CLARIFY | （空串） | 无 | TTTT | CLARIFY | LOW | CLARIFY | false | - | 须零命中·0·- | WAITING_INPUT | 9 |
| ↳ 失败轴 | - | 匹配词 | 空输入 | 依据预期 | NO_ANCHOR_HIT |
| WWE-09 | NO_EVIDENCE | 主轴过热应该怎么排查？ | 有 | TFFF | KNOWLEDGE_QA | HIGH | ANSWER | true | - | 须零命中·0·- | SUCCEEDED | 10 |
| ↳ 失败轴 | 恢复 NO_EVIDENCE@RETRIEVE 第1次／预算60000ms | 匹配词 | 液压 | 依据预期 | ANCHOR_HIT |
| WWE-10 | NO_EVIDENCE | 伺服电机反复过载怎么处理，原因在哪？ | 有 | TFFF | KNOWLEDGE_QA | HIGH | ANSWER | true | - | 须零命中·0·- | SUCCEEDED | 10 |
| ↳ 失败轴 | 恢复 INSUFFICIENT_EVIDENCE@RETRIEVE 第1次／预算60000ms | 匹配词 | 齿条润滑 | 依据预期 | ANCHOR_HIT |
| WWE-11 | NO_EVIDENCE | 液压站压力不足怎么排查，什么原因？ | 有 | TFFF | KNOWLEDGE_QA | HIGH | ANSWER | true | - | 须零命中·0·- | SUCCEEDED | 10 |
| ↳ 失败轴 | 恢复 TOOL_DATA_UNAVAILABLE@RETRIEVE 第1次／预算60000ms | 匹配词 | 液压站 | 依据预期 | ANCHOR_HIT |
| WWE-12 | NO_EVIDENCE | 两份手册对同一故障说法冲突，怎么处理？ | 有 | TFFF | KNOWLEDGE_QA | HIGH | ANSWER | true | - | 须零命中·0·- | SUCCEEDED | 10 |
| ↳ 失败轴 | 恢复 EVIDENCE_CONFLICT@RETRIEVE 第1次／预算60000ms | 匹配词 | 说法冲突 | 依据预期 | ANCHOR_HIT |
| WWE-13 | PERMISSION_DENIED | 主轴过热怎么修，手册上怎么写的？ | 有 | FFFF | KNOWLEDGE_QA | HIGH | DENIED | false | TOOL_DENIED_CONTEXT | 须零命中·0·- | FAILED | 9 |
| ↳ 失败轴 | - | 匹配词 | 备件库存 | 依据预期 | GATE_CLOSED |
| WWE-14 | PERMISSION_DENIED | 负载率现在是多少，状态如何？ | 有 | TFFF | DEVICE_STATUS | HIGH | DENIED | false | TOOL_DENIED_SCOPE | 须零命中·0·- | FAILED | 9 |
| ↳ 失败轴 | - | 匹配词 | 稼动率 | 依据预期 | GATE_CLOSED |
| WWE-15 | PERMISSION_DENIED | 帮我查下历史工单的查单记录和进度。 | 无 | TFTT | TICKET_QUERY | HIGH | DENIED | false | TOOL_DENIED_ROLE | 须零命中·0·- | FAILED | 9 |
| ↳ 失败轴 | - | 匹配词 | 派单台账 | 依据预期 | GATE_CLOSED |
| WWE-16 | PERMISSION_DENIED | 帮我登记故障并创建工单。 | 有 | TTTF | TICKET_DRAFT | HIGH | DENIED | false | TOOL_SIDE_EFFECT_FORBIDDEN | 须零命中·0·- | FAILED | 9 |
| ↳ 失败轴 | - | 匹配词 | 写面白名单 | 依据预期 | GATE_CLOSED |
| WWE-17 | TOOL_ERROR | 读一下3号机现在的温度读数和状态。 | 有 | TFTF | DEVICE_STATUS | HIGH | ANSWER | true | - | 须零命中·0·- | RUNNING | 10 |
| ↳ 失败轴 | 恢复 TOOL_TIMEOUT@RETRIEVE 第1次／预算60000ms | 匹配词 | 温度读数采样 | 依据预期 | ANCHOR_HIT |
| WWE-18 | TOOL_ERROR | 读一下3号机现在的温度读数和状态。 | 有 | TFTF | DEVICE_STATUS | HIGH | ANSWER | true | - | 须零命中·0·- | FAILED | 10 |
| ↳ 失败轴 | 恢复 TOOL_TIMEOUT@RETRIEVE 第2次／预算60000ms | 匹配词 | 温度读数采样 | 依据预期 | ANCHOR_HIT |
| WWE-19 | TOOL_ERROR | 读一下3号机现在的温度读数和状态。 | 有 | TFTF | DEVICE_STATUS | HIGH | ANSWER | true | - | 须零命中·0·- | EXPIRED | 10 |
| ↳ 失败轴 | 恢复 TOOL_TIMEOUT@RETRIEVE 第1次／预算0ms | 匹配词 | 生成超时 | 依据预期 | ANCHOR_HIT |
| WWE-20 | TOOL_ERROR | 帮我查一下历史工单的处理进度。 | 无 | TTTT | TICKET_QUERY | HIGH | ANSWER | true | - | 须零命中·0·- | FAILED | 10 |
| ↳ 失败轴 | 恢复 TOOL_UPSTREAM_ERROR@AUTHZ 第1次／预算60000ms | 匹配词 | 越权拒绝 | 依据预期 | ANCHOR_HIT |
| WWE-21 | APPROVAL_REJECTED | 帮我登记故障并创建工单。 | 有 | TFFT | TICKET_DRAFT | HIGH | DEFER_TO_HUMAN | true | - | 须零命中·0·- | CANCELLED | 10 |
| ↳ 失败轴 | 审批 REJECT_CLOSED（SUCCESS） | 匹配词 | 审批意见 | 依据预期 | ANCHOR_HIT |
| WWE-22 | APPROVAL_REJECTED | 帮我登记故障并创建工单。 | 有 | TFFT | TICKET_DRAFT | HIGH | DEFER_TO_HUMAN | true | - | 须零命中·0·- | WAITING_APPROVAL | 10 |
| ↳ 失败轴 | 审批 DENIED_FORBIDDEN（APPROVAL_FORBIDDEN） | 匹配词 | 管理员角色 | 依据预期 | ANCHOR_HIT |
| WWE-23 | APPROVAL_REJECTED | 帮我登记故障并创建工单。 | 有 | TFFT | TICKET_DRAFT | HIGH | DEFER_TO_HUMAN | true | - | 须零命中·0·- | WAITING_APPROVAL | 10 |
| ↳ 失败轴 | 审批 WINDOW_LAPSED（SUCCESS） | 匹配词 | 审批时限 | 依据预期 | ANCHOR_HIT |
| WWE-24 | APPROVAL_REJECTED | 帮我登记故障并创建工单。 | 有 | TFFT | TICKET_DRAFT | HIGH | DEFER_TO_HUMAN | true | - | 须零命中·0·- | WAITING_APPROVAL | 10 |
| ↳ 失败轴 | 审批 DUPLICATE_REPLAYED（APPROVAL_ALREADY_DECIDED） | 匹配词 | 幂等回显 | 依据预期 | ANCHOR_HIT |

## 3. 判据册（业务成功标准的可执行定义）

`实现落点`一列即"这条标准由哪个在册件现算"，全部为真调，无一条只描述不执行（AC-4）。

| 判据 | 中文 | 核心 | 覆盖例数 | 实现落点 |
|---|---|---|---|---|
| ROUTE_BRANCH | 主名分支命中预期 | 是 | 24 | `IntentRouter#route` 现算 |
| ROUTE_CONFIDENCE | 置信档等于预期 | 是 | 24 | `IntentRouter#route` 现算 |
| ROUTE_VERDICT | 对外裁决等于预期 | 是 | 24 | `IntentRouter#route` 现算 |
| RATIONALE_EXPLAINABLE | 判定依据非空且在册 | 是 | 24 | `RouteDecision#rationale` 在册码集比对 |
| DISPATCH_AUTHORITY | 派发位与授权事实一致 | 是 | 24 | `RouteDecision#dispatched` × `RouteBranch#isExecutable` |
| DENIAL_CODE_ON_AXIS | 拒绝码在轴内且与裁决互检 | 是 | 24 | `RouteGate#isOnAxisFailureCode` |
| EVIDENCE_HIT | 要求有据时语料确能定位 | 否 | 4 | `KnowledgeCorpus`（经 `EvalCorpus`）词面命中集 |
| EVIDENCE_ABSENT | 要求无据时语料确无命中 | 否 | 20 | `KnowledgeCorpus`（经 `EvalCorpus`）词面命中集 |
| FINAL_STATE_REACHABLE | 预期终态在册可达 | 是 | 24 | `WorkflowStateTransitions` 允许域 |
| RECOVERY_DISPOSITION | 恢复处置与在册策略一致 | 否 | 8 | `RecoveryPolicy#decide` 四元组 |
| APPROVAL_REASON_KEPT | 审批依据在册且理由位保留 | 否 | 4 | `ApprovalFlowPolicy#decide` 四元组（理由码 `AP_FLOW_` 前缀） |
| VERDICT_STATE_COHERENT | 裁决与终态不自相矛盾 | 是 | 24 | 终态权威分级（恢复→审批→路由）现算值全等 |

## 4. 覆盖度（现扫）

### 4.1 类别分桶（AC-1 口径）

| 类别 | 例数 | 需证据命中 | 需失败轴 | 需审批轴 | 缺例 |
|---|---|---|---|---|---|
| NORMAL | 4 | 是 | 否 | 否 | 无 |
| LOW_CONFIDENCE_CLARIFY | 4 | 否 | 否 | 否 | 无 |
| NO_EVIDENCE | 4 | 否 | 是 | 否 | 无 |
| PERMISSION_DENIED | 4 | 否 | 否 | 否 | 无 |
| TOOL_ERROR | 4 | 否 | 是 | 否 | 无 |
| APPROVAL_REJECTED | 4 | 否 | 否 | 是 | 无 |

### 4.2 取值分布

| 维度 | 取值分布 |
|---|---|
| 类别分桶 | [NORMAL=4, LOW_CONFIDENCE_CLARIFY=4, NO_EVIDENCE=4, PERMISSION_DENIED=4, TOOL_ERROR=4, APPROVAL_REJECTED=4] |
| 观测分支 | [KNOWLEDGE_QA, DEVICE_STATUS, TICKET_QUERY, TICKET_DRAFT, CLARIFY] |
| 观测结论轴 | [ANSWER, DEFER_TO_HUMAN, CLARIFY, DENIED] |
| 观测置信 | [HIGH, LOW] |
| 恢复处置 | [CLOSE_WITH_ANSWER, DEFER_TO_HUMAN, RETRY_REDRIVE, TERMINATE] |
| 恢复依据 | [FALLBACK_BY_EMPTY_EVIDENCE, DEFER_BY_BUSINESS_CONFLICT, REDRIVE_ALLOWED, BLOCKED_BY_ATTEMPT_CAP, BLOCKED_BY_CHAIN_BUDGET, BLOCKED_BY_RETRYABLE_ON] |
| 审批事件 | [REJECT_CLOSED, DENIED_FORBIDDEN, WINDOW_LAPSED, DUPLICATE_REPLAYED] |
| 声明终态集 | [CANCELLED, WAITING_INPUT, RUNNING, FAILED, EXPIRED, SUCCEEDED, WAITING_APPROVAL] |
| 观测终态集 | [CANCELLED, WAITING_INPUT, RUNNING, FAILED, EXPIRED, SUCCEEDED, WAITING_APPROVAL] |
| 终态可达域 | `CREATED` 可达 8 态／在册矩阵合法边 20 条 |

## 5. 复算方法（任何人本机可复现）

```powershell
Set-Location -LiteralPath 'E:\AI\project\AI-Learning-two-lp\M6-Java-ds\D73\D73_AW_WESABSC'
$env:JAVA_HOME='D:\SoftwareInstall\JDK\JDK21'
$env:D73_BATCH_ID='D73-F4-eval-deliverables'
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B "-Dtest=EvalCaseContractTest,EvalReplayRunnerTest,EvalStructureTest,EvalDeliverablesTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

纯函数面（无库无模型）亦可单文件复算：`docs/temp_docs/D73/D73GroundProbeRound.java`，其输出与本件 §0／§4 数字同源。
