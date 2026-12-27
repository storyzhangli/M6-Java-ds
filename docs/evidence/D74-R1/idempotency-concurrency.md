> 统一基线：Git HEAD（整改执行时）=`007c298ad285fac556609ce8c3e3392bf0ea5122`；整改 commit=本件集随附独立提交（见 `closure-report.md`，不覆盖基线，不 push）。
> 环境：Windows 本机；JDK 21；Maven 3.9.16（-o -B）；MySQL 127.0.0.1:3306/ai_db（MySQL 9.7）；凭据经环境变量注入，不入任何本件。
> 分类：REAL-DB=真实 MySQL；MOCK=单测桩；FIXTURE=two-fixture-* 租户（用后归零）；NOT RUN=未执行。
# D74-R1 ｜ idempotency-concurrency.md（P1-2 同键并发异常收口）

- 全账见 `db/concurrency-p1-2.md`（内容同源，此件按名录归位）。要点：

## 1. 预期返回语义（明确化）

同键并发败方 = 既有结果重放（`DUPLICATE_REPLAYED` 携胜者审批号/终态）或明确可重试冲突（`AP_FLOW_RETRYABLE_CONFLICT` 防御下限），**不统一吞异常**、不裸抛 UnexpectedRollbackException、不静默放行。

## 2. 异常分类表（本代收口面）

| 触发形 | 收口 | 账面 |
| --- | --- | --- |
| prior 裁决已存在 | DUPLICATE_REPLAYED 重放形 | RF-01/02 |
| 他键定稿位移 | DUPLICATE_REPLAYED 位移形（透传视图态） | RF-03 |
| 双回滚窄窗仍待审 | decideAfter 正常收口 | RF-04 |
| 视图×台账矛盾 | AP_FLOW_RETRYABLE_CONFLICT | 防御下限 |
| 无事务口直通 | 不进入 catch（REJECT_CLOSED 沿旧） | RF-05 |

## 3. 结果对账（无重复副作用）

- RF 5/5（MOCK 双账面）＋ E2E-20（REAL-DB 真线程）：同键并发不重复创建工单/审批单/恢复任务——四表行数增量与台账唯一胜者断言全绿；夹具残留归零。
- 回归：AR 16/16、DR 5/5、R2 boot 8/8（r2recheck-01）证 catch 扩展零扰动；全量 1161/0F/0E。