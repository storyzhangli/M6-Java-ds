# D67-R2 扫描口径与基线件（开工前／收尾后双向实测）

生成时刻＝`Get-Date` 现取（见末行）　仓库=`E:\AI\project\AI-Learning-two-lp\M6-Java-ds`
子模块=`D67/D67_AW_RABB`（代际目录仅 1 枚模块，实测 `Get-ChildItem D67 -Directory`＝`D67_AW_RABB`）
Shell=PowerShell 7.6.4（本机无 Bash）

## 1. 目标仓判别（线级 §2.5 多命中处置）

| 候选 | 判别证据 | 结论 |
| --- | --- | --- |
| `AI-Learning-one\M6-Java\D67` | 该侧路由件符号为 `BranchRouter`／`RouteTarget`／`RuleIntentClassifier`，**无** `IntentRouter`／`RoutePrincipal` | 排除（与用户任务表符号名不符） |
| `AI-Learning-two-lp\M6-Java-ds\D67` | `IntentRouter.java`／`RoutePrincipal.java` 在册，且 R1 文档自述「本代未接管生产入口」 | **采纳** |
| `M5-Java-ds` | 代际只有 D55–D63，无 D67 | 排除 |

> 交付汇报须请用户确认该坐标（跨线数字、表名、裁决禁互推）。

## 2. 版本基线：M6 线实测值（禁由 M5 线推定）

| 项 | 实测来源 | 值 |
| --- | --- | --- |
| JDK | `D67\pom.xml:25-28` | `java.version=21`／`maven.compiler.release=21` |
| Spring Boot | `D67\pom.xml:18` | `3.5.16` |
| Spring AI | `D67\pom.xml:48` | `spring-ai.version=1.1.8` |
| MyBatis-Plus | `D67\pom.xml:29` | `3.5.17` |
| enforcer 闸门 | `D67\pom.xml` 属性段 | `3.3.0`，`enforce.java.range=[21,)`、`enforce.maven.range=[3.9,)` |
| 模型 SDK | 子模块 `pom.xml:42/48` | `dashscope 2.23.6`、`openai-java 4.107.0` |
| jsonschema | `D67\pom.xml:59-61` | `victools 4.38.0`（三件） |
| 工具链 | `mvn -v`／`git rev-parse` | Maven `apache-maven-3.9.16`（`-o` 离线）、Git `D:\SoftwareInstall\Git\cmd\git.exe` |
| 构建结果 | `mvn -o test` 全量 | `BUILD SUCCESS`，`EXIT=0`（见 `verify/D67R2-verify-matrix.md` §2 行 6） |

R2 **零 POM 改动**（`git status` 无 `pom.xml`，§4 同件）。

## 3. 入口接管缺口的开工证据（R2 改动前）

命令形制（同一方法可复现，禁改口径后与历史数字互推）：

```powershell
$main = Get-ChildItem "$gen\D67_AW_RABB\src\main\java" -Recurse -Filter *.java
@($main | Select-String -Pattern 'IntentRouter|RoutePrincipal' -List).Path
```

- 改动前实测：`IntentRouter`／`RoutePrincipal` 的 main 树引用者**全部落在 `workflow\route\**` 包内**
  （加 `tool\adapter\CatalogRouteDecisionAdapter`），`equipment\**` 与 `controller\**` 命中 **0**——
  即 R1 的路由层是"可调用但无人调用"的旁挂件。
- 文档侧同证：`docs/proj_docs/D67/D67-迭代全量-路由与业务分支.md:127`、
  `D67-技术指南-路由三分段与双闸模型.md:242` 明文「本代未接管生产入口／DEC-02 甲 下仅登记接管差异表」。

## 4. R2 收尾后的引用面（现算）

`Select-String -Pattern 'RouteEntryDispatcher' -List`（main 树）命中 **3 件**：

```
D67_AW_RABB\src\main\java\com\zl\d67\equipment\EquipmentChatService.java
D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\entry\RouteEntryConfiguration.java
D67_AW_RABB\src\main\java\com\zl\d67\workflow\route\entry\RouteEntryDispatcher.java
```

⇒ 业务入口首次成为路由件的引用者（P0-① 的结构侧证，与 `RE-S-08`/`RE-B-2` 的行为侧证互检）。

## 5. 计数矩阵（R2 后，逐条现算）

| 口径 | 值 | 命令要点 |
| --- | --- | --- |
| 代际 `*.java` 总数 | **583**（main 529＋test 54） | `Get-ChildItem -Recurse -Depth 14 -Filter *.java` |
| 其中 `workflow\route\**` | 20 件／**2173 行**（包根 17＋mapper 子包 1＋entry 子包 2） | `-match '\\workflow\\route\\'` ＋ `Get-Content` 计数 |
| 其中 `route\entry\**` | 2 件／**592 行** | 同上过滤 |
| 测试类数 | **49**（R1 44＋R2 5） | `target/surefire-reports/*.txt` 文件数 |
| 用例数 | **598**（R1 520＋R2 78） | surefire 首行求和，与 Maven 汇总行同值 |
| `Skipped` | 1（既有跨仓臂，`NOT RUN`） | 同上 |

## 6. 方法性修正（必须留痕，防下代复踩）

- **`-Depth` 截断在本代再次成立并被量化**：以代际目录 `D67` 为起点时，`-Depth 9` 得 **497**，
  `-Depth 14` 得 **583**，**差 86 件**全部位于 `com\zl\d67\...\**\**` 的深层包（如
  `knowledge\document\dto\*`、`workflow\route\entry\*`）。
  结论：本线任何"代际 java 数／符号命中数"必须**从 `src\main\java` 或 `src\test\java` 起扫**，
  或以 `-Depth ≥ 14` 起扫；只写"Depth 9 已足够"的前代记录不可信。
- 本 trace 内 PowerShell 连续踩坑（已验证）：字符串内 `$(…` 括号不配对会让整段脚本解析失败——
  须先把值赋给变量再拼串；`Get-ChildItem -Recurse` 无界递归在 GB 级仓上会超 120 s 转后台。
- surefire 控制台中文为 GBK 乱码，取证须读 `target/surefire-reports/*.txt` 文件而非 stdout。

## 7. 未实测／NOT RUN 清单

| 项 | 状态 | 原因 |
| --- | --- | --- |
| 真工具面返回业务行（`items>0`） | **NOT RUN** | 容器形状 `app.access.enabled=false` ⇒ 工具层一律 `TOOL_DENIED_CONTEXT`；要证需写 `two_auth_principal` 身份数据，越出本轮授权面 |
| 通用 chat 入口接管 | **NOT RUN**（范围外） | 本轮只接管设备入口（D6） |
| 主源码逐行 diff 归档件 | **未另落件**（遗留 L-1） | 工作树＋`git diff` 即真相，落第二份副本会造成双真相漂移；需要时以 `git diff -- D67/D67_AW_RABB/src/main/java/com/zl/d67/equipment/EquipmentChatService.java` 现取 |
| `two_route_decision` 表 DDL 复验 | 沿用 R1（`db/boot-route-decision.md`），本轮零 DDL | 未重复执行 |

---

本件生成时刻=2026-12-20 23:54:21（`Get-Date` 现取）；所有计数为命令现算值，非历史快照。
