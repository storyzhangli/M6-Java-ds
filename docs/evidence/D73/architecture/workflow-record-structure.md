# D73 交付物①｜工作流记录结构（现算）

- 生成器：`ExecutionDeliverablesTest#EX-01`（本件不得手工誊写，重跑即覆盖）
- 批次 ID：`D73-R1-F5-final`
- 主题：执行记录与持久化状态——把「一条工作流执行」的四轴合成一个可判定、可重放、可跨轨对账的不可变聚合
- 承载面：三轨在册表（零新表，DEC-01 甲）＋ 新子包 `com.zl.d73.workflow.execution`（DEC-02 甲）

## 一、包件清单（现扫文件与行数）

| 件 | 角色 | 行数 | 字节 |
|---|---|---|---|
| `ExecutionRecord.java` | 四轴不可变聚合＋判定序＋三轨差异清单 | 432 | 18212 |
| `ExecutionRecordRepository.java` | 只读端口（五法封闭面） | 74 | 3624 |
| `ExecutionRecoveryConfiguration.java` | 灰度装配（缺键即关，无调度无钩子） | 112 | 6449 |
| `ExecutionRecoveryService.java` | 陈旧行单写收口编排（四类结局） | 235 | 12251 |
| `ExecutionScanOutcome.java` | 一轮扫描／恢复的计数快照（自洽核验） | 149 | 7338 |
| `ExecutionVerdict.java` | 六值判定封闭集（唯一机读结论轴） | 88 | 4797 |
| `MybatisExecutionRecordRepository.java` | 三轨装配实现（3 次查询，零写面） | 192 | 9332 |
| 合计 | 7 件 | 1282 行 | 62003 字节 |

## 二、端口方法面（反射现算）

- `ExecutionRecordRepository#METHOD_SURFACE` = [countOpen, scanOpen, readStateRow, findByRunId, staleMillis]（5 法，封闭集）
- 写面：端口与实现件均无 `insert*／update*／delete*／save*`（唯一写入口仍是 D65 冻结端口 `WorkflowStateRepository#advanceCas`，DEC-03 甲）
- 实现件三轨取数＝**3 次查询**（状态谓词扫 1 次＋步序轴 `IN` 批补 1 次＋运行台账轴 `IN` 批补 1 次），禁逐行 N+1

## 三、记录轴 → 库列映射（逐轴现算）

- 轴枚数＝`ExecutionRecord.axisCount()` 现算 = 25（反射实例字段，排除静态与合成位）
- 映射规则：字段名驼峰转下划线后命中哪张在册表的列集，即记为该表列，在册列注释一并回读；三轨皆不命中即「派生轴」（本包现算，不落库）
- 同名不同义处已显式排除：`verdict` 与 `two_workflow_run.verdict` 列同名，但前者是本代六值判定、后者是 D64 在册对外结论轴，二者不得互推

| 记录轴 | 来源 | 在册列注释／派生说明 |
|---|---|---|
| `runId` | two_workflow_state.run_id | WFS- + 32 hex；与 two_workflow_run.run_id 同轴不同表（台账＝历史，本表＝当前位） |
| `tenantId` | two_workflow_state.tenant_id | 服务端 AuthContext，禁自报；夹具行以 two-fixture- 打头 |
| `userId` | two_workflow_state.user_id | 同上 |
| `sessionId` | two_workflow_state.session_id | 会话关联，真名对齐 chat_session.session_id；无会话写空串（禁「无」/NA） |
| `draftId` | two_workflow_state.draft_id | 工单草稿关联，形态 ^DR-[0-9a-f]{32}$ 或空串；禁名称相似的列替代（DEC-04 甲） |
| `traceId` | two_workflow_state.trace_id | 与工具台账 21 列 trace_id 同轴，供图↔台账↔状态三轨互检 |
| `state` | two_workflow_state.state | WorkflowRunState 枚举名（8 值封闭，第三轴，与 verdict/stage 正交） |
| `currentNode` | two_workflow_state.current_node | WorkflowNode 枚举名（8 值封闭）；与 step_seq 双列互检 |
| `stepSeq` | two_workflow_state.step_seq | 步序号，>=1 且严格递增；自环靠它区分「推进」与「重放」（DEC-09 甲） |
| `version` | two_workflow_state.version | 乐观锁，初值 0，每次 CAS +1；判定形制复用 claimForProcessing 先例（DEC-05 甲） |
| `lastEventKey` | two_workflow_state.last_event_key | 幂等事件键 WS- + sha256 前 32；同键同载荷即 reused（DEC-06 甲） |
| `errorCode` | two_workflow_state.error_code | WorkflowFailureCode 枚举名；无失败写空串；进入 FAILED 必须非空（R5） |
| `errorSummary` | two_workflow_state.error_summary | 脱敏＋截断的错误摘要（DEC-07 甲，上限对齐 COMMENT_MAX_LENGTH 先例）；禁 Prompt 原文（R6） |
| `startedAt` | two_workflow_state.started_at | 建行时刻（调用方时钟，入参注入，可重放） |
| `updatedAt` | two_workflow_state.updated_at | 末次推进时刻；本表允许改写——这是与只追加的 two_workflow_run 的关键区别（DEC-01 甲） |
| `stepCount` | 派生 | 步序轴现算（末行＝`step_seq` 最大者） |
| `lastStepNode` | 派生 | 步序轴现算（末行＝`step_seq` 最大者） |
| `lastStepSeq` | 派生 | 步序轴现算（末行＝`step_seq` 最大者） |
| `lastStepFailureCode` | 派生 | 步序轴现算（末行＝`step_seq` 最大者） |
| `runLedgerPresent` | 派生 | 运行台账轴装配标记（缺账即事实，不当错误） |
| `runTerminalNode` | 派生 | 运行台账轴装配标记（缺账即事实，不当错误） |
| `runNodeCount` | 派生 | 运行台账轴装配标记（缺账即事实，不当错误） |
| `ageMillis` | 派生 | 由注入时钟与 `updated_at` 现算（毫秒） |
| `stale` | 派生 | 由 `ageMillis` 与在册阈值现算 |
| `verdict` | 派生 | 本代六值判定（与 `two_workflow_run.verdict` 列同名不同义，后者是 D64 对外结论轴，二者禁互推） |

