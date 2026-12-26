# D73-R1 日志脱敏报告（真实 HTTP 出口取证）

> 生成者：`ObservHttpOutletTest#producesLogMaskingReport`（OH-09，本臂跑完即写，写完回读自证）。
> 批次：`D73-R1-F5-final`（现读环境变量 `D73_BATCH_ID`；未注入即显式记为未注入，禁伪造批次号）。
> 取证出口：logback logger `ACCESS_LOG`，由 `TraceIdFilter` ＋ `CachedBodyAccessLogFilter` 真实过滤器链产出；本族此前 ListAppender 命中 0 件，属本轮从零建立的能力。

## 一、在册字段清单（现读配置，非手填）

| 清单 | 枚数 | 成员 |
| --- | --- | --- |
| `app.access-log.sensitive-headers` | 11 | `authorization`、`proxy-authorization`、`cookie`、`set-cookie`、`x-api-key`、`x-auth-token`、`x-access-token`、`apikey`、`api-key`、`password`、`token` |
| `app.access-log.sensitive-fields`（包含匹配） | 15 | `password`、`passwd`、`pwd`、`token`、`secret`、`credential`、`apikey`、`api-key`、`authorization`、`cookie`、`idcard`、`id-card`、`bankcard`、`bank-card`、`cardno` |
| `app.access-log.sensitive-exact-fields`（全名匹配） | 6 | `message`、`prompt`、`completion`、`content`、`reasoningcontent`、`reasoning_content` |
| 掩码占位 `mask-text` | 1 | `*****` |
| `exclude-paths`（零出口） | 2 | `/error`、`/favicon.ico` |
| 头名配置 | 2 | 请求头 `X-Request-Id`／跟踪头 `X-Trace-Id` |
| 长度闸 | 2 | requestIdMaxLength=64／maxPayloadLength=2048 |

R1 整改点：头侧清单由 7 枚扩到 11 枚（补 `apikey`／`api-key`／`password`／`token`），并把名称判定改为`LogMaskingUtils#normalizeName`（小写＋剔 `-`／`_`／空白）双侧归一；`Content-Type`／`contentType` 一类合法复合词因刻意不拆驼峰而不误伤。

## 二、脱敏前后对照（原文 → 真实出口行）

### 帧 A：敏感头变体＋敏感体字段

入站原文（凭据哨兵值，仅在本证据件出现，禁入代码/配置/日志）：

```text
Authorization: Bearer Sk-RE4L-TOKEN-9f3a1c7b5d2e8a40
X-Api-Key / cookie: Sk-RE4L-TOKEN-9f3a1c7b5d2e8a40
password: pwd-R3AL-5d2e8a40f3a1c7b5
requestBody: {"password":"pwd-R3AL-5d2e8a40f3a1c7b5","access_token":"Sk-RE4L-TOKEN-9f3a1c7b5d2e8a40","message":"Sk-RE4L-TOKEN-9f3a1c7b5d2e8a40","deviceId":"DEV-R1-07","tenantId":"T-R1-visible"}
```

出口行（采自 `ACCESS_LOG`，本臂实采 2 行；掩码占位出现 7 次）：

```json
{"event":"HTTP_REQUEST","traceId":"f6c787ed13a84a38bcdceb4b0e13e011","requestId":"f6c787ed13a84a38bcdceb4b0e13e011","method":"POST","uri":"/api/v1/oh/echo","query":null,"clientIp":"127.0.0.1","headers":{"Content-Type":"application/json","Authorization":"*****","X-Api-Key":"*****","cookie":"*****","password":"*****","Content-Length":"180"},"requestBody":{"contentType":"application/json","size":180,"body":"{\"password\":\"*****\",\"access_token\":\"*****\",\"message\":\"*****\",\"deviceId\":\"DEV-R1-07\",\"tenantId\":\"T-R1-visible\"}","truncated":false}}
{"event":"HTTP_RESPONSE","traceId":"f6c787ed13a84a38bcdceb4b0e13e011","requestId":"f6c787ed13a84a38bcdceb4b0e13e011","method":"POST","uri":"/api/v1/oh/echo","httpStatus":200,"elapsedMs":1,"responseBody":{"contentType":"text/plain;charset=ISO-8859-1","size":8,"body":"<unparseable body, length=8>","truncated":false}}
```

