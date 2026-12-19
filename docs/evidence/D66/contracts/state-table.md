# D66 交付物③｜状态表（行侧账列·三轴值域·执行状态轴联动·码族，现算件）

生成时刻=2026-12-19 20:00:55　生成件=`docs/temp_docs/D66/D66Deliverables.java`　数据源＝DDL 现解析＋PO 反射＋`information_schema` 实测件交叉（`db/ddl-mainline-step.md`）　代次=`M6-Java-ds/D66`｜模块=`D66_AW_IODMP`｜包根=`com.zl.d66`

## 1. 表 `two_mainline_step`：列 ↔ PO 字段逐列对账

口径：DDL 反引号列名现解析 14 枚；`MainlineStepPO` 反射非静态字段 14 枚；真库 `information_schema.COLUMNS` 实测 14 列（逐列一致，见 `db/ddl-mainline-step.md` §3）。

| # | 列名（DDL 现解析） | 类型 | PO 字段 | 语义（本代口径） |
|---|---|---|---|---|
| 1 | `id` | BIGINT | `id` | 自增主键（库侧生成，不参与业务判等） |
| 2 | `run_id` | VARCHAR(64) | `runId` | 链标识（`WFS-` 形态，状态轴与之同源） |
| 3 | `tenant_id` | VARCHAR(64) | `tenantId` | 租户硬边界列（第 9 枚工具的唯一裁剪轴） |
| 4 | `session_id` | VARCHAR(64) | `sessionId` | 会话对账列（不参与鉴权，防「知道别人 sessionId 即读链」） |
| 5 | `trace_id` | VARCHAR(64) | `traceId` | 链路追踪列（不入事件键，同 D64/D65 纪律） |
| 6 | `step_seq` | INT | `stepSeq` | 步序（1 起；与 run_id 组成唯一键） |
| 7 | `node_code` | VARCHAR(32) | `nodeCode` | 节点轴（8 枚在册） |
| 8 | `phase_code` | VARCHAR(32) | `phaseCode` | 主链阶段轴（5 枚在册） |
| 9 | `stage_code` | VARCHAR(32) | `stageCode` | 业务阶段轴（18 枚在册） |
| 10 | `verdict_code` | VARCHAR(32) | `verdictCode` | 业务结论轴（6 枚在册） |
| 11 | `failure_code` | VARCHAR(48) | `failureCode` | 失败码（空串＝无失败；不在册即结构闸拒写） |
| 12 | `input_chars` | INT | `inputChars` | 该步入参字符数（R6：只存长度不存原文） |
| 13 | `started_at` | DATETIME(6) | `startedAt` | 步开始时刻（缺侧禁伪造） |
| 14 | `finished_at` | DATETIME(6) | `finishedAt` | 步结束时刻（缺侧 → 工具出参落 `ELAPSED_UNKNOWN`） |

两轴同值（14）；全列 NOT NULL、零 `ON UPDATE`（追加式一次写，改写即违例），COLLATE `utf8mb4_0900_ai_ci` 与库内既有 `two_` 表同形制。

索引（DDL 现解析 4 枚，另 `PRIMARY` 1 枚；`information_schema.STATISTICS` 实测同数）：`uk_two_mainline_step_run_seq`、`idx_two_mainline_step_tenant`、`idx_two_mainline_step_session`、`idx_two_mainline_step_trace`。
`uk_two_mainline_step_run_seq`＝「同链同步序唯一」，是重复落账与并发重入的库面兜底；`idx_two_mainline_step_{session,tenant,trace}` 三枚为读侧对账路径（第 9 枚目录工具只经 `findByRunId`，见 §5）。

## 2. 轴值域与库列宽（扩枚零 DDL 的实测依据）

