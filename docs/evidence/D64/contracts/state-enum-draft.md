# D64 交付物③｜状态枚举草案（节点／阶段／结论／失败码）

生成时刻=2026-12-17 16:54:01　来源=四枚枚举的 `values()` 与逐值方法现算

**设计口径（DEC-03 甲）**：本代**不新建状态词汇**——`WorkflowStage` 是既有三枚权威枚举（`RagStatus` 7 ＋ `ToolStatus` 7 ＋ `TicketDraftStatus` 4）的**逐值映射并集**，`WorkflowFailureCode` 是既有两源的封闭并集。映射单源在各枚举的 `authorityType()`／`authorityConstant()`，禁在文档或引擎里复制判据。

## 1. `WorkflowNode`（8 枚，工作流骨架）

| 值 | position | code | 说明 |
|---|---|---|---|
| AUTHZ | 1 | `AUTHZ` | 鉴权 |
| CLASSIFY | 2 | `CLASSIFY` | 问题分类 |
| CONTEXT_LOAD | 3 | `CONTEXT_LOAD` | 上下文装载 |
| RETRIEVE | 4 | `RETRIEVE` | 证据检索 |
| RISK_GATE | 5 | `RISK_GATE` | 风险判断 |
| EMIT | 6 | `EMIT` | 回答或工单草稿 |
| APPROVAL | 7 | `APPROVAL` | 审批 |
| AUDIT | 8 | `AUDIT` | 审计落账 |

## 2. `WorkflowVerdict`（6 枚，节点结论＝路由轴）

| 值 | code | authorityType | authorityConstant | 要求零模型调用 |
|---|---|---|---|---|
| ANSWER | `ANSWER` | `com.zl.d64.rag.model.RagDecision` | `ANSWER` | 否 |
| CLARIFY | `CLARIFY` | `com.zl.d64.rag.model.RagDecision` | `CLARIFY` | **是** |
| REFUSE | `REFUSE` | `com.zl.d64.rag.model.RagDecision` | `REFUSE` | **是** |
| CONFLICT | `CONFLICT` | `com.zl.d64.rag.model.RagDecision` | `CONFLICT` | **是** |
| DENIED | `DENIED` | `com.zl.d64.tool.ToolStatus` | `DENIED` | **是** |
| DEFER_TO_HUMAN | `DEFER_TO_HUMAN` | `com.zl.d64.tool.draft.TicketDraftStatus` | `PENDING_APPROVAL` | 否 |

要求零模型调用的结论 = **4 枚**：CLARIFY、REFUSE、CONFLICT、DENIED（WF-3b 判据，命中即不得再进模型）。

## 3. `WorkflowStage`（18 枚，链路阶段＝既有枚举的封闭映射）

| 值 | code | 权威源类型 | 权威源常量 | 终态 |
|---|---|---|---|---|
| ANSWERED | `ANSWERED` | `com.zl.d64.rag.model.RagStatus` | SUCCESS | 否 |
| NO_HIT | `NO_HIT` | `com.zl.d64.rag.model.RagStatus` | NO_HIT | **是** |
| NO_USABLE_CONTEXT | `NO_USABLE_CONTEXT` | `com.zl.d64.rag.model.RagStatus` | NO_USABLE_CONTEXT | **是** |
| CLARIFY_REQUIRED | `CLARIFY_REQUIRED` | `com.zl.d64.rag.model.RagStatus` | CLARIFY_REQUIRED | 否 |
| EVIDENCE_CONFLICT | `EVIDENCE_CONFLICT` | `com.zl.d64.rag.model.RagStatus` | EVIDENCE_CONFLICT | **是** |
| RETRIEVAL_FAILED | `RETRIEVAL_FAILED` | `com.zl.d64.rag.model.RagStatus` | RETRIEVAL_FAILED | **是** |
| GENERATION_FAILED | `GENERATION_FAILED` | `com.zl.d64.rag.model.RagStatus` | GENERATION_FAILED | **是** |
| TOOL_OK | `TOOL_OK` | `com.zl.d64.tool.ToolStatus` | OK | 否 |
| TOOL_EMPTY | `TOOL_EMPTY` | `com.zl.d64.tool.ToolStatus` | EMPTY | **是** |
| ARGS_INVALID | `ARGS_INVALID` | `com.zl.d64.tool.ToolStatus` | ARGS_INVALID | **是** |
| DENIED | `DENIED` | `com.zl.d64.tool.ToolStatus` | DENIED | **是** |
| UNSUPPORTED | `UNSUPPORTED` | `com.zl.d64.tool.ToolStatus` | UNSUPPORTED | **是** |
| TIMEOUT | `TIMEOUT` | `com.zl.d64.tool.ToolStatus` | TIMEOUT | **是** |
| TOOL_ERROR | `TOOL_ERROR` | `com.zl.d64.tool.ToolStatus` | ERROR | **是** |
| PENDING_APPROVAL | `PENDING_APPROVAL` | `com.zl.d64.tool.draft.TicketDraftStatus` | PENDING_APPROVAL | 否 |
| APPROVED | `APPROVED` | `com.zl.d64.tool.draft.TicketDraftStatus` | APPROVED | **是** |
| REJECTED | `REJECTED` | `com.zl.d64.tool.draft.TicketDraftStatus` | REJECTED | **是** |
| EXPIRED | `EXPIRED` | `com.zl.d64.tool.draft.TicketDraftStatus` | EXPIRED | **是** |

