# D64 测试报告（终轮 mvn-15，含真库/真容器臂）

生成时刻=2026-12-17 16:55　仓库=`E:\AI\project\AI-Learning-two-lp\M6-Java-ds`　模块=`D64\D64_AW_BD`

**总判定**：`mvn -o test`（`D64_BOOT_RUN=true`）→ **Tests run: 256, Failures: 0, Errors: 0, Skipped: 1，BUILD SUCCESS**（exit=0）。原始日志 `logs\D64\mvn-15-fullreg-boot.txt`（187600 字节）。

## 1. 统计口径

- **例数口径**＝surefire 逐类 `Tests run` 之和（17 个测试类，逐类相加＝256，与末行汇总同值，无嵌套重复计数）。
- **Skipped 口径**＝1 例，为 `McpGenerationHygieneTest` 的 G8b 臂（`previousModuleIsUntouched`）。该臂按 `assumeTrue` 门控：M6 新仓内不存在 D61／D62 前代模块源码目录，故判 **NOT RUN**，不得读作通过（DEC-06 甲 的拆分口径：G8a 恒执行并已 PASS）。
- **PASS／FAIL／NOT RUN 四分**：本报告只使用这三档 ＋ BLOCKED；本代无 BLOCKED 项。
- 运行前置：`JAVA_HOME=D:\SoftwareInstall\JDK\JDK21`、`MAVEN_OPTS=-Dfile.encoding=UTF-8 ...`、PowerShell 7、`mvn` 一律带 `-o`（离线）且必须在子模块目录执行。

## 2. 逐类结果（终轮）

| 测试族（DisplayName） | 例数 | Failures | Errors | Skipped | 判定 |
|---|---|---|---|---|---|
| D64 WF-1｜工作流拓扑闭合与图↔转移表双轨（S60–S83） | 24 | 0 | 0 | 0 | PASS |
| D64 WF-2｜节点契约表四要素与权威单点（S84–S92） | 9 | 0 | 0 | 0 | PASS |
| D64 WF-3a｜引擎链路不变量 I1–I4（S93–S101） | 9 | 0 | 0 | 0 | PASS |
| D64 WF-3b｜三枚状态枚举的封闭映射与权威同源（S102–S104） | 3 | 0 | 0 | 0 | PASS |
| D64 WF-4｜轨迹映射件、只追加纪律与编码自检（S105–S110） | 6 | 0 | 0 | 0 | PASS |
| WF-B 族｜two_workflow_run 真库（B1–B5，DEC-11 乙／DEC-10 甲） | 5 | 0 | 0 | 0 | PASS |
| D64 N 族｜原生 Tool Calling 基线（S01，8 枚挂载面；含 S34 同名双投） | 25 | 0 | 0 | 0 | PASS |
| D64 M 族｜MCP server 面扩至只读七枚（S03–S07） | 16 | 0 | 0 | 0 | PASS |
| X 族｜两面结果形制与逐字段对照（S08–S15） | 23 | 0 | 0 | 0 | PASS |
| E 族｜错误语义跨面矩阵（S16–S20） | 16 | 0 | 0 | 0 | PASS |
| D64 B/D 族｜真容器真传输 MCP 调用流程（S26–S33） | 24 | 0 | 0 | 0 | PASS |
| D64 Z 族｜MCP 工具面零第二套逻辑（S21–S25，源码静态扫） | 18 | 0 | 0 | 0 | PASS |
| V5-B/G 族｜未声明能力面确定性拒绝（DEC-07 甲行为矩阵） | 42 | 0 | 0 | 0 | PASS |
| V5-G 族｜MCP v5 冻结基线守卫（清单复算＋常量对账） | 13 | 0 | 0 | 0 | PASS |
| C 族｜写面正向与 MCP 面零写暴露（S49–S55，DEC-09 乙） | 7 | 0 | 0 | 0 | PASS |
| V5-G/H 族｜代次卫生与行尾口径 | 9 | 0 | 0 | 1 | PASS（1 例 NOT RUN） |
| V5-H 族｜身份表名权威与凭据卫生 | 7 | 0 | 0 | 0 | PASS |
| **合计** | **256** | **0** | **0** | **1** | **BUILD SUCCESS** |

