# R2｜恢复可靠性端到端判据件（现算）

- 生成器：`ApprovalResumeDeliverablesTest#DR-04`
- 批次 ID：`UNKNOWN（未注入 D74_BATCH_ID）`（P2-01 第 4 条）
- 判据来源：`ApprovalResumeReliabilityBootTest` 源码扫描 + `docs/evidence/D74/db/boot-resume-reliability.md` 回读
- <b>同轮次序声明</b>：本族（DR）在同一次 mvn 内<b>先于</b> boot 族执行（surefire 报告时间戳可查），故本件回读到的 boot 件内容属<b>上一完成轮</b>。同批次连跑两轮即可自洽（第二轮读到第一轮的 boot 件＝本轮批次）；本轮 boot 件的权威对账位是 mvn 日志与 `verify/test-report.md` §3（报告脚本在 mvn 结束后现算，不受类序影响）
- 统计口径：裸 `@Test` 枚数 = 8；现算臂编号集合 = [E2E-07, E2E-08, E2E-09, E2E-10, E2E-11, E2E-12, E2E-13, E2E-14, E2E-07A, E2E-07B]（10 枚）

## 一、本轮判定

- 状态：<b>NOT RUN（本轮 `D74_BOOT_RUN` = null，R2 boot 族未执行）</b>
- 本轮门控 `D74_BOOT_RUN` = null
- 本轮批次 `D74_BATCH_ID` = null（未注入）
- R2 证据件批次 = D74-R1-r2recheck-01；可归属 = false
- R1 证据件批次 = UNKNOWN（R1 形制无批次标识，历史不可还原处如实标 UNKNOWN）
- 臂收口登记 8/8 = true
- 判据规则（四档，无「证据件在＝通过」路径）：门未开→NOT RUN；门开且证据缺失→FAIL；门开但批次不可归属→NOT RUN；批次可归属且臂账齐→PASS。

## 二、八臂判据与在册证据位置

| 臂 | 判据（必须逐条在真库成立） | 证据件留痕 |
|---|---|---|
| E2E-07A | 批准后审批行 +1 且恢复任务行 +1（同批落盘） | 已留痕 |
| E2E-07B | 事务内抛错：审批行 0／任务行 0／草稿态未变（JSONL 不回滚已登记） | 已留痕 |
| E2E-08 | 真唯一键：预插行不被覆盖，同键行数 = 1 | 已留痕 |
| E2E-09 | 真 CAS：并发双认领成功数 = 1/2 | 已留痕 |
| E2E-10 | 半开中断形：租约过期 reclaimStale → FAILED → 补收轴写 ≥1 | 已留痕 |
| E2E-11 | 同键并发双请求：审批行 +1 且续链调用增量 = 1（不重复恢复） | 已留痕 |
| E2E-12 | <b>真跑 D66 主链</b>：按续链 runId 落行 step>0 且按 run＋租户双回收 | 已留痕 |
| E2E-13 | 续链抛错：审批不回滚、任务留码与净化摘要、重试补做后 SUCCEEDED | 已留痕 |
| E2E-14 | 五形非法请求：非法臂审批行／任务行均 0，草稿态未变 | 已留痕 |

## 三、覆盖边界

- 已验：同事务原子性、唯一键、并发 CAS、租约回收、真主链、异常收口、零写前置（均为真库 MySQL 9.7.0，非 Testcontainers／非 H2）。
- 未验：跨进程 kill -9（以 SQL 回拨 `claimed_at` 等价构造）；定时调度器（本代无）；模型面为 `app.ai.mode=mock`。
- 交叉引用：`docs/evidence/D74/db/boot-resume-reliability.md`（逐臂留痕原件）。