按权威源分布：`com.zl.d64.rag.model.RagStatus`=7、`com.zl.d64.tool.ToolStatus`=7、`com.zl.d64.tool.draft.TicketDraftStatus`=4；合计 18 枚（与三源枚数之和同值，即**零新增状态词**）。终态 14 枚，非终态 4 枚。

## 4. `WorkflowFailureCode`（16 枚，机读失败码）

| seq | 值 | code | 权威源类型 | 权威源常量 |
|---|---|---|---|---|
| 1 | TOOL_DENIED_CONTEXT | `TOOL_DENIED_CONTEXT` | com.zl.d64.tool.ToolReasonCode | TOOL_DENIED_CONTEXT |
| 2 | TOOL_DENIED_SCOPE | `TOOL_DENIED_SCOPE` | com.zl.d64.tool.ToolReasonCode | TOOL_DENIED_SCOPE |
| 3 | TOOL_DENIED_ROLE | `TOOL_DENIED_ROLE` | com.zl.d64.tool.ToolReasonCode | TOOL_DENIED_ROLE |
| 4 | TOOL_ARGS_INVALID | `TOOL_ARGS_INVALID` | com.zl.d64.tool.ToolReasonCode | TOOL_ARGS_INVALID |
| 5 | TOOL_SIDE_EFFECT_FORBIDDEN | `TOOL_SIDE_EFFECT_FORBIDDEN` | com.zl.d64.tool.ToolReasonCode | TOOL_SIDE_EFFECT_FORBIDDEN |
| 6 | TOOL_DATA_UNAVAILABLE | `TOOL_DATA_UNAVAILABLE` | com.zl.d64.tool.ToolReasonCode | TOOL_DATA_UNAVAILABLE |
| 7 | TOOL_TIMEOUT | `TOOL_TIMEOUT` | com.zl.d64.tool.ToolReasonCode | TOOL_TIMEOUT |
| 8 | TOOL_UPSTREAM_ERROR | `TOOL_UPSTREAM_ERROR` | com.zl.d64.tool.ToolReasonCode | TOOL_UPSTREAM_ERROR |
| 9 | NO_EVIDENCE | `NO_EVIDENCE` | com.zl.d64.rag.model.RagReasonCode | NO_EVIDENCE |
| 10 | INSUFFICIENT_EVIDENCE | `INSUFFICIENT_EVIDENCE` | com.zl.d64.rag.model.RagReasonCode | INSUFFICIENT_EVIDENCE |
| 11 | EVIDENCE_CONFLICT | `EVIDENCE_CONFLICT` | com.zl.d64.rag.model.RagReasonCode | EVIDENCE_CONFLICT |
| 12 | GENERATION_VALIDATION_FAILED | `GENERATION_VALIDATION_FAILED` | com.zl.d64.rag.model.RagReasonCode | GENERATION_VALIDATION_FAILED |
| 13 | APPROVAL_ARGS_INVALID | `APPROVAL_ARGS_INVALID` | com.zl.d64.common.ResultCode | APPROVAL_ARGS_INVALID |
| 14 | APPROVAL_IDEMPOTENCY_CONFLICT | `APPROVAL_IDEMPOTENCY_CONFLICT` | com.zl.d64.common.ResultCode | APPROVAL_IDEMPOTENCY_CONFLICT |
| 15 | APPROVAL_TICKET_EXPIRED | `APPROVAL_TICKET_EXPIRED` | com.zl.d64.common.ResultCode | APPROVAL_TICKET_EXPIRED |
| 16 | APPROVAL_AUDIT_UNAVAILABLE | `APPROVAL_AUDIT_UNAVAILABLE` | com.zl.d64.common.ResultCode | APPROVAL_AUDIT_UNAVAILABLE |

seq 连续性违例 = **0**（0 即 1..16 连续）；`code()==name()` 全枚成立；权威源 3 类：com.zl.d64.tool.ToolReasonCode、com.zl.d64.rag.model.RagReasonCode、com.zl.d64.common.ResultCode。

## 5. 与既有枚举的对账（跨代禁混用口径）

| 本代枚举 | 值数 | 对账对象 | 对账结论 |
|---|---|---|---|
| `WorkflowStage` | 18 | RagStatus 7 ＋ ToolStatus 7 ＋ TicketDraftStatus 4 = 18 | **逐值映射，无第 19 值** |
| `WorkflowFailureCode` | 16 | ToolReasonCode 侧 8 ＋ RagReasonCode 侧 4 ＋ 审批侧 4 | **封闭并集，无自由串** |
| `WorkflowVerdict` | 6 | 本代新增轴（路由用，非状态） | 值集与 `TRANSITIONS` 键集同轴 |

> 既有枚举的枚数取自本仓 `javap` 现扫（`M6-Java-ds\D64\D64_AW_BD\target\classes`），不引用 D62／D63 的任何数字。