本代净新增例数 = **56 例**（WF-1 24 ＋ WF-2 9 ＋ WF-3a 9 ＋ WF-3b 3 ＋ WF-4 6 ＋ WF-B 5），测试类净新增 **6 件**；其余 200 例为迁入骨架的在册回归面，本代只做枚数／名单连带，未改其语义。

## 3. mvn 台账（`logs\D64\`，全部保留未删）

| 轮次 | 文件 | 目的 | 结果 |
|---|---|---|---|
| mvn-01 | `mvn-01-baseline.txt` | 迁移基线（骨架原样） | 198 例／3F／1E／32skip，BUILD FAILURE（四枚红项＝迁移期证据资产缺位／判据代际不适配） |
| mvn-02 | `mvn-02-workflow-compile.txt` | 工作流设计件首编 | 464 源件 SUCCESS |
| mvn-03 | `mvn-03-dec09-compile.txt` | DEC-09 扩面主码 | 469 源件 SUCCESS（37s） |
| mvn-04 | `mvn-04-dec09-testcompile.txt` | 扩面后测试连带面 | SUCCESS |
| mvn-05 | `mvn-05-dec11-compile.txt` | DEC-11 建表件 | **474 源件 SUCCESS** |
| mvn-06 | `mvn-06-wf-testcompile.txt` | WF 测试族首编 | 18 件，1 处方法引用错（已修） |
| mvn-07 | `mvn-07-wf-family.txt` | WF 族首跑 | 51 例／4F（四枚均为测试侧错判） |
| mvn-08 | `mvn-08-wf-family.txt` | WF 族二跑 | 51 例／1F（S108 空裁决臂） |
| mvn-09 | `mvn-09-full-regression.txt` | 全量回归 | 251 例／2F／1E／33skip；2 枚红已定位并修 |
| mvn-10 | `mvn-10-wfboot-compile.txt` | WF-B 真库臂 test-compile | 19 件 SUCCESS |
| mvn-11 | `mvn-11-wfboot.txt` | WF-B 首跑 | 5 例／1F（B4 索引序——测试侧排序口径错，已修） |
| mvn-12 | `mvn-12-wfboot.txt` | WF-B 复跑 | **5/5 PASS**，BUILD SUCCESS |
| mvn-13 | `mvn-13-boot-mcp.txt` | 在册 boot 三族合跑 | 36 例／0F／0E（B/D 24 ＋ C 7 ＋ WF-B 5），BUILD SUCCESS |
| mvn-14 | `mvn-14-fullreg.txt` | freeze 清单生成前全量 | 256 例／1F／1E／37skip（两枚红＝`McpV5FreezeGuardTest` 缺清单，属既定顺序） |
| mvn-15 | `mvn-15-fullreg-boot.txt` | **终轮全量（含真库真容器）** | **256 例／0F／0E／1skip，BUILD SUCCESS** |

## 4. 基线红项的处置对账（mvn-01 四枚 → mvn-15 全清）

| 红项 | 根因分类 | 处置 | 终轮判定 |
|---|---|---|---|
| `McpGenerationHygieneTest.mainTreeResidueIsWhitelisted:68` | 判据代际不适配（本代新文件名不在白名单） | 白名单补入本代净新增件（7 枚口径） | PASS |
| `McpGenerationHygieneTest.previousModuleIsUntouched:244` | 迁移期证据资产缺位（M6 新仓无 D61／D62 模块） | 拆臂：G8a 恒执行（在册件未被改动）＋ G8b `assumeTrue` 记 NOT RUN | PASS ＋ 1 NOT RUN |
| `McpV5FreezeGuardTest.manifestMatchesSources:73` | 缺 `docs\evidence\D64\freeze\freeze-manifest.json` | 全源码落定后用 Java 现算生成（与守卫同 `split("\n")` 口径） | PASS |
| `McpV5FreezeGuardTest.exposedToolNamesAreSingleSourced:147` | 同上（清单 `exposedTools` 缺失） | 清单现取 `EXPOSED_TOOLS` 7 枚，三源集合等值 | PASS |

