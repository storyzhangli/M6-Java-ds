# R2｜恢复任务状态机、重试策略与可靠性流程（现算）

- 生成器：`ApprovalResumeDeliverablesTest#DR-02`
- 批次 ID：`UNKNOWN（未注入 D74_BATCH_ID）`（P2-01 第 4 条）
- 数据源：`ResumeTaskStatus`／`ResumeTaskPolicy`／`ResumeFailureKind` 运行时枚举 + `MybatisResumeTaskRepository` 源码 + `schema-two-approval-resume-task.sql`
- 统计口径：任务态枚数 = 5；合法边 = 7；终态 = 2；失败种 = 5（可重试 2）；DDL 列数 = 20（唯一键 1 + 普通索引 3）

## 一、状态图（graph TD，边集来自代码）

```mermaid
graph TD
  PENDING["PENDING seq=1"]
  PROCESSING["PROCESSING seq=2"]
  SUCCEEDED["SUCCEEDED seq=3 终态"]
  FAILED["FAILED seq=4"]
  TERMINAL["TERMINAL seq=5 终态"]
  PENDING --> TERMINAL
  PENDING --> PROCESSING
  PROCESSING --> TERMINAL
  PROCESSING --> FAILED
  PROCESSING --> SUCCEEDED
  FAILED --> TERMINAL
  FAILED --> PROCESSING
```

边集（现算，禁手写）：`PENDING→TERMINAL` `PENDING→PROCESSING` `PROCESSING→TERMINAL` `PROCESSING→FAILED` `PROCESSING→SUCCEEDED` `FAILED→TERMINAL` `FAILED→PROCESSING` 

## 二、重试与租约策略（全部读自在册常量）

| 参数 | 值 | 作用 |
|---|---|---|
| 任务键前缀 | `ART-` | 与 `DR-`／`WFS-` 同族可辨 |
| 默认最大次数 | 3 | 超过即 TERMINAL |
| 上限护栏 | 9 | 构造期拒绝异常预算 |
| 退避阶梯(ms) | [30000, 120000, 600000] | 第 n 次取 min(n-1, 档数-1) |
| 认领租约(ms) | 900000 | 过期由 reclaimStale 回收补收 |
| 无任务标记 | ``（空串，非 NA） | 兼容 R1 构造点不建任务的形制 |

## 三、失败种→处置

| ResumeFailureKind | Action | 落地 |
|---|---|---|
| `BLANK_CONTINUATION` | RETRY | 回 FAILED 排 next_attempt_at |
| `RUNTIME_FAILURE` | RETRY | 回 FAILED 排 next_attempt_at |
| `BUSINESS_REJECT` | TERMINATE | 直接 TERMINAL 转人工 |
| `STATE_CONFLICT` | TERMINATE | 直接 TERMINAL 转人工 |
| `NONE` | TERMINATE | 成功臂占位，不产生处置（禁与 null 混用） |

## 四、异常形状→失败种（真对象现算）

| 异常形状 | 映射 ResumeFailureKind | 在册依据 |
|---|---|---|
| `DuplicateKeyException` | `STATE_CONFLICT` | 唯一键冲突＝已存在（视为并发／重放） |
| `IllegalStateException` | `STATE_CONFLICT` | 状态不变量冲突 |
| `DataAccessException` | `RUNTIME_FAILURE` | 运行故障（瞬时） |
| `IllegalArgumentException` | `BUSINESS_REJECT` | 业务拒绝（重试必然同果） |
| 其它 `RuntimeException` | `RUNTIME_FAILURE` | 未分类运行故障 |

## 五、可靠性流程（graph TD）

```mermaid
graph TD
  A["审批事实 + 恢复任务（同一事务，ApprovalResumeOutbox）"] --> B["findDue(status,now) 到期扫描"]
  B --> C["claim：version 与 attempt_no 双 CAS 领取租约"]
  C -->|判负| D["CLAIM_LOST 静默退出（并发对手接管）"]
  C -->|判胜| E["执行续链（新 runId，不消耗链级预算）"]
  E -->|成功| F["transition → SUCCEEDED"]
  E -->|撞唯一键| G["读回分流：真重放补跑／半开补写／读不到抛瞬时冲突"]
  E -->|抛错| H["kindOf→dispositionOf：FAILED 排队 或 TERMINAL 转人工"]
  H --> I["transition 写 last_error_code 与净化摘要（≤256）"]
  C -->|租约过期| J["reclaimStale 批量回 FAILED 并留 RS_RESUME_LEASE_EXPIRED"]
  F --> K["审批事实不回滚（恢复失败不撤销已成立的裁决）"]
  I --> K
```

## 六、CAS／回收谓词证据（源码抽词，非复述）

- 仓储实现里出现过的条件构造器与列（现算去重，共 18 项）：`eq(task_key)` `eq(tenant_id)` `eq(draft_id)` `eq(version)` `eq(attempt_no)` `in(status)` `set(status)` `set(claimed_at)` `set(updated_at)` `set(next_attempt_at)` `eq(status)` `set(version)` `set(last_error_code)` `set(last_error_summary)` `set(finished_at)` `lt(claimed_at)` `isNotNull(next_attempt_at)` `le(next_attempt_at)` 
- 关键闸：源码含 `version` 轴与 `claimed_at` 轴（缺任一即为假乐观锁／无租约）。
- 认领实现定位：`public boolean claim(String taskKey, int expectedVersion, int expectedAttemptNo,`

## 七、边界（防误读）

- 本代<b>没有</b>调度器：`findDue`／`reclaimStale` 由显式调用驱动，定时轮询属后续接入项。
- 表 `two_approval_resume_task` 由一次性执行器建出（`docs/temp_docs/D74/D74R2SchemaApply.java`），<b>未</b>纳入启动期 schema 初始化——环境重建需手工执行，已登记风险台账。
- 恢复失败不回滚审批：审批是既成事实，恢复是后置副作用；两件事的原子边界不同。
