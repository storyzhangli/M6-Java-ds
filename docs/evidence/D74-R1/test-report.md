> 统一基线：Git HEAD（整改执行时）=`007c298ad285fac556609ce8c3e3392bf0ea5122`；整改 commit=本件集随附独立提交（见 `closure-report.md`，不覆盖基线，不 push）。
> 环境：Windows 本机；JDK 21；Maven 3.9.16（-o -B）；MySQL 127.0.0.1:3306/ai_db（MySQL 9.7）；凭据经环境变量注入，不入任何本件。
> 分类标记约定：REAL-DB=真实 MySQL；MOCK=单测桩；FIXTURE=夹具租户（two-fixture-* 前缀，用后归零）；NOT RUN=未执行。
# D74-R1 ｜ test-report.md（全量与各批账面总表）

## 1. 全量回归（对齐 R01 基线 1149 口径）

- 命令：`mvn -o -B test`（目录 `D74/D74_AW_SA`，无 `D74_BOOT_RUN`＝与基线同门控口径）
- 结果：**Tests run: 1161, Failures: 0, Errors: 0, Skipped: 152；BUILD SUCCESS；Total time 35.5s**
- 日志：`logs/D74/r1-fullreg-01.log`（git 忽略面，盘上保留）
- 对账：1161 = 基线 1149 + RF 族 5 + R3 boot 族 7（新增）；152 skip = 基线 145 + R3 族 7 臂门控关断 + 1 臂既有门位差（逐项＝门控形，非新增退化）。
- 判定：**PASS（无退化）**；R01 七类场景（S 族）账面全部在 1161 内绿。

## 2. boot 真库专项批（D74_BOOT_RUN=true + MYSQL_PASSWORD 注入，同条命令）

| 批 | 族 | 结果 | 日志 |
| --- | --- | --- | --- |
| D74-R1-r3boot-06 | R3 ApprovalResumeHardeningBootTest（E2E-15~22） | **7/7 绿** | r1-run-10.log |
| D74-R1-r2recheck-01 | R2 ApprovalResumeReliabilityBootTest（E2E-07~14） | **8/8 绿** | r2recheck-01 |
| run-04 | RF ResumeConcurrentFallbackTest | **5/5 绿** | r1-run-04.log |
| run-04 | DR（既有恢复回归族） | **5/5 绿** | r1-run-04.log |

- DR 复核（前代遗留疑点）：run-04 绿在 R3 类创建前；本轮全量 1161 含 DR 且 0F → 现算臂账无失配，风险关闭。

## 3. 专项真跑工具账

| 项 | 结果 | 证据 |
| --- | --- | --- |
| P1-4 空库 DDL bootstrap | **PASS**（14 件两轮重放、表数一致、uk 恰 1、DROP 自清残留 0） | `db/ddl-bootstrap-empty.md`；r1-bootstrap-01.log |
| P2-2 真进程崩溃恢复 | **VERIFY=PASS**（两独立 JVM、kill -9 等价、reclaimStale=1→dispatchDue=1→SUCCEEDED@AUDIT） | `db/crash-recovery-real.md`；r3c-p1c/p2c.out.log |
| P2-1 PG | 静态矩阵已落；**真跑 NOT RUN**（六候选凭据全拒） | `pg/compat-matrix-static.md` |

## 4. 分类汇总

- REAL-DB：R2/R3 boot 15 臂、RF E2E-20 形、crash driver、DDL bootstrap、租户隔离双臂。
- MOCK/FIXTURE：RF 族单测臂（R3Reader 桩）、S 族既有形态。
- NOT RUN：PG 真跑（唯一）；理由与补跑计划见 `postgresql-compatibility.md`。