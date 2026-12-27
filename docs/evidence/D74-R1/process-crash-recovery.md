> 统一基线：Git HEAD（整改执行时）=`007c298ad285fac556609ce8c3e3392bf0ea5122`；整改 commit=本件集随附独立提交（见 `closure-report.md`，不覆盖基线，不 push）。
> 环境：Windows 本机；JDK 21；Maven 3.9.16（-o -B）；MySQL 127.0.0.1:3306/ai_db（MySQL 9.7）；凭据经环境变量注入，不入任何本件。
> 分类：REAL-DB=真实 MySQL；MOCK=单测桩；FIXTURE=two-fixture-* 租户（用后归零）；NOT RUN=未执行。
# D74-R1 ｜ process-crash-recovery.md（P2-2 真实进程崩溃恢复）

- 全账见 `db/crash-recovery-real.md`（本件按名录归位）。

## 1. 形制合规声明（对照任务书第 5 条执行原则）

- **独立 JVM 进程**：Start-Process 真 java.exe（phase1 pid=18444 / phase2 pid=4176），非线程模拟。
- **可控崩溃点**：关联轴 RUNNING 半开位（executor 注入的 associationRunId 行），与在册半开面同位。
- **强制终止**：`Stop-Process -Force`（kill -9 等价，无 hook/无收尾），ALIVE=False 复核。
- **重启验证**：全新 JVM 走 reclaimStale→退避→dispatchDue 收口。
- **区分三类**：进程崩溃=本件实证（PASS）；数据库断连/外部服务超时=既有 AR 族超时臂形（在册），不在本件重复宣称。

## 2. 结果账（批 D74-R1-r3c-run-03，UTC）

`residual=PROCESSING try1 ver1 → reclaimStale=1 → dispatchDue=1 → finalTask=SUCCEEDED try2 ver4 → finalAxis=SUCCEEDED@NAUDIT → VERIFY=PASS`

## 3. 崩溃前后数据库对账

- 崩溃前：task PROCESSING（租约持有）+ 关联轴 RUNNING@EMIT（半开）。
- 崩溃后（phase2 初读）：同值残行跨 JVM 可见——**账不丢**。
- 收口后：task SUCCEEDED + 轴 SUCCEEDED@AUDIT；副作用幂等——续链恰 1 次（contSuccess 桩计数断言），四表夹具残留 0/0/0/0（Q.java 独立现算）。

## 4. 失败与风险

- run-01 finalAxis 打错轴（挂起轴≠关联轴）致 FAIL 一轮，根因与修正全留痕 `db/crash-recovery-real.md` 第 4 节——非主码问题。
- lease/backoff 拨前=在册等价形；墙钟版（真等 15min 租约）NOT RUN，driver 支持复跑，按需另批。