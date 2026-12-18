# D65 交付物②｜工作流状态表（列语义·键族·拒绝码，现算件）

生成时刻=2026-12-18 15:36:12　表＝`ai_db`.`two_workflow_state`（DEC-01 甲 新建；列名/列序自 `schema-two-workflow-state.sql` 现解析，非转述）

## 1. 列 ↔ PO 字段对账（口径：DDL 反引号列名现解析 16 枚；PO 反射非静态字段 16 枚；真库 `information_schema` 实测 16 列，见 `db/ddl-workflow-state.md`）

| # | 列名（DDL 现解析） | 类型 | PO 字段 |
|---|---|---|---|
| 1 | `id` | BIGINT | `id` |
| 2 | `run_id` | VARCHAR(64) | `runId` |
| 3 | `tenant_id` | VARCHAR(64) | `tenantId` |
| 4 | `user_id` | VARCHAR(64) | `userId` |
| 5 | `session_id` | VARCHAR(64) | `sessionId` |
| 6 | `draft_id` | VARCHAR(64) | `draftId` |
| 7 | `state` | VARCHAR(32) | `state` |
| 8 | `current_node` | VARCHAR(32) | `currentNode` |
| 9 | `step_seq` | INT | `stepSeq` |
| 10 | `version` | INT | `version` |
| 11 | `last_event_key` | VARCHAR(64) | `lastEventKey` |
| 12 | `error_code` | VARCHAR(48) | `errorCode` |
| 13 | `error_summary` | VARCHAR(512) | `errorSummary` |
| 14 | `trace_id` | VARCHAR(64) | `traceId` |
| 15 | `started_at` | DATETIME(6) | `startedAt` |
| 16 | `updated_at` | DATETIME(6) | `updatedAt` |

行数核对：DDL 解析列数=16，PO 字段数=16，两轴同值（16）。

## 2. 键族与上限（现读 `WorkflowStateEventPolicy` 常量）

| 常量 | 实值 | 口径／先例 |
|---|---|---|
| `EVENT_PREFIX` | `WS-` | 本代自有事件键族，禁借 `idempotency_record`（DEC-06 甲） |
| `KEY_MAX_LENGTH` | 64 | 对齐 `TicketApprovalIdempotencyPolicy` 同值上限 |
| `KEY_BODY_LENGTH` | 32 | sha256 前 32（同先例取法） |
| `AXIS_SEPARATOR` | `|` | 轴分隔符唯一取常量，禁散落字面量 |
| `ID_MAX_LENGTH` | 64 |
| `SESSION_MAX_LENGTH` | 64 |
| `SUMMARY_MAX_LENGTH` | 512 | 对齐 `COMMENT_MAX_LENGTH` 先例；真库臂 SM-B-7 已实测 512 落库 |
| `ERROR_CODE_MAX_LENGTH` | 48 |
| `INITIAL_VERSION` / `INITIAL_STEP` | 0 / 1 |
| `NO_FAILURE` | ``（空串，禁 NULL／禁「无」） |
| `REASON_*` | `OPENED`／`APPLIED`／`REUSED` |

## 3. 状态语义与转换条件表（8 行，含每态守卫）

