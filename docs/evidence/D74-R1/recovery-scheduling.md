> 统一基线：Git HEAD（整改执行时）=`007c298ad285fac556609ce8c3e3392bf0ea5122`；整改 commit=本件集随附独立提交（见 `closure-report.md`，不覆盖基线，不 push）。
> 环境：Windows 本机；JDK 21；Maven 3.9.16（-o -B）；MySQL 127.0.0.1:3306/ai_db（MySQL 9.7）；凭据经环境变量注入，不入任何本件。
> 分类：REAL-DB=真实 MySQL；MOCK=单测桩；FIXTURE=two-fixture-* 租户（用后归零）；NOT RUN=未执行。
# D74-R1 ｜ recovery-scheduling.md（P1-3 恢复任务调度与触发边界）

## 1. 当前触发机制（实测四事实，E2E-22，REAL-DB boot）

1. **无调度器 bean**：`Class.forName("com.zl.d74.workflow.resume.WorkflowResumeScheduler")` → ClassNotFoundException（实测）。
2. 派发器**零 `@Scheduled`**：ResumeDispatcher 全类扫描无调度注解（且 final，禁洗）。
3. 现触发面=调用方显式 `dispatchDue(limit, approver, tenantId)` / `reclaimStale()`（测试与演示脚本调用）。
4. 无启动期自动扫描（无 CommandLineRunner 触发派发；P1-4 同证无 schema runner）。

**登记**：因此当前"恢复"=按需手工/外部触发形，**不是生产自动调度**——按任务书要求如实标注，禁把手工调用描述为调度已完成。

## 2. 调度接入接口与配置说明（不引 MQ）

推荐形制（下轮 D75 立题项，本代仅留接口契约不动主码）：
- 组件：单实例 `@Scheduled(fixedDelayString="...", initialDelayString=...)` 薄壳 or Spring `TaskScheduler` bean，调用序=`reclaimStale()` → `dispatchDue(n, approver, tenant)`。
- 配置键（预留）：`app.workflow.resume.schedule.enabled`（默认 false，matchIfMissing=false 单点关断，沿 AcceptanceConfiguration 在册形制）／`fixed-delay-ms`／`batch-limit`（1..RECLAIM_LIMIT=50）。
- 多实例并发保护：复用在册 CAS 认领（claim version 谓词）+ 租约（900_000ms）——两实例同扫必一方判负，无需选主组件。

## 3. 触发测试（重复调用/并发/租约）

- 重复调用安全：dispatchDue 幂等（收口后 SUCCEEDED/TERMINAL 不再被 findDue 取走——E2E-18 排除形实测）。
- 并发保护：E2E-09 双执行者恰一胜；E2E-17 迟到写判负。
- 租约机制：E2E-10 过期回收补收 + P2-2 跨进程 reclaimStale=1 实证。

## 4. 运行边界

- findDue PENDING 恒到期 + approve 同步首试 → 真实部署中"待调度窗口"仅存在于 FAILED 退避行；调度频率应与 ladder[0]=+30s 同量级，过密空扫（无副作用但耗连接）。
- 未验项：真 @Scheduled 接入后的抖动/优雅停机窗口（无调度器现状下无法真跑，NOT RUN，随 D75）。