| 轴/码族 | 载体 | 枚数（现算） | 库列 | 列宽 | 越界处置 |
|---|---|---|---|---|---|
| 主链阶段轴 | `MainlinePhase` | 5 | `phase_code` | `VARCHAR(32)` | 结构闸：不在册即拒写（`MybatisMainlineStepRepository`） |
| 业务阶段轴 | `WorkflowStage` | 18 | `stage_code` | `VARCHAR(32)` | 同上 |
| 业务结论轴 | `WorkflowVerdict` | 6 | `verdict_code` | `VARCHAR(32)` | 同上 |
| 失败码轴 | `WorkflowFailureCode` | 18 | `failure_code` | `VARCHAR(48)` | 无失败落空串（与列 DEFAULT `''` 同口径） |
| 主链专用码 | `MainlineReasonCode` | 2 | 不入本表（抛侧归因，经 `RetrievalException#getErrorCode`） | — | — |
| 执行状态轴 | `WorkflowRunState` | 8 | 表 `two_workflow_state`.`run_state`（D65 在册） | 见 `db/ddl-workflow-state.md` | 非法迁移即拒 |

列宽结论：`failure_code`／码列均为 `VARCHAR` **无 CHECK 约束**（真库实测），故 DEC-03 乙 的 16→18 扩枚**零 DDL**；该结论已由推断转为实测（ML-B-5 逐枚落库 18 枚在册码，非在册 60 字符码被应用层在册闸先拒——闸序＝在册校验先于列宽）。

## 3. 结果轴（`MainlineOutcome`，9 值，不落库）

| 值 | `code()` | 语义 | 是否拒答形制 |
|---|---|---|---|
| `ANSWERED` | `ANSWERED` | 已给出回答 | 否 |
| `CLARIFICATION_REQUIRED` | `CLARIFICATION_REQUIRED` | 需要补充信息 | 否 |
| `REFUSED_CLASSIFICATION_INVALID` | `REFUSED_CLASSIFICATION_INVALID` | 无法建立可用意图 | 是 |
| `REFUSED_NO_EVIDENCE` | `REFUSED_NO_EVIDENCE` | 证据不足以回答 | 是 |
| `REFUSED_GENERATION_TIMEOUT` | `REFUSED_GENERATION_TIMEOUT` | 生成超时，未产出 | 是 |
| `UPSTREAM_UNAVAILABLE` | `UPSTREAM_UNAVAILABLE` | 上游不可用 | 是 |
| `DENIED_BY_GUARD` | `DENIED_BY_GUARD` | 身份或风险闸拒绝 | 是 |
| `APPROVAL_PENDING` | `APPROVAL_PENDING` | 已提交待审批 | 否 |
| `AUDIT_UNAVAILABLE` | `AUDIT_UNAVAILABLE` | 审计落账不可用 | 否 |

派生律（`MainlineOutcome.of(stage, verdict, code)`，在册唯一权威）：`verdict==null` 抛 `ML_DEF_OUTCOME_VERDICT_NULL`；`APPROVAL_AUDIT_UNAVAILABLE` 短路 `AUDIT_UNAVAILABLE`；DENIED／CLARIFY／DEFER_TO_HUMAN／ANSWER 直出定值；REFUSE／CONFLICT 走优先级链 超时＞证据＞入参＞上游，全不命中抛 `ML_DEF_OUTCOME_UNMAPPED`。中性 stage 下 3 枚码故意无派生位（成对码与 D64 审批链码），由 `WorkflowMainlineHygieneTest` 封闭登记。

## 4. 执行状态轴联动（DEC-14 乙：主链每步联动状态轴）

状态轴面（现读 `WorkflowStateTransitions`，`assertClosed()` 已执行未抛）：矩阵格 64／合法边 20／开口行 4／终态 4 枚。

| 状态 | seq | 终态 | 出边数（现算） | 主链联动位 |
|---|---|---|---|---|
| `CREATED` | 1 | 否 | 4 | `open()` 建位（首步，链外第 1 笔） |
| `RUNNING` | 2 | 否 | 7 | 首步补一笔 `CREATED→RUNNING`，其后每执行态未变的步落自环（DEC-14 乙 主联动态） |
| `WAITING_INPUT` | 3 | 否 | 4 | 本代主链不写（无自环边，原地步计入 `stateAxisSkips`） |
| `WAITING_APPROVAL` | 4 | 否 | 5 | 本代主链不写（审批节点不在链上，见交付物② §2 末列） |
| `SUCCEEDED` | 5 | 是 | 0 | 受控拒答与正常回答同落此态（业务失败码写 `error_code`，不改执行态） |
| `FAILED` | 6 | 是 | 0 | 仅当 AUDIT 步自身失败（账不可用）时落此态 |
| `CANCELLED` | 7 | 是 | 0 | 本代主链不写（撤销语义属会话层） |
| `EXPIRED` | 8 | 是 | 0 | 本代主链不写（超时走 `stepDeadlineMillis` 预算闸而非此态） |