四枚红项均为**迁移期资产缺位／判据代际不适配**，非业务缺陷；本代未为此放宽任何判据（冻结判据改为"现算补齐资产"，见 `freeze-manifest.json`）。

## 5. WF-B 真库臂逐帧（B1–B5）

| 臂 | 判据 | 实测 |
|---|---|---|
| B1 | 8 步全链落库后逐列回读与 `RunResult` 一致 | `node_path=AUTHZ>CLASSIFY>CONTEXT_LOAD>RETRIEVE>RISK_GATE>EMIT>APPROVAL>AUDIT`、`node_count=8`、`verdict=ANSWER`、`final_stage=APPROVED`、`failure_code=[]`（空串非 `NA`）、`audited=true` |
| B2 | 越权拒绝链必须记业务轴 | `node_path=AUTHZ>AUDIT`、`verdict=DENIED`、`final_stage=DENIED`、`failure_code=TOOL_DENIED_ROLE`；收口轴 `ANSWER/TOOL_OK` 未入表 |
| B3 | `uk_two_workflow_run_id` 拦重复 | 二次写抛 `org.springframework.dao.DuplicateKeyException`，表内该 `run_id` 仍恰 1 行 |
| B4 | 真库列形制＝DDL 声明 | 15 列全 NOT NULL、列名列序与 DDL 同、`utf8mb4_0900_ai_ci`、索引集＝`PRIMARY/idx_two_workflow_run_tenant/idx_two_workflow_run_trace/uk_two_workflow_run_id`、零凭据列 |
| B5 | 读面语义 | `countByTenant(本租户)≥1`、空租户=0、不存在 `run_id`=空集（空结果≠失败） |
| 收尾 | 合成数据归零 | `DELETE tenant_id LIKE 'two-fixture-%'` 影响 4 行，残留 0 行 |

## 6. 数据对账（DEC-11 乙 授权范围自证）

建表前后（`docs\evidence\D64\db\ddl-workflow-run.md`）：

| 表 | 前态行数 | 后态行数 |
|---|---|---|
| `two_auth_principal` | 0 | 0 |
| `two_spare_part_stock` | 0 | 0 |
| `two_ticket_approval` | 41 | 41 |
| `two_ticket_draft` | 0 | 0 |
| `two_vector_chunk_index` | 8 | 8 |
| `two_vector_index_task` | 3 | 3 |
| `two_workflow_run` | 不存在 | **存在，0 行** |

boot 轮之后（`docs\evidence\D64\db\residue-after-boot.md`）：`two_auth_principal`／`two_ticket_draft`／`two_workflow_run` 的 `two-fixture-` 合成行均为 **0**；`two_ticket_approval` 的 `two-fixture-` 前缀行 **41 与建表前态同值**——该 41 行为**前代遗留观测行**（本次未增未删），本代授权范围不含前代夹具清理，故如实登记为遗留项（见 `verify\adjudication.md` §4），未擅自 DELETE。

`two_` 前缀表由 6 枚增至 7 枚，除新增表外零库面差异 ✓ 与 DEC-11 乙"仅新建那一张表"的授权边界一致。

## 7. 遗留与不可达断言（如实登记）

- `WorkflowRunRecorderTest` 的 `COUNT_MISMATCH`／`PATH_OVERFLOW` 两臂**结构不可达**：`RunResult` 是 record，无法被匿名子类覆写 `size()`，故该两枚拒绝态只能由手工 `new` 结果触发，测试内标 NOT RUN。
- G8b 前代模块未改动臂 NOT RUN（原因见 §1）。
- 真库的 D63 侧数据源（PG `192.168.200.153:5432`、Redis `127.0.0.1:6379`）本轮 TCP 探针可达，但 D64 的工作流轨迹面不依赖 PG/Redis，未做业务级读写验证。
- `two_ticket_approval` 的 41 枚前代遗留行未清理（越界，待用户裁决）。
