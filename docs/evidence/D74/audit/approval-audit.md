# D74 交付物｜人工审批操作审计矩阵（现算）

- 生成器：`ApprovalFlowDeliverablesTest#DL-02`；单元臂替身＝`ApprovalFlowFixtures`（只替库访问，判定全经在册闸）
- 批次 ID：`UNKNOWN（未注入 D74_BATCH_ID）`（P2-01 第 4 条；未注入即 UNKNOWN）
- 三载体：`two_ticket_approval`（18 列，审批权威）／`approval-ledger.jsonl`（16 字段，追加审计）／`two_workflow_state` 关联行（16 列，恢复动作留痕）
- 依据分列：状态轴列＝本族<b>实测</b>；库表与台账列＝在册 `TicketApprovalWriter` 的<b>同方法体 1:1 结构</b>；真库逐臂证据见 `../db/boot-approval-flow.md`

## 一、事件 × 载体矩阵

| 臂（场景） | 判定事件 | 收口事件 | reasonCode | 审批入口调用 | 状态轴写次 | 续链调用 | two_ticket_approval | approval-ledger | 关联状态行 |
|---|---|---|---|---|---|---|---|---|---|
| SUSPENSION_REGISTERED | SUSPENSION_REGISTERED | SUSPENSION_REGISTERED | AP_FLOW_SUSPENDED | 0 | 0 | 0 | 不写 | 不写 | 不写 |
| APPROVE_RELEASED_resumed | APPROVE_RELEASED | RESUME_SUCCEEDED | AP_FLOW_APPROVED | 1 | 2 | 1 | 随裁决（1:1） | 随裁决（1:1） | 建行＋推进 |
| APPROVE_RELEASED_notContinued | APPROVE_RELEASED | RESUME_FAILED | AP_FLOW_APPROVED | 1 | 2 | 1 | 随裁决（1:1） | 随裁决（1:1） | 建行＋推进 |
| REJECT_CLOSED | REJECT_CLOSED | REJECT_CLOSED | AP_FLOW_REJECTED_REASON_KEPT | 1 | 2 | 0 | 随裁决（1:1） | 随裁决（1:1） | 建行＋推进 |
| DUPLICATE_REPLAYED | DUPLICATE_REPLAYED | DUPLICATE_REPLAYED | AP_FLOW_IDEMPOTENT_REPLAY | 1 | 0 | 0 | 随裁决（1:1） | 随裁决（1:1） | 不写 |
| DENIED_FORBIDDEN | DENIED_FORBIDDEN | DENIED_FORBIDDEN | AP_FLOW_ROLE_DENIED | 0 | 0 | 0 | 不写 | 不写 | 不写 |
| WINDOW_LAPSED | WINDOW_LAPSED | WINDOW_LAPSED | AP_FLOW_WINDOW_LAPSED | 1 | 0 | 0 | 随裁决（1:1） | 随裁决（1:1） | 不写 |
| RESUME_FAILED | RESUME_FAILED | RESUME_FAILED | AP_FLOW_ARGS_INVALID | 1 | 0 | 0 | 随裁决（1:1） | 随裁决（1:1） | 不写 |

## 二、口径与边界

- 统计口径：矩阵行数 = 8；事件轴覆盖率 = 8/8（判定列 ∪ 收口列现算，缺枚即本件红）
- 统计口径：审批入口调用数来自替身计数（`AtomicInteger`），重复批准臂走 201 回显，故入口调用 1 次但库面行数不涨——「调用一次」与「新增一行」在在册实现里由 `uk_two_ticket_approval_key` 分离，真库证据见 boot 臂 E2E-03。
- 状态轴写次仅计<b>本代关联行</b>上的生效推进（不含建行）；挂起原行一条都不动（在册终态闸）。
- 台账不落理由原文：`comment_sha256`＋`comment_length` 两列承载，原文唯一权威位是 `two_ticket_approval.comment`（boot 臂 E2E-02 已回读对账）。
- 本代零新审计介质、零扩列、零新动作常量；恢复动作的审计载体＝关联状态行本身＋`machineCode()` 串（DEC-09 甲 收敛，见 §16 D 组）。
- 扫描命中集（应为空集）= {}
