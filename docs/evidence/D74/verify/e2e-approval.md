# D74 交付物｜人工审批端到端判据件（现算）

- 生成器：`ApprovalFlowDeliverablesTest#DL-03`
- 批次 ID：`UNKNOWN（未注入 D74_BATCH_ID）`（P2-01 第 4 条；未注入即 UNKNOWN）
- 判据来源：`ApprovalFlowBootTest` 源码扫描（@Test 枚数与 E2E 编号为在册事实，非手写）
- 门控变量：`D74_BOOT_RUN=true`；夹具租户：`two-fixture-d74-approval` 的 e2e 变体 `two-fixture-d74-e2e`
- 统计口径：@Test 枚数 = 6（只数独占一行的裸 `@Test`，排除 `@TestInstance`／`@TestPropertySource`）；E2E 编号枚数 = 6（现算自源码，非手写）

## 一、判据清单

| 编号 | 判据（必须逐条在真库成立） | 单元面已覆盖 | boot 证据回读 |
|---|---|---|---|
| E2E-01 | 批准：草稿 APPROVED ＋ 关联行 SUCCEEDED@AUDIT 且 draft_id＝真实 DR- ＋ 双载体各＋1 ＋ 挂起行不动 | AS-03 | 待跑 |
| E2E-02 | 驳回：REJECTED ＋ 关联行 CANCELLED ＋ 理由原文只在 comment ＋ 台账只留摘要 | AS-04/FS-07 | 待跑 |
| E2E-03 | 重复批准：201 回显 ＋ 审批行数仍 1 ＋ 关联行版本不涨 ＋ effective 行仍 1 | AS-05/AB-04 | 待跑 |
| E2E-04 | 无权限：在册 AccessGuard 先拒 ＋ 三表零行增 ＋ 挂起行不动 | AB-03 | 待跑 |
| E2E-05 | 审批过期：WINDOW_LAPSED ＋ 库内仍 PENDING_APPROVAL ＋ 无关联行 | AB-05/AP-09 | 待跑 |
| E2E-06 | 挂起行已终态：RESUME_FAILED＋STATE_NOT_PAUSED＋审批行 0＋草稿态不动＋终态行未改写（R2 收紧，R1 期望审批行 1） | AB-06/FS-05 | 待跑 |

## 二、本次运行判定

- 状态：<b>NOT RUN（本轮门 `D74_BOOT_RUN` 未开，boot 族未执行；证据件缺失，不得作为本轮通过依据）</b>
- 门控 `D74_BOOT_RUN` 当前值 = null
- 本轮批次 `D74_BATCH_ID` = null（未注入 → 不可归属）
- 证据件内批次 ID = 无标识 → UNKNOWN（R1 遗留件形制，不回填历史件冒充本轮）
- 批次可归属（本轮批次 == 证据件批次） = false
- boot 证据件存在 = false（路径 `docs/evidence/D74/db/boot-approval-flow.md`）
- 证据件 E2E 留痕条数 = 0/6
- 其余 two_ 表行数漂移集 = []（非空即 FAIL）
- 判据口径（R2 修正）：门未开 ⇒ 一律 NOT RUN；门已开但批次不可归属 ⇒ 仍 NOT RUN；<b>不存在「证据文件在＝通过」的路径</b>（R1 形制缺陷，本件已封）。
- 复现命令（PowerShell）：

```powershell
$env:D74_BOOT_RUN='true'
Set-Location -LiteralPath 'E:\AI\project\AI-Learning-two-lp\M6-Java-ds\D74\D74_MAASR'
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B test '-Dtest=ApprovalFlowBootTest'
```

## 三、覆盖边界（防误读）

- 已验：草稿建键→挂起→人工裁决→关联行恢复／收口→三载体对账的完整真库链路。
- 刻意未验（本件口径内）：批准后<b>真主链</b>——R1 六臂的续链口是计数桩，只证「批准臂恰好调用一次，其余臂 0 次」；真跑 D66 主链的证据在 R2 臂 E2E-12，见 `docs/evidence/D74/db/boot-resume-reliability.md`（与本件同一批次时方可交叉引用）。
- 环境未验：本机无 PostgreSQL 相关分支，本族全部走 MySQL 9.7.0 在册实例。
