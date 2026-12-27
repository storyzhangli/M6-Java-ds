> 统一基线：Git HEAD（整改执行时）=`007c298ad285fac556609ce8c3e3392bf0ea5122`；整改 commit=本件集随附独立提交（见 `closure-report.md`，不覆盖基线，不 push）。
> 环境：Windows 本机；JDK 21；Maven 3.9.16（-o -B）；MySQL 127.0.0.1:3306/ai_db（MySQL 9.7）；凭据经环境变量注入，不入任何本件。
> 分类标记约定：REAL-DB=真实 MySQL；MOCK=单测桩；FIXTURE=夹具租户（two-fixture-* 前缀，用后归零）；NOT RUN=未执行。
# D74-R1 ｜ recovery-reliability-e2e.md（P0-2 恢复可靠性真实 DB E2E）

## 1. 八臂逐项核对（R2 族，批 D74-R1-r2recheck-01，全 REAL-DB）

| 臂 | 判据 | 结果 |
| --- | --- | --- |
| E2E-07A | 批准后同事务双落盘 | PASS |
| E2E-07B | 事务内抛错三面零残留 | PASS |
| E2E-08 | 真唯一键 uk_two_approval_resume_task_key 重复键行数=1 | PASS |
| E2E-09 | 真 CAS 双认领恰 1 胜（两执行者并发=唯一有效） | PASS |
| E2E-10 | 半开中断：租约过期 reclaimStale→FAILED→补收轴≥1 | PASS |
| E2E-11 | 重试退避梯（FAILED+next_attempt_at） | PASS |
| E2E-12 | 真主链端到端收口 SUCCEEDED | PASS |
| E2E-13/14 | 重复派发／重复事件业务副作用幂等 | PASS |

## 2. R3 强化面（批 D74-R1-r3boot-06，全 REAL-DB）

| 臂 | 判据 | 结果 |
| --- | --- | --- |
| E2E-16 | 裸 RuntimeException 必败两轮 → TERMINAL 且不再排重试 | PASS |
| E2E-17 | claim→PROCESSING 后陈旧版本迟到写判负＋双阳性对照（transition 边闸先于 CAS 在册形） | PASS |
| E2E-18 | findDue 四形（含 FAILED 到期阳性对照；SUCCEEDED/TERMINAL 排除） | PASS |
| E2E-22 | 调度边界四事实（见 `recovery-scheduling.md`） | PASS |

## 3. 数据库状态对账

- 认领/租约/重试/完成/失败各臂均按 (status, attempt_no, next_attempt_at, version) 四列前后对账；夹具租户残留归零。
- 并发连接与真实事务：E09/E20 用真线程真 DataSource；E2E-17 迟到写用真 version 快照复放。

## 4. 失败与风险

- 「旧执行者迟到响应不覆盖新执行者」=E2E-17 全绿闭合；无未闭项。
- dispatchDue 返回值口径=收口 SUCCEEDED 数（非取走数）——断言按此写，属口径登记非缺陷。