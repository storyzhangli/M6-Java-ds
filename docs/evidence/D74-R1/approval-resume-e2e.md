> 统一基线：Git HEAD（整改执行时）=`007c298ad285fac556609ce8c3e3392bf0ea5122`；整改 commit=本件集随附独立提交（见 `closure-report.md`，不覆盖基线，不 push）。
> 环境：Windows 本机；JDK 21；Maven 3.9.16（-o -B）；MySQL 127.0.0.1:3306/ai_db（MySQL 9.7）；凭据经环境变量注入，不入任何本件。
> 分类标记约定：REAL-DB=真实 MySQL；MOCK=单测桩；FIXTURE=夹具租户（two-fixture-* 前缀，用后归零）；NOT RUN=未执行。
# D74-R1 ｜ approval-resume-e2e.md（P0-1 审批恢复真实 DB E2E）

## 1. 核查面（任务书逐条 → 实测臂）

| 要求 | 实测臂 | 分类 | 结果 |
| --- | --- | --- | --- |
| 审批通过 ↔ 恢复任务创建一致性（真实 MySQL） | E2E-07A（R2，r2recheck-01） | REAL-DB | 审批行+1 且任务行+1 同批落盘 PASS |
| 拒绝不产生恢复任务 | E2E-15（R3，run-10） | REAL-DB | 驳回臂真库零任务 PASS |
| 重复审批事件不重复建任务 | E2E-08（R2 真唯一键）+ E2E-20（R3 并发形） | REAL-DB | 预插行不被覆盖、同键行数=1 PASS |
| 任务执行后状态收敛 | E2E-12（真主链收口）+ E2E-16（重试至 TERMINAL） | REAL-DB | PASS |
| 事务回滚时审批事实与任务不一致防护 | E2E-07B | REAL-DB | 审批行 0／任务行 0／草稿态未变；JSONL 不参与回滚＝在册登记（见 `audit-consistency.md`）PASS |
| 同键并发审批与重复提交 | RF 5 臂（MOCK 收口形）+ E2E-20（REAL-DB 真线程） | MOCK+REAL-DB | 零 THROW、唯一胜者 PASS |

## 2. 事务边界在册事实（本代实测钉死，禁洗）

- `submit()` 审批落库与 outbox→任务创建同事务；approve 在 submit 尾部**同步首试派发**——任务行不可能以 PENDING 现世（run-05 串扰根因）。
- 门控：`D74_BOOT_RUN=true` 才执行 boot 族；关断态全 skip（152 账面之一部）。

## 3. 关键 SQL 记录形（夹具租户内对账，用后归零）

- 每臂前后：`SELECT COUNT(*) FROM two_ticket_approval|two_approval_resume_task WHERE tenant_id='two-fixture-d74-r2|r3'` 增量断言；全部臂末四表 residual=0（Q.java 独立复核 0/0/0/0）。

## 4. 失败与风险

- 本项无未闭失败。过程红账（run-05~09 六轮迭代的根因链）完整留痕 `db/boot-r3-hardening.md` 过程段——均为夹具构造对在册语义的误读，非主码 bug（其中 IllegalStateException=TERMINATE 直通为在册故障分类）。