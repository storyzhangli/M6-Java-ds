# D74 Workflow 阶段验收 · 六步链演示脚本（人读版）

> 数据源：同目录 `stage-acceptance-demo.jsonl`（演示臂 `DemoSixStageWalkthroughTest`
> 于 `D74_ACCEPTANCE_BOOT=true` 开闸下实跑产出，7 行＝7 场景，本文所有数字与码值
> 均现读自该件，禁手改——重跑演示臂即重生成）。
> 生成轮：2026-12-27 · 包根 `com.zl.d74.workflow.acceptance`

## 一、演示链定义（六步 × 权威真件）

| 步 | 阶段（DemoStage） | 演示动作 | 权威真件（观测归因位） |
|---|---|---|---|
| ① | FAULT_QUERY | 用户问设备故障 | `WorkflowMainline#run`（AUTHZ+CLASSIFY 段） |
| ② | EVIDENCE_RETRIEVAL | 检索证据 | 主链 RETRIEVE/CONTEXT_LOAD 步 |
| ③ | DEVICE_TICKET_LOOKUP | 查设备状态/工单候选 | `ToolInvokeService#invoke`（get_device_status / query_ticket） |
| ④ | DRAFT_CREATE | 创建工单草稿 | `create_ticket_draft` 真适配器＋uk 单源 |
| ⑤ | HUMAN_APPROVAL | 人工审批 | `TicketApprovalService#approve`（九行映射） |
| ⑥ | RESOLVE | 完成/驳回对账 | 仓储重读三轴（drafts/states/approvals） |

整体 verdict 推导单点：任一 FAIL→FAIL；否则含 BLOCKED/NOT_RUN→BLOCKED；全 PASS→PASS。
BLOCKED≠FAIL：前置缺席的受控止步是负向场景的正解，不是链路事故。

## 二、七场景演示实录（任务书场景 ↔ 状态核对）

### 场景① 正常全链（HAPPY）—— verdict=PASS
- ① 主链 8 步工单轨，outcome=APPROVAL_PENDING，五段阶段序完整
- ② RETRIEVE 在场（检索真实执行）
- ③ 设备/工单双探针 OK（端口计数各+1）
- ④ 真适配器产草稿 `DR-…`（PENDING_APPROVAL，行数=1）
- ⑤ ADMIN 批准：code=SUCCESS，effective=true，stored/view 双轴 APPROVED
- ⑥ 仓储重读对账：draftStored=APPROVED、状态轴 SUCCEEDED、生效审批行=1

### 场景② 无证据（NO_EVIDENCE）—— verdict=BLOCKED
- ① 主链受控拒答 REFUSED_NO_EVIDENCE（≠失败、≠无权限）
- ② RETRIEVE 在场（空检索也是检索执行）
- ③④⑤ 依序 BLOCKED，探针与写面**零触达**（设备/工单/建稿端口计数=0）
- ⑥ 无稿对账 PASS：draftStored=NONE、审批零行——「无证据不建稿」成立

### 场景③ 越权（UNAUTHORIZED）—— verdict=PASS（闸拦达成）
- ① 主链无身份 DENIED 臂（N1 fail-closed，步序≤2 不进检索段）
- ② RETRIEVE 缺席＝达成
- ③ 双探针 DENIED（身份缺席调工具面，OK/EMPTY 即闸穿）
- ④ 建稿 DENIED 且零草稿
- ⑤ 无稿审批与不存在同型同码（APPROVAL_DRAFT_NOT_FOUND，D-05 不可见性）
- ⑥ 全轴零副作用：无稿、审批零行、适配器零触达
- 注：状态轴落 SUCCEEDED 系主链在册语义（链跑完且治理动作正确），对账主体在副作用轴恒零

### 场景④ 工具失败（TOOL_FAILURE）—— verdict=BLOCKED
- ① 主链回答轨不受影响（ANSWERED，注入面隔离）
- ③ 设备端口异常→受控 ERROR 码位（禁伪装 EMPTY，四码不互洗）
- ④⑤ BLOCKED：S3_TOOL_FAILURE 后写面零触达（失败后建稿会污染对账基线）
- ⑥ 零写证明 PASS：无稿、审批零行

### 场景⑤ 超时（TIMEOUT）—— verdict=BLOCKED
- ③ 设备端口睡 3200ms > 预算 3000ms → 落 TIMEOUT；步③ elapsed ≥ 预算线（真实计时臂，防假绿）
- ④⑤ BLOCKED（S3_TIMEOUT），⑥ 零写对账 PASS

### 场景⑥ 重复执行（DUPLICATE_EXECUTION）—— verdict=PASS
- ④ 建稿二连击：同键复用同一 `DR-…`（sameDraftId=true，适配器触达 2 次而行数=1）
- ⑤ 首次 SUCCESS 生效＋重放 APPROVAL_IDEMPOTENT_REPLAY 回显（重放先于写路径）
- ⑥ 审批表全表=1 行，APPROVED 终态单例——幂等轴双 Policy 单源兑现

### 场景⑦ 审批拒绝（APPROVAL_REJECTED）—— verdict=PASS
- ⑤ REJECTED+comment：code=SUCCESS，stored/view 双轴 REJECTED
- ⑥ 对账 REJECTED 落库、生效行=1；comment 原文不入机读行（白名单纪律）
- 补钉（族内直调真件）：空意见驳回→APPROVAL_ARGS_INVALID；终态后再批异决策→
  APPROVAL_ALREADY_DECIDED，生效行零漂移、草稿终态不翻转（不可逆）

## 三、状态核对总表（七场景 × 关键轴，现读机读件）

| 场景 | verdict | 草稿 | 步③设备码 | 步⑤审批码 | 零写面 |
|---|---|---|---|---|---|
| HAPPY | PASS | DR-…（APPROVED） | OK | SUCCESS | — |
| NO_EVIDENCE | BLOCKED | null | —（未触达） | — | ✓ |
| UNAUTHORIZED | PASS | null | DENIED | APPROVAL_DRAFT_NOT_FOUND | ✓ |
| TOOL_FAILURE | BLOCKED | null | ERROR | — | ✓ |
| TIMEOUT | BLOCKED | null | TIMEOUT | — | ✓ |
| DUPLICATE_EXECUTION | PASS | DR-…（APPROVED，单行） | OK | SUCCESS＋REPLAY | — |
| APPROVAL_REJECTED | PASS | DR-…（REJECTED） | OK | SUCCESS | — |

## 四、重放命令

```powershell
# 演示臂＋boot 臂合跑（默认跑批不触发本件写入）
cd E:\AI\project\AI-Learning-two-lp\M6-Java-ds\D74\D74_AW_SA
$env:JAVA_HOME='D:\SoftwareInstall\JDK\JDK21'
$env:MYSQL_PASSWORD=(Get-ItemProperty 'HKCU:\Environment' -Name MYSQL_PASSWORD).MYSQL_PASSWORD
mvn -o -B -Dtest=AcceptanceBootTest,DemoSixStageWalkthroughTest -Dd74.acceptance.boot=true test
```
