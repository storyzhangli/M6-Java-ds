# R2｜审批前置校验时序与写前闸表（现算）

- 生成器：`ApprovalResumeDeliverablesTest#DR-01`（本文件由测试生成，禁手写回填）
- 批次 ID：`UNKNOWN（未注入 D74_BATCH_ID）`（P2-01 第 4 条）
- 闸序数据源：`ApprovalFlowPolicy#decidePreflight` 源码扫描 + `ApprovalFlowPolicy.PREFLIGHT_STAGES` 对账
- 统计口径：闸数 = 8（现算自源码 `// 闸 N` 注释块，与 PREFLIGHT_STAGES=8 逐字一致）；reason 码枚数 = 8；`Preflight.AXIS_WIDTH` = 12（判定输入轴数）
- 「写调用数＝0」的在册断言处数（本族源码 + 服务源码内 `assertEquals(0,`）= 15

## 一、时序（graph TD）

```mermaid
graph TD
  A["调用方 applyApproval(spec)"] --> B["ApprovalSuspensionService 三段序入口"]
  B --> C["ApprovalPreflightReader 只读装载 Preflight(12 轴)"]
  C --> D["ApprovalFlowPolicy.decidePreflight 8 道写前闸"]
  D --> E1["闸 1 拒绝码 AP_FLOW_PREFLIGHT_ARGS"]
  E1 --> F["直接 return：审批写调用数 0／台账 0／任务 0"]
  D --> E2["闸 2 拒绝码 AP_FLOW_NO_PAUSED_ROW"]
  E2 --> F["直接 return：审批写调用数 0／台账 0／任务 0"]
  D --> E3["闸 3 拒绝码 AP_FLOW_TENANT_MISMATCH"]
  E3 --> F["直接 return：审批写调用数 0／台账 0／任务 0"]
  D --> E4["闸 4 拒绝码 AP_FLOW_STATE_NOT_PAUSED"]
  E4 --> F["直接 return：审批写调用数 0／台账 0／任务 0"]
  D --> E5["闸 5 拒绝码 AP_FLOW_DRAFT_MISMATCH"]
  E5 --> F["直接 return：审批写调用数 0／台账 0／任务 0"]
  D --> E6["闸 6 拒绝码 AP_FLOW_ROLE_DENIED"]
  E6 --> F["直接 return：审批写调用数 0／台账 0／任务 0"]
  D --> E7["闸 7 拒绝码 AP_FLOW_DRAFT_INVISIBLE"]
  E7 --> F["直接 return：审批写调用数 0／台账 0／任务 0"]
  D --> E8["闸 8 拒绝码 AP_FLOW_IDEMPOTENT_REPLAY"]
  E8 --> F["直接 return：审批写调用数 0／台账 0／任务 0"]
  D --> G["八闸全过（返回 null）"]
  G --> H["TicketApprovalService 审批写入（唯一写入口）"]
  H --> I["ApprovalResumeOutbox：审批事实 + 恢复任务 同一事务"]
  I --> J["ResumeDispatcher 派发续链（任务态推进与审批解耦）"]
```

## 二、写前闸表

| 闸序 | 拒绝 reason 码 | 判定事件 | 语义 |
|---|---|---|---|
| 1 | `AP_FLOW_PREFLIGHT_ARGS` | `RESUME_FAILED` | 直接拒绝 |
| 2 | `AP_FLOW_NO_PAUSED_ROW` | `RESUME_FAILED` | 直接拒绝 |
| 3 | `AP_FLOW_TENANT_MISMATCH` | `DENIED_FORBIDDEN` | 直接拒绝 |
| 4 | `AP_FLOW_STATE_NOT_PAUSED` | `RESUME_FAILED` | 直接拒绝 |
| 5 | `AP_FLOW_DRAFT_MISMATCH` | `RESUME_FAILED` | 直接拒绝 |
| 6 | `AP_FLOW_ROLE_DENIED` | `DENIED_FORBIDDEN` | 直接拒绝 |
| 7 | `AP_FLOW_DRAFT_INVISIBLE` | `DENIED_FORBIDDEN` | 直接拒绝 |
| 8 | `AP_FLOW_IDEMPOTENT_REPLAY` | `DUPLICATE_REPLAYED` | 幂等回显（不重复写） |

## 三、口径与边界

- 闸序<b>不可交换</b>的理由写在 `decidePreflight` 的类注里：租户先于状态（跨租户不该被判「它处于什么态」）；权限先于幂等（防键存在性探测）；历史裁决在写之前（R2 相对 R1 的实质改动——R1 是先写再靠唯一键补）。
- <b>时效（过期）不在写前拒绝集</b>：在册 D-03 要求过期尝试仍落一行 `effective=0` 供审计回溯（R1 真库证据 E2E-05），前移等于销毁该类证据；任务书 P1-01 的零写清单（不存在／终态／状态不匹配／draft 不匹配／无权限）亦不含过期。故过期由写后 `decide` 收口为 `WINDOW_LAPSED`，状态轴与恢复任务仍零写（`AP-17` 现算钉住：过期形写前判定必须为 null）。
- 本表只证<b>写前</b>：并发下仍有唯一键兜底，见 `boot-resume-reliability.md` 的 E2E-08／E2E-11；两道机制不是重复，是「不必先写」与「写了也不脏」。
- 未验：跨进程崩溃下闸的读侧一致性（库面无持久化前置状态，属恢复任务侧保障）。
