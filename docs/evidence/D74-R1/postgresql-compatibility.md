> 统一基线：Git HEAD（整改执行时）=`007c298ad285fac556609ce8c3e3392bf0ea5122`；整改 commit=本件集随附独立提交（见 `closure-report.md`，不覆盖基线，不 push）。
> 环境：Windows 本机；JDK 21；Maven 3.9.16（-o -B）；MySQL 127.0.0.1:3306/ai_db（MySQL 9.7）；凭据经环境变量注入，不入任何本件。
> 分类：REAL-DB=真实 MySQL；MOCK=单测桩；FIXTURE=two-fixture-* 租户（用后归零）；NOT RUN=未执行。
# D74-R1 ｜ postgresql-compatibility.md（P2-1 PG 兼容）

- 全账见 `pg/compat-matrix-static.md`（本件按名录归位）。

## 1. 状态总览

| 面 | 结果 | 分类 |
| --- | --- | --- |
| DDL 方言矩阵（workflow 系 8 件实测 token 枚举） | 已落——反引号/AUTO_INCREMENT/UNIQUE KEY/DATETIME(6)/COMMENT/ENGINE+utf8mb4_0900_ai_ci，逐项 PG 移植要点+风险级 | 静态分析 |
| 运行期 SQL 方言面 | workflow 全树 `ON DUPLICATE|UTC_TIMESTAMP|IFNULL|GROUP_CONCAT|jdbcTemplate` **0 命中**；MyBatis-Plus wrapper + Java 时钟参数绑定 = 方言无关 | 静态分析（实测 grep） |
| 核心状态迁移/CAS/幂等键/恢复查询的 PG 真跑 | **NOT RUN**——5432 通但六候选凭据全拒 | NOT RUN |

## 2. 明确标记（禁宣称双库支持）

- 当前支持面=**仅 MySQL 9.7 真跑验证**。PG 兼容为"静态可移植、待真跑"状态。
- 高成本项：`utf8mb4_0900_ai_ci` 无 PG 对应物；列级 COMMENT 需拆 `COMMENT ON`（机械工作量）。

## 3. 用户可提供项（解锁真跑）

PG 主机/端口/用户/口令（环境变量注入）。到位后按 `pg/compat-matrix-static.md` 第 4 节三步计划执行（改写 8 件 PG 方言件 → 空库两轮重放对账 → AR/RF+boot 族 PG 驱动轮）。