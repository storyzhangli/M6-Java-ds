# D74 交付物｜审批与暂停恢复状态流图（现算）

- 生成器：`ApprovalFlowDeliverablesTest#DL-01`；数据源：`WorkflowStateTransitions.assertLegal` 逐对试探
- 批次 ID：`UNKNOWN（未注入 D74_BATCH_ID）`（P2-01 第 4 条；未注入即 UNKNOWN）
- 统计口径：节点 8 枚（在册执行态全枚）／试探 64 对／合法有向边 20 条
- 本代语义：审批只消费 `WAITING_APPROVAL` 的在册出边，**零扩状态枚、零改边表**（DEC-01 甲／DEC-02 甲）

## 一、在册执行态迁移图

```mermaid
graph TD
    CREATED["CREATED 已创建"]
    RUNNING["RUNNING 执行中"]
    WAITING_INPUT["WAITING_INPUT 等待补充输入"]
    WAITING_APPROVAL["WAITING_APPROVAL 等待人工审批"]
    SUCCEEDED["SUCCEEDED 已成功"]
    FAILED["FAILED 已失败"]
    CANCELLED["CANCELLED 已作废"]
    EXPIRED["EXPIRED 已过期"]
    CREATED --> RUNNING
    CREATED --> FAILED
    CREATED --> CANCELLED
    CREATED --> EXPIRED
    RUNNING --> RUNNING
    RUNNING --> WAITING_INPUT
    RUNNING --> WAITING_APPROVAL
    RUNNING --> SUCCEEDED
    RUNNING --> FAILED
    RUNNING --> CANCELLED
    RUNNING --> EXPIRED
    WAITING_INPUT --> RUNNING
    WAITING_INPUT --> FAILED
    WAITING_INPUT --> CANCELLED
    WAITING_INPUT --> EXPIRED
    WAITING_APPROVAL --> RUNNING
    WAITING_APPROVAL --> SUCCEEDED
    WAITING_APPROVAL --> FAILED
    WAITING_APPROVAL --> CANCELLED
    WAITING_APPROVAL --> EXPIRED
```

## 二、本代消费的两条审批出边（唯一被写的边）

| 触发事件 | 起点 | 终点 | 落点节点 | 在册边是否已存在 |
|---|---|---|---|---|
| APPROVE_RELEASED | WAITING_APPROVAL | SUCCEEDED | AUDIT | 是（在册原注释「批→SUCCEEDED」） |
| REJECT_CLOSED | WAITING_APPROVAL | CANCELLED | APPROVAL | 是 |

> 在册注释原文（`WorkflowStateTransitions`）：「WAITING_APPROVAL：批→SUCCEEDED，驳→RUNNING（沿 D64 图重跑），或作废」。本代取「批→SUCCEEDED」与「驳→作废」两支：驳回需要「结束并保留理由」，而「驳→RUNNING 重跑」属 D68 恢复语义域，登记于任务书 §16 B 组。

## 三、事件轴（8 枚，与状态轴解耦）

| seq | 事件 | 是否授权状态轴前进 | 文案 |
|---|---|---|---|
| 1 | SUSPENSION_REGISTERED | 否 | 挂起核验通过（零状态轴写） |
| 2 | APPROVE_RELEASED | 是 | 批准放行（等待收口＋另起续跑） |
| 3 | REJECT_CLOSED | 是 | 驳回结束（保留理由位） |
| 4 | DUPLICATE_REPLAYED | 否 | 重复批准（幂等回显，不改轴） |
| 5 | DENIED_FORBIDDEN | 否 | 无权限批准（零副作用） |
| 6 | WINDOW_LAPSED | 否 | 审批窗口失效（视图态，库内不变） |
| 7 | RESUME_SUCCEEDED | 否 | 续跑收口成功 |
| 8 | RESUME_FAILED | 否 | 续跑失败（状态轴不动） |

- 口径：授权推进的事件数 = 2（现算自 `advancingCount()`，断言恰 2）
- 关联轴（本代新增语义，物理上复用 `two_workflow_state` 的独立行）：`CREATED@APPROVAL` → `RUNNING@APPROVAL` → 收口态，故单臂 `stateAxisWrites` 恒 ∈ {0,1,2}，批准／驳回两臂实测均为 2
- 挂起原行保持不动：`WorkflowStateMachine` 的终态闸在幂等判定之前，已落 `SUCCEEDED` 的挂起 run 拒一切事件，「事后补 draft_id」在库面不成立（详见任务书 §16 B 组）