联动口径（与实现同轴，非事后补写）：首步 `open()` 建 `CREATED` 后立即补一笔 `CREATED→RUNNING`（该边在册），此后每执行态未变的步落 `RUNNING` 自环；`WAITING_*` 原地步无自环边，只能跳过并计入 `MainlineState.stateAxisSkips()`；收口按 `targetState` 判定——**只有 AUDIT 步自身失败才判 `FAILED`**，业务失败码写进状态行 `error_code` 而状态仍 `SUCCEEDED`（受控拒答是正常业务终态）。
步数账（正向臂现算口径）：`stateAxisWrites == 链长 + 1`（7+1＝8），越权臂＝3，工单臂＝8；真库互检见 `db/boot-mainline-step.md`（四轨同轴：内存链 7 步＝步行 7 行＝状态行 `SUCCEEDED/AUDIT/step_seq=8`＝文件台账 ≥1 行）。

## 5. 键族与配置上限（现读 `MainlineConfig` 实例与 `MainlineRequest`）

| 项 | 实值（现读） | 口径 |
|---|---|---|
| `run_id` 前缀 | `WFS-`（`MainlineRequest.newRunId()`＝前缀＋UUID 去横线） | `WorkflowStateEventPolicy.RUN_ID_PATTERN` 只认 `WFS-` 形态 ⇒ 非该形态整链状态轴跳过（台账轴不受影响） |
| `maxSteps` | 10 | `validate()` 区间 [2,64] |
| `stepDeadlineMillis` | 8000 | `validate()` 要求 ≥1（预算闸臂实测用 5） |
| `stateAxisEnabled` / `stepLedgerEnabled` | true / true | 双写侧开关 |
| `gateToolName` | `assess_request_risk` | 风险判断节点的工具名单源 |
| `evidenceTopK` | 3 | `validate()` 区间 [1,1000] |
| `draftTrackEnabled` | true | 工单草稿轨开关 |
| 配置前缀 | `app.workflow.mainline` | `@ConfigurationProperties` |
| 身份哨兵 | `UNATTRIBUTED` | 租户/用户缺失归一后落账（空值禁入库列） |
| 审计动作 | `workflow_mainline_run` | 台账轴键，与工具侧 `invoke.<tool>` 分面 |
| 模式常量 | `rag`／`rules` | 有证据轨固定 `rag` |
| 端口面 | `MainlineStepRepository.METHOD_SURFACE`＝`[append/1／ findByRunId/1／ countByRunId/1／ countByTenant/1]` | 反射钉死（加方法必须同步在册） |

## 6. 拒绝码族（源码现扫描，含抛出位置）

扫描锚点＝正则 `\b(ML_[A-Z][A-Z_0-9]+)`（不锚引号——码名后接冒号＋人话）；范围＝`workflow/mainline`＋`tool/port/model`＋`tool/adapter`（含第 9 枚工具的视图自证闸）＝ 47 个源件，命中 49 处字面量，去重后 35 枚。

