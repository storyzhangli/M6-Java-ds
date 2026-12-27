> 统一基线：Git HEAD（整改执行时）=`007c298ad285fac556609ce8c3e3392bf0ea5122`；整改 commit=本件集随附独立提交（见 `closure-report.md`，不覆盖基线，不 push）。
> 环境：Windows 本机；JDK 21；Maven 3.9.16（-o -B）；MySQL 127.0.0.1:3306/ai_db（MySQL 9.7）；凭据经环境变量注入，不入任何本件。
> 分类：REAL-DB=真实 MySQL；MOCK=单测桩；FIXTURE=two-fixture-* 租户（用后归零）；NOT RUN=未执行。
# D74-R1 ｜ audit-consistency.md（P1-1 JSONL 与数据库审计一致性）

## 1. 一致性语义（明确声明，禁混淆）

- 介质 A=数据库（two_ticket_approval/two_workflow_state/two_approval_resume_task，事务域）。
- 介质 B=JSONL 审批台账（docs 面 append-only 文件，**不在事务域**）。
- 语义=**可恢复对账形，非原子提交形**：DB 回滚时 JSONL 已追写的行**不会自动消失**（鬼影行）。本代不宣称"两介质原子一致"。

## 2. 三种失败面的处理策略（在册）

| 面 | 行为 | 补偿 |
| --- | --- | --- |
| JSONL 写失败 | 不吞：在册异常面收口（台账为审计辅助件，失败不改 DB 裁决语义） | DB 为唯一权威账 |
| DB 提交失败/回滚 | JSONL 可能留有鬼影行（文件不参与回滚） | reconcile：逐行按 approval_id 回查 two_ticket_approval，缺席=审计待核销项 |
| 进程中断 | 崩溃点账由 DB 残行（PROCESSING+租约）承载；恢复链 P2-2 实测接管 | 见 `process-crash-recovery.md` |

## 3. 故障注入实测（E2E-21，REAL-DB，批 r3boot-06）

- 并发臂窗口实测：审批行增量=1，台账行增量=1；**鬼影行实数=0**（本夹具窗内）。
- 鬼影形定义与核销口径已入 `db/boot-r3-hardening.md`（frame 段）——文件不参与事务撤销=在册风险如实登记，非已修复为原子。
- E2E-07B：事务内抛错时 DB 三面（审批/任务/草稿）零残留，同时登记"JSONL 不回滚"边界。

## 4. 边界

- 本项给出的是**设计说明+故障注入实测**；不宣称杜绝鬼影（append-only 物理性质），宣称点是：不一致可检测（回查对账）、可归属（approval_id 键）、权威面唯一（DB）。