> 统一基线：Git HEAD（整改执行时）=`007c298ad285fac556609ce8c3e3392bf0ea5122`；整改 commit=本件集随附独立提交（见 `closure-report.md`，不覆盖基线，不 push）。
> 环境：Windows 本机；JDK 21；Maven 3.9.16（-o -B）；MySQL 127.0.0.1:3306/ai_db（MySQL 9.7）；凭据经环境变量注入，不入任何本件。
> 分类：REAL-DB=真实 MySQL；MOCK=单测桩；FIXTURE=two-fixture-* 租户（用后归零）；NOT RUN=未执行。
# D74-R1 ｜ database-bootstrap.md（P1-4 启动期数据库结构管理）

- 全账见 `db/ddl-bootstrap-empty.md`（本件按名录归位）。

## 1. 管理方式裁决

- **版本化 DDL + 文档化手工执行**（不引 Flyway/Liquibase——本阶段裁决：非必需基础设施，且启动期自动 DDL 被在册禁令覆盖）。
- 事实登记：主码**无启动期 schema runner**（无 spring.sql.init 生效面、无自动建表件；`src/main/resources/db/schema-*.sql` 共 14 件 = 版本化交付件，启动不建表）。

## 2. 空库启动验证（REAL-DB，批 r1-bootstrap-01，工具 D74R1BootstrapCheck.java）

- 形制：connector-j 9.7.0 直连 → 临时库 `d74_r1_boot_ddl_check` → 14 件 schema-*.sql 字典序两轮重放（`rollback-*.sql` 属数据回滚件，排除并写明口径）→ 表数一致 + `uk_two_approval_resume_task_key` 恰 1 → DROP DATABASE。
- 结果：**BOOTSTRAP_RESULT=PASS**；库面残留 0。
- 「重复初始化不破坏已有数据」= 两轮重放同表数成立（CREATE TABLE IF NOT EXISTS 单语句形制，8 件 workflow 系全部实测仅此一句式，零 DROP/TRUNCATE/ALTER/DML）。

## 3. 新环境执行步骤（文档化契约）

1. 建库（utf8mb4/0900_ai_ci）。
2. 按字典序执行 `src/main/resources/db/schema-*.sql` 14 件（幂等，可重跑）。
3. 校验：表存在 + `SHOW INDEX` 唯一键名在册。
4. 禁生产无保护删重建：本件集零 DROP 面（rollback-* 件不参与建库路径，已写明）。

## 4. 边界

- 测试库 ai_db 的表由前代人工建立（D-02 在册留痕）；本项验证的是"新环境可按文件重建"，不改变既有库。