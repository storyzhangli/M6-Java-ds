# D74-R1 证据 ｜ P1-2 同键并发收口（UnexpectedRollbackException 窄窗）

- 批次：D74-R1-p12（2026-12-27，本地 MySQL 127.0.0.1:3306/ai_db；凭据经环境变量注入，不入本件）
- 性质：本代唯一主码改动 + 双账面（单测 RF 族 + 真库 boot 臂 E2E-20）

## 1. 主码改动（最小面）

文件：`src/main/java/com/zl/d74/workflow/approval/ApprovalSuspensionService.java`

- `submit()` 事务尾部落任务段捕获 `UnexpectedRollbackException`（同键并发下他事务先提交、本事务被标记回滚的在册窄窗），交新方法 `submitConflictFallback`。
- `submitConflictFallback` 四分支（全部收口为在册形态，禁裸抛、禁静默放行）：
  1. 幂等轴 prior 裁决已存在 → `DUPLICATE_REPLAYED` 重放形，携胜者审批号与胜者终态（approved/rejected 同路）。
  2. 重读视图显示草稿已定稿且非本键（他键位移形，在册 L251 同形）→ `DUPLICATE_REPLAYED` 位移形透传视图态与 approvalId；禁把视图当本次 approve 结果再走放行判定。
  3. 仍待审 → 交 `decideAfter` 正常收口。
  4. 矛盾形（视图与台账互斥）→ 抛 `AP_FLOW_RETRYABLE_CONFLICT` 防御下限。
- 关断位、既有 decide 链、outbox 直通臂（无事务口）零变化。

## 2. 单测账面：ResumeConcurrentFallbackTest（RF 族 5/5 绿）

命令：`mvn -o -B test -Dtest=ResumeConcurrentFallbackTest`（日志 `logs/D74/r1-run-04.log` 起迭代史，终态 run-04 BUILD SUCCESS）

| 臂 | 判据 | 结果 |
| --- | --- | --- |
| RF-01 | fallback 返回 DUPLICATE_REPLAYED（approved 胜者），败方零认领零派发 | PASS |
| RF-02 | 驳回胜者：decision.draftStatus 透传 REJECTED | PASS |
| RF-03 | 他键定稿位移（view=APPROVED 且本键无裁决）→ 在册判定收口，不裸抛 | PASS |
| RF-04 | 双回滚窄窗 → 收口为未生效在册形态（无 UnexpectedRollback 透穿） | PASS |
| RF-05 | 直通装配零变化（驳回臂走 REJECT_CLOSED，不进入 catch） | PASS |

- 夹具要点：R3Reader 二段翻转（首读恒 null、重读返回 flip + approvalReads==2 自证臂）——否则被段 1 八道闸拦截、进不了 fallback（迭代教训见 r1-run-05/06 日志）。

## 3. 真库账面：E2E-20（ApprovalResumeHardeningBootTest，boot 门控）

- 形制：真 MySQL + 真线程并发同键 approve，断言**修复形零 THROW**（两侧均收口为在册形态、无 UnexpectedRollbackException 透穿）+ 台账唯一胜者。
- 结果：随 R3 族 run-10 批 **7/7 全绿**（批次 D74-R1-r3boot-06，详见 `db/boot-r3-hardening.md`）。

## 4. 回归无退化

- AR 族（ApprovalResumeReliabilityBootTest 相邻回归集）16/16 绿；DR 族 5/5 绿（r1-run-04）。
- R2 boot 族 8/8 回归绿（r2recheck-01）——证 catch 扩展对既有批准链零扰动。
- 全量口径见 `regression/full-regression.md`。

## 5. 边界

- 本改动只收口 UnexpectedRollbackException 窄窗；其余异常面沿在册分类（IllegalStateException=TERMINATE 类为在册故障语义，非 bug，见 R3 过程留痕段）。
- 验收第 9 条合规：以上为真实依赖（真库真线程）+ 单测双账面，非以增加测试数量替代真实验证。