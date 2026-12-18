# D65 裁决登记（DEC-01…16）＋ 执行期偏差清单

用户裁决原话：**「全部按推荐」**（对 `docs/temp_docs/D65/D65-项目迭代任务书Prompt-工作流状态机与合法转换.md` §14 十六项）；另授权「跑 boot」；预算原话「优先保证项目迭代完成与质量，不以 token 预算、mvn 轮次、冒烟测试次数打断迭代质量」；临时件「不要自动删除，交给用户自己决定是否删除」。

## 1. 裁决 → 落地证据

| DEC | 甲（推荐案）内容 | 落地状态 | 实测证据 |
|---|---|---|---|
| 01 | 新建 `two_workflow_state` 一枚 | 已执行，exit 0 | `db/ddl-workflow-state.md`：表数 56→57、新增集 `[two_workflow_state]`、16 列、索引行 6 |
| 02 | 授权锁死「仅新建该表＋`two-fixture-` 前缀合成数据＋当代清理，不碰既有表」 | 遵守 | 建表前后既有 7 枚 `two_` 表行数漂移 0 枚；终轮后本表 0 行、既有表计数不变 |
| 03 | 独立 8 值执行状态轴（不复用 `WorkflowStage`） | 已实装 | `WorkflowRunState.java`（6003B/145 行）；SM-1 12 例 |
| 04 | `current_node` ＋ `step_seq` 双列互检 | 已实装 | `WorkflowStateRecorder.java:202, 216, 221, 226-228, 231, 237` 六处节点闸 |
| 05 | DB 乐观锁 CAS ＋ 零外键 | 已实装 | `MybatisWorkflowStateRepository.java:93-95, 111-113`；DDL 外键命中 0（SM-6） |
| 06 | 自建 `WS-` 事件键（禁借 `idempotency_record`） | 已实装 | `WorkflowStateEventPolicy`（`EVENT_PREFIX`／`KEY_BODY_LENGTH=32`／`KEY_MAX_LENGTH=64`）；SM-4 8 例 |
| 07 | `error_code` ＋ 512 摘要列，不存 Prompt／凭据 | 已实装 | 摘要敏感闸＋整词边界裸摘要判定；SM-6 8 例 |
| 08 | 实质读法：零凭据明文／零凭据摘要，文件完整性哈希豁免 | 已按此判定 | 全部证据件 sha256 保留且通过 SM-6 闸 |
| 09 | 允许 RUNNING 自环带守卫 | 已实装 | `WorkflowStateRecorder.java:237`（自环节点 ∈ {RETRIEVE, RISK_GATE, APPROVAL}） |
| 10 | 授权跑 boot（现有 profile、零 pom、零密钥） | 已执行 | `logs/D65/mvn-05-sm-boot-arm.txt` 8/8；`mvn-07/09` 全量含 boot；`db/boot-workflow-state.md` |
| 11 | 只修 2 类迁移伪影（`D65_AW_BD` 错名＋`DEV--` 残干） | 已修 | 实际改动面 6 件 25 处（见 §2 偏差 4）；残留命中 0 |
| 12 | 基线 3 枚红项处置（G8a 改判据＋freeze 现算重锚） | 已处置 | mvn-06 102/0F/0E；hygiene 9 例、V5-G 13 例、V5-G/H 9 例全绿 |
| 13 | 不扩 MCP 工具面（在册 7 枚只读） | 遵守 | `freeze-manifest.json`：`exposedTools`＝7 枚（含 `assess_request_risk`），与终轮守卫一致 |
| 14 | 不接主链路（`EquipmentChatService` 零改） | 遵守 | `verify/change-surface.md` §2／§4：未触碰面零 M／零 ?? |
| 15 | 零 commit／零 push／零删除 | 遵守 | HEAD 仍 `e557792`；porcelain 13 条＝`M` 7 ＋ `??` 6，`D`／`R`／`A`＝0 条；`-- D64`＝0 条；删除 0 件 |
| 16 | 前代 41 枚夹具行与 5 件 jsonl 不动 | 遵守 | `two_ticket_approval` 41 行恒定（建表前后与终轮后三次一致） |

## 2. 执行期偏差登记（14 项，均为"实测推翻写码前预估"类，无越界）

| # | 预估（任务书／扫描件） | 实测终值 | 处置 |
|---|---|---|---|
| 1 | 拒绝码族 13 枚 | **27 枚**（73 处命中／28 token／剔 1 枚 javadoc 前缀） | 交付物②改前缀族表；文档标注口径 |
| 2 | 索引结构：设计列 5 枚键定义 | 库面 `information_schema` 返 **6 行**（复合键第二列单独成行），返回序≠DDL 声明序 | SM-B 比对改按（索引名, 序号）归一；DDL 与设计的键定义本身零偏差（`db/ddl-workflow-state.md` L83-89） |
| 3 | DDL 越界关键字 `contains` 判定 | 裸 `contains('UPDATE')` 误报本表 `updated_at` | 改词边界正则；偏差入操作指南 §7.3 |
| 4 | 迁移伪影「5 件 24 处」 | **6 件 25 处**（`WorkflowContracts.java:32` 错名＋5 件 `DEV--` 24 处） | 全量改；零残留复扫 |
| 5 | 摘要敏感判定可直接命中裸摘要 | 非整词边界时 64 位串漏判（SM-6 首轮假绿） | 改 `\b[0-9a-f]{32,}\b` |
| 6 | SM-6 判据可直接扫源文件 | 注释文本（如 javadoc 提 `JdbcTemplate`）字面命中 | 加 `codeOnly()` 去注释；DDL 面剔注释与单引号字面量 |
| 7 | SM-5 基线版本 `running()` 后 version=0 | 实为 **version=1／step=2**（`running()` 已推进一格） | 重算基线；偏差 2 例首红 |
| 8 | SM-5 并发目标态可固定选一非终态 | 必须按当前状态派生合法后继；唯一后继为 AUDIT 时须回落当前节点 | 改目标态派生规则 |
| 9 | 终态闸与幂等判定先后未定 | **终态闸前置**（终态拒绝同键重放） | 设计定案，SM-3-7 钉死 |
| 10 | `mermaidIds()` 方向＝枚举名→别名 | 实为**别名→枚举名**（需 invert） | 生成器 invert；偏差入 §7.2 |
| 11 | 索引比对可按 DDL 声明序 | `information_schema` 返回序为按索引名分组（`PRIMARY` 首位） | 改字典序比对；SM-B 首红 |
| 12 | `WF_STATE_CAS_CONFLICT` 为抛出码 | **无抛出点**（仓储层判负返 `false`） | 改写 `WorkflowStatePO.java:23` 注释为「调用方据此抛自家语义码（约定名）」；随后重跑 mvn-09 |
| 13 | 扫描件 §6「`two_auth_principal` 1 行」 | **0 行**（该数取 `TABLE_ROWS` 估算） | 双口径并列写入 `verify/residue-after-terminal-boot.md`；扫描件加注 |
| 14 | 终轮 skip 恒为 2 枚 | G7 受执行序影响（帧未生成时 skip）；帧在册后转 PASS ⇒ **终轮 1skip** | 以 `mvn-09` 为唯一权威，`mvn-07/08` 作过程证据 |

## 3. 未回改事项（登记不擅动）

- `src/main/resources/db/schema-two-workflow-run.sql` L2／L5／L13 仍含 `D64`／`docs/evidence/D64/` 字样：属 D64 建表的历史归因注释，语义正确（该表确由 D64 建），按「不回改既有件注释」处理，待用户裁决是否纳入修正面。