| 状态 | 进入条件 | 允许的下一步（现算） | 关键守卫 |
|---|---|---|---|
| `CREATED` | `open()` 唯一入口（初值 step_seq=1／version=0） | RUNNING／FAILED／CANCELLED／EXPIRED | 重复 `open()` 同 run_id 撞 `uk_two_workflow_state_run`（SM-B-5 实测） |
| `RUNNING` | CREATED 起步或 WAITING_* 恢复；亦允许自环（心跳，DEC-09 甲） | RUNNING／WAITING_INPUT／WAITING_APPROVAL／SUCCEEDED／FAILED／CANCELLED／EXPIRED | 自环时 `current_node` 必须仍与 D64 节点图相邻（SM-3 节点闸） |
| `WAITING_INPUT` | RUNNING 需补证据／补参数 | RUNNING／FAILED／CANCELLED／EXPIRED | 事件键含 `step_seq`，重放可辨 |
| `WAITING_APPROVAL` | 仅当 `current_node` ∈ {EMIT, APPROVAL} 方可进入（节点闸） | RUNNING／SUCCEEDED／FAILED／CANCELLED／EXPIRED | `APPROVAL_WAIT_NODES` 封闭集＝2 枚，越集即拒 |
| `SUCCEEDED` | 非终态一步收敛；须 `current_node` 与终态相邻闸满足 | 无（终态，出边恒空） | 终态闸前置：入 `SUCCEEDED` 后一切写请求（含同键重放）拒（SM-3-7） |
| `FAILED` | 任意非终态可进；进入时 `error_code` 必填非空 | 无（终态，出边恒空） | `error_code` 空即拒（`WF_STATE_REJECT_*` 见 §4） |
| `CANCELLED` | 任意非终态可进（用户或系统撤销） | 无（终态，出边恒空） | 出边恒空 |
| `EXPIRED` | 任意非终态可进（会话/审批超时） | 无（终态，出边恒空） | 出边恒空 |

## 4. 拒绝码族（源码现扫描，含抛出位置）

口径：扫描锚点＝正则 `(WF_STATE_[A-Z_]+)`（不锚引号——码名后接冒号＋人话，如 WF_STATE_REJECT_NULL: …）；范围＝`src/main/java/com/zl/d65/workflow/state/`（含 mapper 子包）＝ 9 个源件，命中 73 处字面量，去重后 28 枚。

