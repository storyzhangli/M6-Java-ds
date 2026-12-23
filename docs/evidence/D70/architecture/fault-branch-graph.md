# D70 故障分支图

> 本件由 `RecoveryDeliverablesTest#DL-02` 现算生成（时间轴 2026-12-21）。边上「命中 N 格」取自在册 144 格的判定分布，与 `contracts/recovery-strategy.md` 第 5 节同源同数。

```mermaid
graph TD
  REQ["一次设备问题请求"]
  ENTRY["WorkflowRecoveryController.execute 链入口"]
  RUN1["run1 新 runId 走八节点主链"]
  LED["ChainAttemptLedger.append 先入账"]
  DEC["RecoveryPolicy.decide 五闸"]
  REQ --> ENTRY --> RUN1 --> LED --> DEC
  GUARD["LoopGuard 上限闸 允许run数=2 最坏步数=16"]
  DEC --> GUARD
  GUARD --> STOP["越限即 WF_LOOP_GUARD_TRIP 终止"]
  SRC_EVIDENCE_EMPTY["EVIDENCE_EMPTY 源族 3 码"]
  DEC --> SRC_EVIDENCE_EMPTY
  SRC_EVIDENCE_EMPTY_CLOSE_WITH_ANSWER["CLOSE_WITH_ANSWER 命中24格 落SUCCEEDED"]
  SRC_EVIDENCE_EMPTY --> SRC_EVIDENCE_EMPTY_CLOSE_WITH_ANSWER
  SRC_TOOL_FAILURE["TOOL_FAILURE 源族 7 码"]
  DEC --> SRC_TOOL_FAILURE
  SRC_TOOL_FAILURE_TERMINATE["TERMINATE 命中56格 落FAILED"]
  SRC_TOOL_FAILURE --> SRC_TOOL_FAILURE_TERMINATE
  SRC_MODEL_TIMEOUT["MODEL_TIMEOUT 源族 3 码"]
  DEC --> SRC_MODEL_TIMEOUT
  SRC_MODEL_TIMEOUT_TERMINATE["TERMINATE 命中24格 落FAILED"]
  SRC_MODEL_TIMEOUT --> SRC_MODEL_TIMEOUT_TERMINATE
  SRC_BUSINESS_CONFLICT["BUSINESS_CONFLICT 源族 5 码"]
  DEC --> SRC_BUSINESS_CONFLICT
  SRC_BUSINESS_CONFLICT_DEFER_TO_HUMAN["DEFER_TO_HUMAN 命中40格 落SUCCEEDED"]
  SRC_BUSINESS_CONFLICT --> SRC_BUSINESS_CONFLICT_DEFER_TO_HUMAN
  TERM_CLOSE_WITH_ANSWER["链收口于 SUCCEEDED（处置 CLOSE_WITH_ANSWER）"]
  TERM_DEFER_TO_HUMAN["链收口于 SUCCEEDED（处置 DEFER_TO_HUMAN）"]
  TERM_TERMINATE["链收口于 FAILED（处置 TERMINATE）"]
  SRC_EVIDENCE_EMPTY_CLOSE_WITH_ANSWER --> TERM_CLOSE_WITH_ANSWER
  SRC_TOOL_FAILURE_TERMINATE --> TERM_TERMINATE
  SRC_MODEL_TIMEOUT_TERMINATE --> TERM_TERMINATE
  SRC_BUSINESS_CONFLICT_DEFER_TO_HUMAN --> TERM_DEFER_TO_HUMAN
```

## 图上四条不显然的边

1. **先入账再决策**（`RUN1 → LED → DEC`）：任何终止结论都先留下库面行。顺序反过来时，被上限拦下的那一次不会有任何证据，「达到重试上限后终止」就退化成一句口头保证。
2. **`STOP` 是结构性的而非概率性的**：链级 run 数上限只是四层里的最后一层——引擎 I1 拒节点重入、引擎步上限（硬取节点表长度，`maxSteps` 为假旋钮）、链墙钟预算，任一层单独都能终止。四层不是冗余，是同一结论的多点钉死。
3. **图上没有回边**：`RETRY_REDRIVE` 在册命中 0 格，因此没有 `SRC_* --> RUN1` 这条重驱回边。机制上该边存在（见策略件第 4 节的合成放行层），生产上它不可达——这是 D70 的入口，不是本轮的缺陷。
4. **处置轴与状态轴解耦**：`DEFER_TO_HUMAN` 的落点是 SUCCEEDED，不是「等人」态。在册 8 态（DEC-04 甲 零扩枚）描述的是<b>这次 run 的执行结果</b>，而「工单草稿待审批」属业务态，由 `WorkflowStage.PENDING_APPROVAL` 与工单表承载。两者混成一轴会让「run 失败」与「等人批」无法区分——前者要告警，后者是正常流转。
