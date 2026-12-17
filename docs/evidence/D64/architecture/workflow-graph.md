# D64 交付物①｜设备问题处理工作流图（DEC-02 乙 八节点）

生成时刻=2026-12-17 16:54:01　来源=`WorkflowDefinition.mermaid()`／`EDGES`／`TRANSITIONS` 现算（非手写）

**结论**：本代工作流是**受控 DAG＋收口节点**，8 个节点、15 条出边、入口 AUTHZ、唯一终态 AUDIT；每条 run 必须落到 AUDIT（I2），拒绝轨不跳过审计。

## 1. Mermaid（graph TD，节点文本英文半角双引号，无 HTML 标签）

```mermaid
graph TD
    Q1["N1 鉴权"]
    Q2["N2 问题分类"]
    Q3["N3 上下文装载"]
    Q4["N4 证据检索"]
    Q5["N5 风险判断"]
    Q6["N6 回答或工单草稿"]
    Q7["N7 审批"]
    Q8["N8 审计落账"]
    Q1 --> Q2
    Q1 --> Q8
    Q2 --> Q3
    Q2 --> Q8
    Q3 --> Q4
    Q3 --> Q6
    Q3 --> Q8
    Q4 --> Q5
    Q4 --> Q6
    Q4 --> Q8
    Q5 --> Q6
    Q5 --> Q8
    Q6 --> Q7
    Q6 --> Q8
    Q7 --> Q8

```

## 2. 双轨互检（图轨 ↔ 转移表轨）

| 轴 | 值 |
|---|---|
| `mermaid()` 解析出的边数 | 15 |
| `EDGES` 声明的边数 | 15 |
| 只在图轨出现 | ∅ |
| 只在转移表轨出现 | ∅ |
| 互检判定 | **PASS（两轨边集全等）** |

## 3. 出边表（`EDGES`，拒绝轨全部直落 AUDIT）

| 节点 | 位次 | 出边集 | 出边数 |
|---|---|---|---|
| AUTHZ | 1 | CLASSIFY, AUDIT | 2 |
| CLASSIFY | 2 | CONTEXT_LOAD, AUDIT | 2 |
| CONTEXT_LOAD | 3 | RETRIEVE, EMIT, AUDIT | 3 |
| RETRIEVE | 4 | RISK_GATE, EMIT, AUDIT | 3 |
| RISK_GATE | 5 | EMIT, AUDIT | 2 |
| EMIT | 6 | APPROVAL, AUDIT | 2 |
| APPROVAL | 7 | AUDIT | 1 |
| AUDIT | 8 | —（终态） | 0 |

出边合计 = **15 条**（含每节点的 AUDIT 拒绝轨；AUDIT 出边恒 0）


## 4. 转移表（`TRANSITIONS`，7 个非终态节点 × 6 结论 = 42 键全闭合；AUDIT 为终态，无去向）

| 节点 | ANSWER | CLARIFY | REFUSE | CONFLICT | DENIED | DEFER_TO_HUMAN | 
|---|---|---|---|---|---|---|
| AUTHZ | CLASSIFY | CLASSIFY | AUDIT | CLASSIFY | AUDIT | CLASSIFY | 
| CLASSIFY | CONTEXT_LOAD | CONTEXT_LOAD | AUDIT | CONTEXT_LOAD | AUDIT | CONTEXT_LOAD | 
| CONTEXT_LOAD | RETRIEVE | EMIT | AUDIT | RETRIEVE | AUDIT | RETRIEVE | 
| RETRIEVE | RISK_GATE | EMIT | EMIT | EMIT | AUDIT | RISK_GATE | 
| RISK_GATE | EMIT | EMIT | EMIT | EMIT | AUDIT | EMIT | 
| EMIT | AUDIT | AUDIT | AUDIT | AUDIT | AUDIT | APPROVAL | 
| APPROVAL | AUDIT | AUDIT | AUDIT | AUDIT | AUDIT | AUDIT | 
| AUDIT | — | — | — | — | — | — | 

非终态节点的缺失键数 = 0（0 即 42 键闭合；`WorkflowDefinition.assertClosed()` 已 PASS），终态节点 `AUDIT` 在册去向键数 = 0（设计上恒 0，任何出边即破坏终态）。

## 5. 两条实测路径（由 `WorkflowEngine.run()` 现跑，非图示推定）

| 轨 | 步数 | 路径串 | 业务轴 | 收口轴 |
|---|---|---|---|---|
| 全链（EMIT 出草稿→APPROVAL 批准→AUDIT） | 8 | `AUTHZ>CLASSIFY>CONTEXT_LOAD>RETRIEVE>RISK_GATE>EMIT>APPROVAL>AUDIT` | ANSWER/APPROVED | ANSWER/TOOL_OK |
| 最短拒绝轨（AUTHZ 越权） | 2 | `AUTHZ>AUDIT` | DENIED/DENIED | ANSWER/TOOL_OK |

> 业务轴取「最后一个非 AUDIT 步」，收口轴取 AUDIT 步——两条轴分离是记账正确性的前提（见 `WorkflowRunRecorder` javadoc 与 WF-B 真库臂 B2）。

## 6. Workflow 与 Agent 的边界（本代定性结论）

| 维度 | Workflow（本代实装） | Agent（不在本代范围） |
|---|---|---|
| 路径决定者 | `EDGES`＋`TRANSITIONS` 静态闭合表（15 边／42 键，非终态节点无 MISSING） | 模型自选下一步与工具序列 |
| 可重放性 | 逐节点声明 `replaySafe`；不可重放节点（CONTEXT_LOAD／AUDIT）显式外显 | 无天然重放语义 |
| 越权处理 | 结构不可达（拒绝轨直落 AUDIT，不进业务读） | 依赖提示词自律，不可证明 |
| 人工节点 | APPROVAL 只能等待与回显，工作流不得自动批准（DEC-01 甲） | 常被写成自动放行 |
| 模型调用 | 4 枚结论要求零模型调用（见交付物③），CLARIFY／REFUSE／CONFLICT／DENIED | 每步都可能调模型 |
| 记账 | AUDIT 恰一次且必为最后一步（I2） | 无收口不变量 |