| 拒绝码 | 抛出处（文件:行） | 处数 |
|---|---|---|
| `WF_STATE_REJECT_NULL` | MybatisWorkflowStateRepository.java:53；MybatisWorkflowStateRepository.java:78；MybatisWorkflowStateRepository.java:118；WorkflowRunState.java:125；WorkflowStateEventPolicy.java:112；WorkflowStateEventPolicy.java:149；WorkflowStateMachine.java:78；WorkflowStateMachine.java:137；WorkflowStateRecorder.java:83；WorkflowStateRecorder.java:87；WorkflowStateRecorder.java:142；WorkflowStateRecorder.java:145；WorkflowStateRecorder.java:157；WorkflowStateTransitions.java:131；WorkflowStateTransitions.java:143 | 15 |
| `WF_STATE_REJECT_ILLEGAL_TRANSITION` | MybatisWorkflowStateRepository.java:56；WorkflowRunState.java:132；WorkflowStateEventPolicy.java:156；WorkflowStateMachine.java:58；WorkflowStateMachine.java:140；WorkflowStateRecorder.java:206；WorkflowStateTransitions.java:151 | 7 |
| `WF_STATE_REJECT_VERSION_BLANK` | MybatisWorkflowStateRepository.java:60；MybatisWorkflowStateRepository.java:81；MybatisWorkflowStateRepository.java:90；WorkflowStateRecorder.java:149 | 4 |
| `WF_STATE_APPEND_UNEXPECTED` | MybatisWorkflowStateRepository.java:67 | 1 |
| `WF_STATE_REJECT_STEP_BACKWARD` | MybatisWorkflowStateRepository.java:86；WorkflowStateRecorder.java:202 | 2 |
| `WF_STATE_UNIQUE_BROKEN` | MybatisWorkflowStateRepository.java:123 | 1 |
| `WF_STATE_REJECT_IDENTITY_BLANK` | MybatisWorkflowStateRepository.java:132；WorkflowStateEventPolicy.java:239；WorkflowStateEventPolicy.java:243；WorkflowStateRecorder.java:258；WorkflowStateRecorder.java:265 | 5 |
| `WF_STATE_REJECT_EVENT_OVERFLOW` | WorkflowStateEventPolicy.java:119；WorkflowStateEventPolicy.java:137；WorkflowStateEventPolicy.java:152；WorkflowStateRecorder.java:163；WorkflowStateRecorder.java:261 | 5 |
| `WF_STATE_REJECT_EVENT_BLANK` | WorkflowStateEventPolicy.java:133；WorkflowStateEventPolicy.java:141；WorkflowStateMachine.java:81 | 3 |
| `WF_STATE_REJECT_DRAFT_FORM` | WorkflowStateEventPolicy.java:167 | 1 |
| `WF_STATE_REJECT_SESSION_FORM` | WorkflowStateEventPolicy.java:178；WorkflowStateEventPolicy.java:182 | 2 |
| `WF_STATE_REJECT_SUMMARY_SENSITIVE` | WorkflowStateEventPolicy.java:200；WorkflowStateEventPolicy.java:206；WorkflowStateEventPolicy.java:211 | 3 |
| `WF_STATE_REJECT_EVENT_CONFLICT` | WorkflowStateMachine.java:24；WorkflowStateMachine.java:116 | 2 |
| `WF_STATE_REJECT_TERMINAL_OUTGOING` | WorkflowStateMachine.java:88；WorkflowStateTransitions.java:113；WorkflowStateTransitions.java:147 | 3 |
| `WF_STATE_CAS_CONFLICT` | WorkflowStatePO.java:23 | 1 |
| `WF_STATE_REJECT_` | WorkflowStateRecorder.java:20 | 1 |
| `WF_STATE_REJECT_NODE_NOT_ADJACENT` | WorkflowStateRecorder.java:90；WorkflowStateRecorder.java:216；WorkflowStateRecorder.java:221；WorkflowStateRecorder.java:227；WorkflowStateRecorder.java:231；WorkflowStateRecorder.java:237 | 6 |
| `WF_STATE_REJECT_FAILURE_BLANK` | WorkflowStateRecorder.java:167 | 1 |
| `WF_STATE_REJECT_SUMMARY_OVERFLOW` | WorkflowStateRecorder.java:171 | 1 |
| `WF_STATE_DEF_KEY_GAP` | WorkflowStateTransitions.java:199 | 1 |
| `WF_STATE_DEF_EDGE_COUNT` | WorkflowStateTransitions.java:203 | 1 |
| `WF_STATE_DEF_CELL_MATH` | WorkflowStateTransitions.java:207 | 1 |
| `WF_STATE_DEF_EDGE_MISSING` | WorkflowStateTransitions.java:213 | 1 |
| `WF_STATE_DEF_TERMINAL_FORM` | WorkflowStateTransitions.java:216 | 1 |
| `WF_STATE_DEF_SELF_LOOP` | WorkflowStateTransitions.java:220 | 1 |
| `WF_STATE_DEF_NO_SELF_LOOP` | WorkflowStateTransitions.java:224 | 1 |
| `WF_STATE_DEF_DEAD_STATE` | WorkflowStateTransitions.java:228 | 1 |
| `WF_STATE_DEF_ENTRY_REACHABLE` | WorkflowStateTransitions.java:233 | 1 |

## 5. 敏感面处置（DEC-03／DEC-07／DEC-08 甲）

- `error_summary` 入列前经 `sanitizeSummary`：先 `redact`（命中凭据标记即打码≤12 字符）再按 512 截断，截断事实以 `Outcome.summaryTruncated()` 留痕。
- `requireNoSensitive` 判据＝「零凭据明文／零凭据摘要」：凭据标记词命中即拒；整词边界的 32／64 位十六进制串亦拒（防把摘要当摘要存）；文件完整性哈希（sha256 形式的证据值）按实质读法豁免（DEC-03 甲）。
- 本表无 Prompt 列、无凭据列；`trace_id` 不入事件键（同 D64 先例）。
- 敏感判定现扫样本数：`CREDENTIAL_MARKERS`／`PROMPT_MARKERS` 为包级常量，测试侧 SM-6 族逐标记构造（非本件转录）。