### 帧 B：超长体（截断态）

入站体长度=2458（`blob` 字段 2448 字符）；出口行节选：

```json
{"event":"HTTP_REQUEST","traceId":"6a865913e54444d69b074f90ad3ea6d6","requestId":"6a865913e54444d69b074f90ad3ea6d6","method":"POST","uri":"/api/v1/oh/echo","query":null,"clientIp":"127.0.0.1","headers":{"Content-Type":"application/json","Content-Length":"2459"},"requestBody":{"contentType":"application/json","size":2459,"body":"{\"blob\":\"zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz
…（本臂仅节选，全文见该次运行出口）
```

### 帧 C：具名清单外的业务参数（保留态＝在册边界）

出口行节选：

```json
{"event":"HTTP_REQUEST","traceId":"f6c787ed13a84a38bcdceb4b0e13e011","requestId":"f6c787ed13a84a38bcdceb4b0e13e011","method":"POST","uri":"/api/v1/oh/echo","query":null,"clientIp":"127.0.0.1","headers":{"Content-Type":"application/json","Authorization":"*****","X-Api-Key":"*****","cookie":"*****","password":"*****","Content-Length":"180"},"requestBody":{"contentType":"application/json","size":180,"body":"{\"password\":\"*****\",\"access_token\":\"*****\",\"message\":\"*****\",\"deviceId\":\"DEV-R1-07\",\"tenantId\":\"T-R1-visible\"}","truncated":false}}
{"event":"HTTP_RESPONSE","traceId":"f6c787ed13a84a38bcdceb4b0e13e011","requestId":"f6c787ed13a84a38bcdceb4b0e13e011","method":"POST","uri":"/api/v1/oh/echo","httpStatus":200,"elapsedMs":1,"responseBody":{"contentType":"text/plain;charset=ISO-8859-1","size":8,"body":"<unparseable body, length=8>","truncated":false}}
{"event":"HTTP_REQUEST"
…（本臂仅节选，全文见该次运行出口）
```

## 三、三态分层结论

| 态 | 触发条件 | 出口表现 | 本臂证据 |
| --- | --- | --- | --- |
| 掩码 | 头名或字段名过 `normalizeName` 后命中清单 | 值整枚替换为 `*****`（不做部分保留，避免前后缀泄露长度信息） | 帧 A：实采 2 行内凭据原文 0 次、占位 7 次 |
| 截断 | 文本超 `maxPayloadLength` | 保留前段并追加 `<truncated,originLength=N>` | 帧 B：标记在场，N 为原文真实长度 |
| 清单外保留 | 名称归一后不命中任何关键字 | 逐字保留 | 帧 C：`tenantId`／`deviceId` 原文在场 |

## 四、在册边界与风险（必须显式留痕）

1. **`tenantId` 不在 `sensitive-fields` 内**：它是业务标识而非凭据，按设计保留。R1 曾把此当作缺陷断言（OH-07 首版红），核对清单后改判为设计口径并登记于此；若后续把租户标识本身视为敏感，应扩清单而非在报告里默认。
2. **入站 `X-Request-Id` 原文以头 echo 形式保留在审计行内**：属攻击尝试的审计事实；真正禁止的是它进入 `traceId`／`requestId` 关联轴（OH-06 断言已按此改写，并额外断言出口行不得被 `\n`／`\t` 分裂＝日志注入面）。
3. **掩码在包装后生效**：`CachedBodyAccessLogFilter` 缓存体再交 `maskTree`，嵌套对象逐层递归；数组内对象同样命中（帧 A 未覆盖数组嵌套，属 `OM` 族用例）。
4. **`exclude-paths` 命中即零出口**：无行即无脱敏可谈，OH-08 已把“没采到”与“通过”分开断言。
5. 本报告的凭据哨兵值是**测试专用假值**，与任何真实环境的密钥无关；按线级 §2.3，真实口令禁入本文件。

## 五、与判定链的衔接

出口行只作**取证**；一致性判定仍由 `WorkflowObservationLedger` 产出。本臂控制器为测试桩，故落账来源读作 `MOCK`（真实过滤器链＋桩控制器），与 `ObservSource.FIXTURE`（内存造数）、`ObservSource.RUNTIME`（真库链路）分栏，禁互相冒充（`SOURCE_MIXED` 为 BLOCK 码）。
