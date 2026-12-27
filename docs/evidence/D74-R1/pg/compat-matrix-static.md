# D74-R1 证据 ｜ P2-1 PostgreSQL 兼容静态矩阵（真跑=NOT RUN）

- 批次：D74-R1-p21（2026-12-27）
- 范围：Workflow 阶段 8 表系 DDL + 主码运行期 SQL 面（ticket/审批/恢复/状态机链）。
- 真跑结论：**NOT RUN**——本机 5432 端口通，但 PG 凭据六候选全拒（登录失败/挂起各案已留痕 P0 扫描记录）。**用户可提供项：PG 主机、端口、用户、口令（经环境变量注入）**，提供后可按本件第 4 节计划补真跑。

## 1. DDL 方言 token 面（实测枚举，Select-String 全命中）

8 件 schema 文件（approval-resume-task / ticket-approval / ticket-draft / workflow-state / workflow-run / workflow-recovery / mainline-step / route-decision）**完全同形**，每文件 MySQL 特异 token 集合一致：

| token | 实例 | PG 移植要点 | 风险 |
| --- | --- | --- | --- |
| 反引号标识符 | 全列 `xxx` | 改双引号或直接去引号（小写裸名两侧等价） | 低 |
| `AUTO_INCREMENT` | `id BIGINT NOT NULL AUTO_INCREMENT` | `GENERATED ALWAYS AS IDENTITY`（或 BIGSERIAL） | 低 |
| `PRIMARY KEY`/`UNIQUE KEY` | 各表 1+2 枚 | `UNIQUE KEY x (…)` → `CONSTRAINT x UNIQUE (…)` | 低（机械改写） |
| `DATETIME(6)` | created_at/updated_at/next_attempt_at/lease_until 等 | PG 接受 `datetime` 为 `timestamp` 别名；`DATETIME(6)` 与 timestamp(6) 精度等值 | 低 |
| `COMMENT '…'` 列级 | 全列 | PG 不支持行内 COMMENT → 拆 `COMMENT ON COLUMN`（可剥离不影响建表） | 中（工作量非语义） |
| `ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci` | 表尾 | PG 无对应子句，整段删除；collation 需以库级 LC_COLLATE/ICU 近似 | 中 |
| `DEFAULT ''` / `DEFAULT 0` | last_error_code/attempt_no | PG 原生支持 | 无 |

**登记在册事实**：utf8mb4_0900_ai_ci 是 MySQL 9.x 专有 collation，PG 无逐一对应物；两线（one/two）PG 迁移均受此口径约束，属既有版本化交付件形态，非本代新增回归。

## 2. 运行期 SQL 方言面（主码，实测 grep）

- `src/main/java/com/zl/d74/**/workflow/**` 全树扫描 `ON DUPLICATE|UTC_TIMESTAMP|UNIX_TIMESTAMP|DATE_FORMAT|IFNULL|GROUP_CONCAT|jdbcTemplate`：**0 命中**。
- 写读路径全部走 MyBatis-Plus wrapper：`eq/in/le/ge/ORDER BY updated_at/.last("LIMIT n")`——LIMIT n 为 PG 通用语法；时间比较全部由 Java 层 `clock.now()`（LocalDateTime）作**参数绑定**，不依赖 SQL 端时间函数。
- 结论：**运行期 SQL 面对 PG 方言无关**；迁移成本集中在第 1 节 DDL 文件的机械改写（8 件，含 knowledge 面另计），主码零改动。

## 3. 并发语义面（PG 迁移需复核项，静态登记）

- CAS 行锁：主码以 `UPDATE … WHERE version=?` 谓词收口，READ COMMITTED 下 MySQL/PG 行为等价；PG 的 EvalPlanQual 语义对该形制同样安全。
- `findDue` 谓词（`status='PENDING' OR (status='FAILED' AND next_attempt_at<=now)`，参数绑定）：两库均走 (status, next_attempt_at) 组合索引可移植。
- 未使用 `SELECT … FOR UPDATE SKIP LOCKED`（在册：认领靠 CAS 乐观位，非悲观锁）→ 无相关方言差异。

## 4. 真跑计划（凭据到位后执行，当前 NOT RUN）

1. 按第 1 节改写 8 件 DDL 为 PG 方言件（新版本化文件，不改 MySQL 原件）。
2. 空库两轮重放 + 表数/唯一键对账（同 MySQL P1-4 形制，见 `db/ddl-bootstrap-empty.md`）。
3. 跑 AR/RF 族 + boot 族（datasource 换 PG 驱动）一轮全量。

## 5. 边界声明

本件为**静态分析 + 凭据缺失登记**，未执行任何 PG 实例交互；所有 token 命中数以实测 grep 为准，禁止以本件推断"P2-1 已验收通过"。