- 统计口径：库列轴 15 枚＋派生轴 10 枚 = 25 枚

## 四、四轴需求覆盖对照（当日需求逐条）

| 需求「保存」对象 | 在册承载 | 本代读法 | 是否新增结构 |
|---|---|---|---|
| 工作流实例 | `two_workflow_state.run_id／tenant_id／user_id／session_id／draft_id／trace_id` | `ExecutionRecord.getRunId()` 等 | 否 |
| 步骤状态 | `two_workflow_state.state／current_node／step_seq／version` ＋ `two_mainline_step.node_code／stage_code／verdict_code／failure_code` | `getState()／getCurrentNode()／getStepSeq()／getVersion()／getLastStepNode()／getLastStepSeq()／getLastStepFailureCode()` | 否 |
| 关联业务 ID | `two_workflow_state.session_id／draft_id` （形态权威＝`WorkflowStateEventPolicy` 三枚 `*_PATTERN`） | `getSessionId()／getDraftId()／associationComplete()` | 否 |
| 错误摘要 | `two_workflow_state.error_code／error_summary`（列宽 48／512，写侧已过 `requireNoSensitive` 与截断闸） | `getErrorCode()／getErrorSummary()／summaryAtColumnLimit()` | 否 |
| 终态与耗时轴（三轨对账用） | `two_workflow_run.terminal_node／node_count` | `getRunTerminalNode()／getRunNodeCount()／runLedgerPresent()` | 否 |

## 五、判定集与判定序（唯一机读结论轴）

| # | 判定 | 释义 | 可动作 |
|---|---|---|---|
| 1 | `IN_FLIGHT` | 非终态且步序未陈旧，判为在途，恢复器零动作 | 否 |
| 2 | `STALE_UNFINISHED` | 非终态且 updatedAt 超陈旧闸，执行线程已不可信，允许收口 EXPIRED | 是 |
| 3 | `ASSOCIATION_INCOMPLETE` | 非终态但会话轴与工单轴双空，记录无法关联业务对象 | 否 |
| 4 | `NODE_AXIS_DRIFT` | 状态轴当前节点与步序轴末节点不一致，仅登记差异不修数据 | 否 |
| 5 | `TERMINAL_CONSISTENT` | 终态且步序轴有痕迹，记录完整，只读回显 | 否 |
| 6 | `TERMINAL_WITHOUT_STEPS` | 终态但步序轴零行，收口无执行痕迹，账实不符 | 否 |

- 判定序（先匹配先返回）：终态（有／无步序）＞ 节点轴漂移 ＞ 陈旧未完成 ＞ 关联残缺 ＞ 在途；「陈旧」之所以排在「漂移」之后，是因为节点轴不符时把行收口成 EXPIRED 会掩盖账实不符的成因（DEC-08 甲 只报不修）。
- 唯一可动作判定 = `STALE_UNFINISHED`（现扫 `actionable()` 枚数 = 1）；其余判定只出结论不动库。

## 六、在册权威件依赖（本包零第二权威）

| 依赖件 | 借用什么 | 为什么不自建 |
|---|---|---|
| `WorkflowRunState` | 8 值封闭态＋`openStates()／terminalStates()` ＋`terminal()` | 未完成集口径的唯一权威，本包零态字面量 |
| `WorkflowStateTransitions` | `isLegal／LEGAL_EDGES`（现算 20 边） | 收口目标态合法性由矩阵判，本包不判迁移 |
| `WorkflowStateRecorder` | `eventKeyFor／summaryTruncated／NO_FAILURE／INITIAL_VERSION／INITIAL_STEP` | 事件键派生与摘要截断的唯一入口 |
| `WorkflowStateMachine` | `apply`（终态闸＋幂等判定） | 推进语义单点，本包绝不自己拼 `next` 行 |
| `WorkflowStateRepository`（D65 冻结） | `advanceCas` 唯一写入口 | DEC-03 甲：不扩既有端口，读端口另立 |
| `WorkflowStateEventPolicy` | `requireValidRunId／requireValidSessionId／requireValidDraftId／isValidKey／requireNoSensitive／SUMMARY_MAX_LENGTH=512 | 标识形态与列宽口径单源，本包零正则 |
| `ResumeTaskPolicy.CLAIM_LEASE_MILLIS` | 陈旧阈值 900000ms | 阈值单源，本包零时间字面量 |

## 七、PO 面自检（列映射前提）

- `WorkflowStatePO` 声明字段枚数（反射）= 16；`MainlineStepPO` = 14；`TwoWorkflowRunPO` = 15
- PO 仅带 `@TableName`、零 `@TableField`（现扫）⇒ 列名由驼峰转下划线隐式映射，本件的轴→列映射表按同一规则现算，与 MyBatis-Plus 默认行为同源

