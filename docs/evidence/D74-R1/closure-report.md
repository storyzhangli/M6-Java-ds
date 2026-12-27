> 统一基线：Git HEAD（整改执行时）=`007c298ad285fac556609ce8c3e3392bf0ea5122`；整改 commit=本件集随附独立提交（见 `closure-report.md`，不覆盖基线，不 push）。
> 环境：Windows 本机；JDK 21；Maven 3.9.16（-o -B）；MySQL 127.0.0.1:3306/ai_db（MySQL 9.7）；凭据经环境变量注入，不入任何本件。
> 分类：REAL-DB=真实 MySQL；MOCK=单测桩；FIXTURE=two-fixture-* 租户（用后归零）；NOT RUN=未执行。
# D74-R1 ｜ closure-report.md（结案账）

## 1. 逐项状态（对照任务书 §四 九条验收）

| # | 项 | 状态 | 证据 |
| --- | --- | --- | --- |
| 1 | 审批事实↔恢复任务一致性 | **PASS** | approval-resume-e2e.md |
| 2 | 真实库并发领取/重复派发 | **PASS** | recovery-reliability-e2e.md |
| 3 | 多租户无法越权 | **PASS** | cross-tenant-isolation.md |
| 4 | JSONL×DB 一致性与失败策略 | **PASS**（设计声明+实测，非原子宣称） | audit-consistency.md |
| 5 | 同键并发零重复副作用/异常收口 | **PASS** | idempotency-concurrency.md |
| 6 | 触发机制与初始化工程契约 | **PASS**（契约=无调度器现状登记+接入说明；无自动 DDL 现状+手工件流程） | recovery-scheduling.md / database-bootstrap.md |
| 7 | PG 与真进程崩溃独立结果 | 崩溃 **PASS**；PG **NOT RUN**（凭据缺失，静态矩阵已落） | process-crash-recovery.md / postgresql-compatibility.md |
| 8 | 七类场景+全量不退化 | **PASS**（1161/0F/0E/152 vs 基线 1149/0F/0E/145；+12=新增臂，skip+7=R3 门控态） | test-report.md |
| 9 | 不以数量替代真实验证 | **PASS**（R2 补缺口核对+E2E-20 真线程+crash 真 JVM+空库真重放；RF 族仅作假绿防线） | 各件分类标记 |

## 2. 改动清单（主码 1 件）

- `ApprovalSuspensionService.java`：submit catch UnexpectedRollbackException + submitConflictFallback（本代唯一主码改动）。
- 新增测试 2 类：ResumeConcurrentFallbackTest（RF 5）、ApprovalResumeHardeningBootTest（R3 boot 7）。
- 在册 8 件证据文件=boot 族 designed 现算刷新（批次/臂账/采样键归真），逐件 diff 已审，无敏感信息。

## 3. 未闭风险与后轮候选

1. **PG 真跑**——待用户提供凭据（主机/端口/用户/口令），计划在册。
2. **真调度器接入**（D75 立题）：@Scheduled 薄壳+关断位+活体臂；reclaimStale 审计计数随迁。
3. **DISABLED 真臂/开闸 soak**（R2 批文组四对 two 线口径：仅登记，commit 后另议）。
4. 墙钟版崩溃窗口（不拨前真等租约）NOT RUN，可复跑。
5. JSONL 鬼影行=设计性接受（对账可核销），非缺陷修复项。

## 4. Git 账

- 基线 commit=`007c298ad285fac556609ce8c3e3392bf0ea5122`（R01 验收件，不动）。
- 整改 commit=本件集独立提交（§6 授权；hash 见 `git log -1`，tip 叠加于 007c298 上，不 push）。
- 提交前检查：status 12 项（主码 1+测试 2+在册证据刷新 8+D74-R1 件集）/ diff 全审 / 敏感扫描（凭据零入文件，log-masking 件仅 ***** 形）——PASS。
- temp_docs 与 logs 为 git 忽略面，盘上保留，交用户处置。