| 拒绝码 | 抛出处（文件:行） | 处数 |
|---|---|---|
| `ML_DEF_CONFIG_STEPS` | MainlineConfig.java:58；WorkflowMainline.java:168 | 2 |
| `ML_DEF_CONFIG_DEADLINE` | MainlineConfig.java:62 | 1 |
| `ML_DEF_CONFIG_TOPK` | MainlineConfig.java:66 | 1 |
| `ML_DEF_CONFIG_GATE_TOOL` | MainlineConfig.java:70 | 1 |
| `ML_DEF_OUTCOME_VERDICT_NULL` | MainlineOutcome.java:118 | 1 |
| `ML_DEF_OUTCOME_UNMAPPED` | MainlineOutcome.java:165 | 1 |
| `ML_DEF_PHASE_MAPPING_` | MainlinePhase.java:41 | 1 |
| `ML_DEF_PHASE_MAPPING_NODE_UNREGISTERED` | MainlinePhase.java:98 | 1 |
| `ML_DEF_PHASE_MAPPING_INCOMPLETE` | MainlinePhase.java:121 | 1 |
| `ML_DEF_PHASE_MAPPING_WIDTH` | MainlinePhase.java:125 | 1 |
| `ML_DEF_PHASE_MAPPING_EMPTY` | MainlinePhase.java:131 | 1 |
| `ML_DEF_PHASE_MAPPING_NOT_MUTEX` | MainlinePhase.java:136 | 1 |
| `ML_DEF_PHASE_MAPPING_COUNT` | MainlinePhase.java:141 | 1 |
| `ML_DEF_PHASE_MAPPING_HOLE` | MainlinePhase.java:150 | 1 |
| `ML_DEF_REQUEST_BLANK` | MainlineRequest.java:54；MainlineRequest.java:61；MainlineRequest.java:62；MainlineRequest.java:63 | 4 |
| `ML_DEF_REQUEST_NULL` | MainlineRequest.java:59；MainlineRequest.java:60；MainlineRequest.java:67 | 3 |
| `ML_DEF_RESULT_BLANK` | MainlineResult.java:60 | 1 |
| `ML_DEF_RESULT_EMPTY` | MainlineResult.java:66 | 1 |
| `ML_LEDGER_BEST_EFFORT` | MainlineState.java:78；WorkflowMainline.java:93；WorkflowMainline.java:655 | 3 |
| `ML_LEDGER_APPEND_UNEXPECTED` | MainlineStepRepository.java:19；MybatisMainlineStepRepository.java:89 | 2 |
| `ML_LEDGER_REJECT_NULL` | MybatisMainlineStepRepository.java:61 | 1 |
| `ML_LEDGER_REJECT_BLANK` | MybatisMainlineStepRepository.java:63；MybatisMainlineStepRepository.java:64；MybatisMainlineStepRepository.java:65；MybatisMainlineStepRepository.java:99；MybatisMainlineStepRepository.java:110；MybatisMainlineStepRepository.java:118 | 6 |
| `ML_LEDGER_REJECT_SEQ` | MybatisMainlineStepRepository.java:67 | 1 |
| `ML_LEDGER_REJECT_TIME` | MybatisMainlineStepRepository.java:76 | 1 |
| `ML_LEDGER_REJECT_TIME_BACKWARD` | MybatisMainlineStepRepository.java:79 | 1 |
| `ML_LEDGER_REJECT_CODE_OFF_AXIS` | MybatisMainlineStepRepository.java:132 | 1 |
| `ML_DEF_CONTRACT_SIZE` | WorkflowMainline.java:172 | 1 |
| `ML_AUTH_AUTHORITY_ABSENT` | WorkflowMainline.java:264 | 1 |
| `ML_TURN_CLOSE_BEST_EFFORT` | WorkflowMainline.java:606 | 1 |
| `ML_STATE_AXIS_SKIP` | WorkflowMainline.java:687 | 1 |
| `ML_STATE_AXIS_BEST_EFFORT` | WorkflowMainline.java:709 | 1 |
| `ML_STATE_AXIS_CAS_LOST` | WorkflowMainline.java:727 | 1 |
| `ML_VIEW_RETURNED_COUNT_OFF` | MainlineQueryView.java:38 | 1 |
| `ML_VIEW_COUNT_INVERSE` | MainlineQueryView.java:43 | 1 |
| `ML_VIEW_TRUNCATED_OFF_AXIS` | MainlineQueryView.java:48 | 1 |

## 7. 敏感面处置（R6，DEC-07 甲／DEC-11 甲）

- 表无 Prompt／问题原文／答案内容列；输入仅以 `input_chars`（int 长度）承载。
- 第 9 枚工具出参 `MainlineStepView` 组件数现反射＝8，逐名扫描禁标记 （prompt／question／answer／content／token／secret）零命中——判据在 `WorkflowMainlineToolFaceTest`（ML-11-12）与 `WorkflowMainlineHygieneTest`（ML-7 源码面）双向钉死。
- 台账侧 `ToolCallLedger` 只记键与长度轴，不记载荷；文件台账落 `%TEMP%` 工装目录（非库面）。
