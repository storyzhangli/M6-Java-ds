> 统一基线：Git HEAD（整改执行时）=`007c298ad285fac556609ce8c3e3392bf0ea5122`；整改 commit=本件集随附独立提交（见 `closure-report.md`，不覆盖基线，不 push）。
> 环境：Windows 本机；JDK 21；Maven 3.9.16（-o -B）；MySQL 127.0.0.1:3306/ai_db（MySQL 9.7）；凭据经环境变量注入，不入任何本件。
> 分类：REAL-DB=真实 MySQL；MOCK=单测桩；FIXTURE=two-fixture-* 租户（用后归零）；NOT RUN=未执行。
# D74-R1 ｜ cross-tenant-isolation.md（P0-3 恢复扫描多租户隔离）

## 1. 隔离策略（在册机制 + 实测）

- 身份轴：租户来自服务端可信上下文；`ApprovalFlowContext` 身份轴闸——非空、≤VARCHAR(64)、禁幂等轴分隔符；客户端自报 tenantId 无通路（请求体字段不参与恢复面判定，实测：异值自报不改写落库 tenant_id）。
- 扫描谓词：`findDue(now, limit)` 返回集由 `dispatchDue(limit, approver, tenantId)` 按租户收敛（三参形）；E2E-18/R2 臂实测异租户到期行零触达。
- 系统级面：`reclaimStale()` 为跨租户回收（租约过期接管），**在册即系统级扫描**——授权依据=租约判据（claimed_at+CLAIM_LEASE_MILLIS=900_000ms 过期）而非租户旁路；每次回收行必进 claim→CAS 通道，不存在"无主执行"。审计留痕=行内 version/attempt_no 单调账＋回收即 FAILED+退避重排（不直接执行他租户任务体，复派仍经租户收敛的 dispatchDue）。

## 2. 越权实测矩阵（REAL-DB，批 r3boot-06 / r2recheck-01）

| 臂 | 判据 | 结果 |
| --- | --- | --- |
| E2E-19 | 双租户夹具（two-fixture-d74-r3 / -r3-b）各自 resetToDue 到期形，A 租户 dispatchDue 对 B 租户行零触达 | PASS |
| R2 跨租户对照 | two-fixture-d74-r2-foreign 对照行不被本租户扫描收口 | PASS |
| 任务 ID 绕过 | 手工随机 taskKey 行必 `RS_TASK_MISSING`（ResumeJob 8 参不含 taskKey，派发键由 job 轴重推导）——ID 不直通执行 | PASS |
| 并发领取租约形 | E2E-09 双执行者并发仅一胜，且各自租户谓词内 | PASS |
| 重试遵守隔离 | E2E-16 FAILED+next 重排队仍只在归属租户扫描面出现 | PASS |

## 3. SQL 查询条件证据

- `MybatisResumeTaskRepository.findDue`：`WHERE (status='PENDING' OR (status='FAILED' AND next_attempt_at IS NOT NULL AND next_attempt_at<=?)) ORDER BY next_attempt_at LIMIT n`——PENDING 分支恒到期为在册语义（run-07 实测钉死）。
- 租户收敛发生在 dispatchDue 的 approver/tenant 上下文注入与 job 键推导，非 WHERE 内嵌（登记口径：越权防护尺=副作用轴恒零，在册）。

## 4. 失败与风险

- 无未闭失败。注意：reclaimStale 的跨租户形如未来引入真调度器，应保留审计计数臂（当前无调度器=E2E-22 事实）。