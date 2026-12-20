# 架构件｜路由层工作流图与节点契约

> D67 附加证据件（供两件技术文档引用）　生成时刻=2026-12-20 13:08:58
>
> 全部数字由 `D67Deliverables` 现算自 `target/classes` 字节码与 `RouteFixture` 名册，未经人手转录；与 `RT-1`～`RT-M` 测试族同一入口，测试全绿等价于本件为真。

```mermaid
graph TD
  IN["RouteRequest 入站：本轮文本＋历史＋建单位＋身份投影"]
  SC["IntentScorer 打分：词锚按出现计分"]
  FA["事实轴叠加：复用 EquipmentFacts 只读投影"]
  CF["RouteConfidence 定档：整数阈值 top 与 margin"]
  LOW{"档位为 LOW 或并列?"}
  CLA["CLARIFY 兜底轨：不派发，回显澄清"]
  AU["RouteAuthorization 判闸：NONE/CONTEXT/SCOPE/ROLE/WRITE"]
  GATE{"闸是否放行?"}
  DENY["拒绝轨：既有失败码归因，零执行体触碰"]
  DIS["派发轨：分支与绑定工具入主链前置"]
  JR["RouteDecisionJournal 落 two_route_decision 一行"]
  ML["WorkflowMainline 六枚链：N1..N8"]
  IN --> SC --> FA --> CF --> LOW
  LOW -->|是| CLA
  LOW -->|否| AU --> GATE
  GATE -->|否| DENY
  GATE -->|是| DIS
  CLA --> JR
  DENY --> JR
  DIS --> JR --> ML
```

节点契约（输入／输出／失败态／可重复执行条件，全部现算自源码）：

| 节点 | 输入 | 输出 | 失败态 | 可重复执行条件 |
|---|---|---|---|---|
| `IntentScorer.score` | 文本、`EquipmentFacts`（可 null）、建单位 | `RouteSignals`（8 项，含 5 键分数图） | 无异常出口（null 文本由 `RouteRequest` 归一） | 纯函数，同入参必同结果（RT-5 重复 5 次全等） |
| `RouteConfidence.of` | topScore、margin | HIGH／MEDIUM／LOW | 非负性由台账侧校验 | 与 `top_score`／`margin` 可互算自证（仓储闸门拒不可反推行） |
| `IntentRouter.route` | `RouteRequest`（身份投影必需） | `RouteDecision`（分支／裁决／档位／派发／失败码／信号／理由） | `RT_REQUEST_PRINCIPAL_ABSENT`；身份不自洽 `RT_PRINCIPAL_INCOHERENT` | 零端口注入 ⇒ 无副作用，可任意重放 |
| `RouteAuthorization.authorize` | 闸位、`RoutePrincipal` | allow／deny＋既有失败码 | 越册闸位 `RT_BRANCH_OFF_AXIS` | SCOPE／ROLE／WRITE 三档身份缺席统一给 CONTEXT 码（RT-4-02） |
| `RouteDecisionJournal.toRow` | 决策＋trace／tenant／session＋时钟 | `RouteDecisionPO` 14 列 | 列轴不自洽即抛 | 时钟由调用方注入，禁组件内取系统时钟 |
| `MybatisRouteDecisionRepository.append` | `RouteDecisionPO` | 1＝新行／0＝同 trace 等值重放 | `RT_LEDGER_REJECT_*` 8 类；意外返回 `RT_LEDGER_APPEND_UNEXPECTED` | 同 trace 八列全等幂等返 0；不等拒写不改 |

衔接面（本代零改动，仅在其前置一层）：

- 主链链长常量：happy=7、denied=2、classifyFailed=3、clarify=5、noEvidence=6、draft=8（`RT-M-07` 现读全等）。
- 路由层对 `workflow.mainline` 的 import 面只允许 `MainlineClock` 一枚（`RT-M-03`），即「借时钟不借拓扑」。
- 台账互检轴：`trace_id` 与 `two_tool_call_ledger`／`two_mainline_step` 同轴，可按一次请求串起「判定→派发→工具调用→步序」。

生成于 2026-12-20 13:08:58
