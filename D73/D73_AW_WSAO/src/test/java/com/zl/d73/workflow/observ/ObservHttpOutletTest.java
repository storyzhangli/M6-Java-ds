package com.zl.d73.workflow.observ;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.zl.d73.logging.AccessLogProperties;
import com.zl.d73.logging.CachedBodyAccessLogFilter;
import com.zl.d73.logging.LogMaskingUtils;
import com.zl.d73.logging.TraceIdFilter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * OH 族｜真实 HTTP 日志出口脱敏与关联验证（D73-R1 新增，任务书 P0-2 的验收本体）。
 *
 * <p><b>为什么必须走 MockMvc＋ListAppender 而不是直接调 {@code LogMaskingUtils}</b>：
 * OM 族证的是"掩码函数会不会掩码"，而任务书要的是"从实际 HTTP 日志出口验证脱敏"——
 * 即请求真的过一遍 {@link TraceIdFilter} 与 {@link CachedBodyAccessLogFilter}，
 * 由过滤器把 {@code ACCESS_LOG} 这条 logger 打出的<b>那一行</b>拿出来核对。
 * 二者可判定的差别在于：只有后者能证伪"过滤器另有取值路径""头名在包装器里被规范化后
 * 不再命中清单""请求体在包装前已写日志"这三类真实缺陷（基线全仓 MockMvc 命中 0 件、
 * ListAppender 命中 0 件，故本族属从零建立的能力，禁称前代已覆盖）。</p>
 *
 * <p><b>夹具口径</b>：本族断言的是真实过滤器出口，但控制器为测试专用桩
 * （{@link OutletStubController}）——因此落账来源应读作"真实链路桩控制器"，
 * 与 {@link ObservSource#FIXTURE}（内存造数）不同义，交付物按 {@code MOCK} 一栏计数。</p>
 *
 * @author 项目迭代（D73-R1：可观测性真实运行接入与安全整改）
 */
@DisplayName("OH 真实 HTTP 出口｜过滤器链日志行脱敏与 TraceId 建立")
class ObservHttpOutletTest {

    private static final AccessLogProperties PROPS = new AccessLogProperties();
    private static final LogMaskingUtils UTILS = new LogMaskingUtils(PROPS);

    /** 原值哨兵：任何一条出口日志出现它，即为脱敏失败（禁只断言"含掩码标记"）。 */
    private static final String SECRET = "Sk-RE4L-TOKEN-9f3a1c7b5d2e8a40";
    private static final String SECRET_ALT = "pwd-R3AL-5d2e8a40f3a1c7b5";
    private static final String PLAIN_HEADER_VALUE = "visible-note-value";

    /** 出口日志行的 traceId 取值（只用于把日志行与本次请求关联，禁当业务断言）。 */
    private static final Pattern TRACE_FIELD = Pattern.compile("\"traceId\"\\s*:\\s*\"([^\"]*)\"");

    private ListAppender<ILoggingEvent> appender;
    private Logger accessLogger;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        accessLogger = (Logger) LoggerFactory.getLogger(CachedBodyAccessLogFilter.ACCESS_LOGGER_NAME);
        accessLogger.setLevel(Level.INFO);
        appender = new ListAppender<>();
        appender.start();
        accessLogger.addAppender(appender);
        mockMvc = MockMvcBuilders.standaloneSetup(new OutletStubController())
                .addFilters(new TraceIdFilter(PROPS, UTILS),
                        new CachedBodyAccessLogFilter(PROPS, UTILS))
                .build();
    }

    @AfterEach
    void tearDown() {
        accessLogger.detachAppender(appender);
        appender.stop();
    }

    // ---------- OH-01 ----------

    @Test
    @DisplayName("OH-01 七类敏感头写法变体经真实出口后原值零出现，且逐枚落掩码标记")
    void sensitiveHeaderVariantsAreMaskedAtRealOutlet() throws Exception {
        mockMvc.perform(post("/api/v1/oh/echo")
                        .header("Authorization", "Bearer " + SECRET)
                        .header("Cookie", SECRET)
                        .header("apikey", SECRET)
                        .header("api-key", SECRET)
                        .header("password", SECRET_ALT)
                        .header("token", SECRET)
                        .header("access-token", SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"ok\"}"))
                .andReturn();

        List<String> lines = outletLines();
        assertTrue(lines.size() >= 2, "统计口径：一次请求应出 HTTP_REQUEST＋HTTP_RESPONSE 两行，实="
                + lines.size());
        String joined = String.join("\n", lines);
        assertFalse(joined.contains(SECRET), "Authorization/Cookie/apikey/api-key/password/token/"
                + "access-token 的原值出现在出口日志里，脱敏未生效");
        assertFalse(joined.contains(SECRET_ALT), "password 原值出现在出口日志里");
        // 掩码标记必须在场（只有"原值不见了"不够：头整枚消失同样会让该断言假绿）
        assertTrue(joined.contains(PROPS.getMaskText()),
                "出口日志应含在册掩码占位（app.access-log.mask-text），实无掩码痕迹：" + brief(joined));
    }

    // ---------- OH-02 ----------

    @Test
    @DisplayName("OH-02 非敏感头逐字保留（防“扩列掩码”把可观测性一并掩掉）")
    void nonSensitiveHeadersSurviveVerbatim() throws Exception {
        mockMvc.perform(get("/api/v1/oh/ping")
                        .header("X-Obs-Note", PLAIN_HEADER_VALUE)
                        .header("Content-Type", "text/plain"))
                .andReturn();

        String joined = String.join("\n", outletLines());
        assertTrue(joined.contains(PLAIN_HEADER_VALUE),
                "非敏感头 X-Obs-Note 的值应逐字入日志（可观测性面），实被掩掉：" + brief(joined));
        assertFalse(joined.contains(PROPS.getMaskText()),
                "本次取样不含任何敏感头，出口不得出现掩码占位（过度掩码即回归）");
    }

    // ---------- OH-03 ----------

    @Test
    @DisplayName("OH-03 请求体具名字段在真实出口同样被掩码（含下划线与大小写变体）")
    void requestBodyNamedFieldsMaskedAtRealOutlet() throws Exception {
        String body = "{\"api_key\":\"" + SECRET + "\",\"AccessToken\":\"" + SECRET
                + "\",\"user_password\":\"" + SECRET_ALT + "\",\"symptom\":\"leak-check\"}";
        mockMvc.perform(post("/api/v1/oh/echo")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();

        List<String> lines = outletLines();
        String joined = String.join("\n", lines);
        assertFalse(joined.contains(SECRET), "请求体 api_key/AccessToken 原值出现在出口日志");
        assertFalse(joined.contains(SECRET_ALT), "请求体 user_password 原值出现在出口日志");
        assertTrue(joined.contains("leak-check"),
                "非敏感字段 symptom 应保留（掩码是具名字段级，不是整段抹白）：" + brief(joined));
    }

    // ---------- OH-04 ----------

    @Test
    @DisplayName("OH-04 首个无入站头的请求在真实出口建立 32 位 TraceId 并回写双响应头")
    void firstRequestEstablishesTraceIdAtOutlet() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/oh/ping")).andReturn();

        String headerTrace = result.getResponse().getHeader(PROPS.getRequestIdHeader());
        String headerAlias = result.getResponse().getHeader(PROPS.getTraceIdHeader());
        assertNotNull(headerTrace, "响应头 X-Request-Id 必须由出口过滤器建立");
        assertEquals(headerTrace, headerAlias, "两枚响应头应同值（在册回写口径）");
        assertTrue(ObservRecord.shapeOf(headerTrace) == ObservRecord.TraceShape.HEX32,
                "自生 TraceId 形制应为 32 位小写十六进制，实=" + headerTrace);

        List<String> lines = outletLines();
        List<String> logged = traceIdsIn(lines);
        assertEquals(2, logged.size(), "统计口径：本次请求出口日志行数（HTTP_REQUEST＋HTTP_RESPONSE）");
        assertEquals(headerTrace, logged.get(0), "日志行 traceId 与响应头不同轴，跨请求关联不可成立");
        assertEquals(logged.get(0), logged.get(1), "同一次请求的两行日志 traceId 必须一致");
    }

    // ---------- OH-05 ----------

    @Test
    @DisplayName("OH-05 入站透传 TraceId 在真实出口沿用，且两次请求可归同一桶")
    void inboundTraceIdIsCarriedAcrossRequests() throws Exception {
        String inbound = "a1b2c3d4e5f60718293a4b5c6d7e8f90";
        mockMvc.perform(get("/api/v1/oh/ping").header(PROPS.getRequestIdHeader(), inbound))
                .andReturn();
        List<String> first = traceIdsIn(outletLines());
        assertEquals(List.of(inbound, inbound), first,
                "透传态下两行日志应逐字沿用的入站关联号（禁重新生成）");

        appender.list.clear();
        mockMvc.perform(post("/api/v1/oh/echo")
                        .header(PROPS.getTraceIdHeader(), inbound)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"second\"}"))
                .andReturn();
        List<String> second = traceIdsIn(outletLines());
        assertEquals(first, second,
                "跨请求（GET→POST、双头名任一）必须落同一 TraceId 桶，否则 AC-R1-5 不成立");
    }

    // ---------- OH-06 ----------

    @Test
    @DisplayName("OH-06 伪造入站 TraceId 不得成为关联轴，且出口行不可被控制符分裂")
    void forgedInboundTraceIdIsRejectedAtOutlet() throws Exception {
        String[] forged = {"32-char-but-has space and\ttab", "x".repeat(400), "  ",
                "<script>alert(1)</script>", "中文关联号"};
        for (String value : forged) {
            appender.list.clear();
            MvcResult result = mockMvc.perform(get("/api/v1/oh/ping")
                    .header(PROPS.getRequestIdHeader(), value)).andReturn();
            String issued = result.getResponse().getHeader(PROPS.getRequestIdHeader());
            assertNotNull(issued, "过滤器必须始终给出一个关联号：" + ObservRecord.shapeOf(value).name());
            assertTrue(ObservRecord.shapeOf(issued) == ObservRecord.TraceShape.HEX32,
                    "非法入站值必须被替换为自生 32hex，实=" + issued);

            List<String> lines = outletLines();
            assertFalse(lines.isEmpty(), "出口必须仍留痕（拒绝也是安全事实，禁静默不记）");
            for (String logged : traceIdsIn(lines)) {
                assertEquals(issued, logged,
                        "伪造入站值被当成关联轴写进日志（跨请求关联可被外部操纵），实=" + logged);
            }
            for (String line : lines) {
                assertFalse(line.contains("\n") || line.contains("\t"),
                        "出口行被控制符分裂（日志注入面）：入站值形态=" + ObservRecord.shapeOf(value).name());
            }
        }
    }

    // ---------- OH-07 ----------

    @Test
    @DisplayName("OH-07 出口耗时/状态轴取自真实响应，query 凭据类键掩码、业务键保留")
    void elapsedAndStatusAxesComeFromRealResponse() throws Exception {
        mockMvc.perform(get("/api/v1/oh/ping?access_token=" + SECRET
                + "&userPasswd=" + SECRET_ALT + "&deviceId=DEV-1482")).andReturn();

        List<String> lines = outletLines();
        String responseLine = lines.stream().filter(l -> l.contains("HTTP_RESPONSE"))
                .findFirst().orElseThrow();
        assertTrue(responseLine.contains("\"httpStatus\":200"),
                "状态轴应取真实响应码：" + brief(responseLine));
        Matcher elapsed = Pattern.compile("\"elapsedMs\"\\s*:\\s*(\\d+)").matcher(responseLine);
        assertTrue(elapsed.find(), "耗时轴必须在场：" + brief(responseLine));

        String requestLine = lines.stream().filter(l -> l.contains("HTTP_REQUEST"))
                .findFirst().orElseThrow();
        assertFalse(requestLine.contains(SECRET) || requestLine.contains(SECRET_ALT),
                "query 轴的凭据类键（access_token／userPasswd）必须过 sanitizeQuery：归一后命中"
                        + " token／passwd 关键字，实见原文：" + brief(requestLine));
        assertTrue(requestLine.contains(PROPS.getMaskText()),
                "掩码占位应在场（禁以“整段消失”冒充脱敏）：" + brief(requestLine));
        assertTrue(requestLine.contains("DEV-1482"),
                "非凭据业务键 deviceId 应保留——在册口径是具名字段级掩码，不是整条 query 抹白");
    }

    // ---------- OH-08 ----------

    @Test
    @DisplayName("OH-08 排除路径零出口日志（零命中须显式断言，禁把“没采到”当“通过”）")
    void excludedPathsProduceNoOutletLines() throws Exception {
        mockMvc.perform(get("/error")).andReturn();
        assertEquals(0, outletLines().size(),
                "excludePaths 命中时 ACCESS_LOG 必须零行（在册口径：/error／/favicon.ico）");

        appender.list.clear();
        mockMvc.perform(get("/favicon.ico")).andReturn();
        assertEquals(0, outletLines().size(), "/favicon.ico 同上");
    }

    // ---------- OH-09 ----------

    @Test
    @DisplayName("OH-09 产出 log-masking-report.md：字段清单＋脱敏前后真样本＋三态分层（写完回读自证）")
    void producesLogMaskingReport() throws Exception {
        /* 本臂不新增判定，只做"取证＋落盘"：把同一批请求在真实出口上采到的行原样写进证据件，
           并按三态分层归档（掩码／截断／具名清单外保留）。数字全部现算自 PROPS 与本臂采到的行，
           禁手填——任务书 §13 的自证陷阱正是"报告写 15 枚而配置里只有 11 枚"。 */

        // 帧 A：敏感头写法变体＋敏感体字段（掩码态）
        String bodyA = "{\"password\":\"" + SECRET_ALT + "\",\"access_token\":\"" + SECRET
                + "\",\"message\":\"" + SECRET + "\",\"deviceId\":\"DEV-R1-07\","
                + "\"tenantId\":\"T-R1-visible\"}";
        mockMvc.perform(post("/api/v1/oh/echo")
                        .header("Authorization", "Bearer " + SECRET)
                        .header("X-Api-Key", SECRET)
                        .header("cookie", SECRET)
                        .header("password", SECRET_ALT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyA))
                .andReturn();
        List<String> frameA = outletLines();
        String joinedA = String.join("\n", frameA);
        assertFalse(joinedA.contains(SECRET) || joinedA.contains(SECRET_ALT),
                "帧 A 出口行残留凭据原文，报告不可作为脱敏证据：" + brief(joinedA));
        assertTrue(joinedA.contains("DEV-R1-07"), "帧 A 应保留非凭据业务标识 deviceId");

        // 帧 B：超长体（截断态）
        String big = "z".repeat(PROPS.getMaxPayloadLength() + 400);
        mockMvc.perform(post("/api/v1/oh/echo").contentType(MediaType.APPLICATION_JSON)
                .content("{\"blob\":\"" + big + "\"}")).andReturn();
        List<String> frameB = outletLines();
        String joinedB = String.join("\n", frameB);
        assertTrue(joinedB.contains("<truncated,originLength="),
                "帧 B 未走截断口径（在册标记 <truncated,originLength=N>），报告的分层结论不成立："
                        + brief(joinedB));

        // 帧 C：具名清单外的业务查询参数（保留态＝在册边界，须显式留痕而非沉默）
        mockMvc.perform(get("/api/v1/oh/ping?tenantId=T-R1-visible&deviceId=DEV-R1-07")).andReturn();
        List<String> frameC = outletLines();
        String joinedC = String.join("\n", frameC);
        assertTrue(joinedC.contains("T-R1-visible"),
                "帧 C 用于证「业务标识非凭据、按设计保留」这条在册边界，实未保留：" + brief(joinedC));

        int maskedHits = countOccurrences(joinedA, PROPS.getMaskText());
        assertTrue(maskedHits >= 6, "统计口径：帧 A 出口行内掩码占位出现次数应≥6"
                + "（4 枚敏感头＋3 枚敏感体字段，头/体各出一份 REQUEST 行），实=" + maskedHits);

        StringBuilder md = new StringBuilder(6_000);
        md.append("# D73-R1 日志脱敏报告（真实 HTTP 出口取证）\n\n");
        md.append("> 生成者：`ObservHttpOutletTest#producesLogMaskingReport`（OH-09，本臂跑完即写，"
                + "写完回读自证）。\n");
        md.append("> 批次：`").append(batchId()).append("`（现读环境变量 `D73_BATCH_ID`；未注入即显式记为未注入，禁伪造批次号）。\n");
        md.append("> 取证出口：logback logger `").append(CachedBodyAccessLogFilter.ACCESS_LOGGER_NAME)
                .append("`，由 `TraceIdFilter` ＋ `CachedBodyAccessLogFilter` 真实过滤器链产出；"
                        + "本族此前 ListAppender 命中 0 件，属本轮从零建立的能力。\n\n");

        md.append("## 一、在册字段清单（现读配置，非手填）\n\n");
        md.append("| 清单 | 枚数 | 成员 |\n| --- | --- | --- |\n");
        md.append("| `app.access-log.sensitive-headers` | ").append(PROPS.getSensitiveHeaders().size())
                .append(" | ").append(joinList(PROPS.getSensitiveHeaders())).append(" |\n");
        md.append("| `app.access-log.sensitive-fields`（包含匹配） | ")
                .append(PROPS.getSensitiveFields().size()).append(" | ")
                .append(joinList(PROPS.getSensitiveFields())).append(" |\n");
        md.append("| `app.access-log.sensitive-exact-fields`（全名匹配） | ")
                .append(PROPS.getSensitiveExactFields().size()).append(" | ")
                .append(joinList(PROPS.getSensitiveExactFields())).append(" |\n");
        md.append("| 掩码占位 `mask-text` | 1 | `").append(PROPS.getMaskText()).append("` |\n");
        md.append("| `exclude-paths`（零出口） | ").append(PROPS.getExcludePaths().size()).append(" | ")
                .append(joinList(PROPS.getExcludePaths())).append(" |\n");
        md.append("| 头名配置 | 2 | 请求头 `").append(PROPS.getRequestIdHeader())
                .append("`／跟踪头 `").append(PROPS.getTraceIdHeader()).append("` |\n");
        md.append("| 长度闸 | 2 | requestIdMaxLength=").append(PROPS.getRequestIdMaxLength())
                .append("／maxPayloadLength=").append(PROPS.getMaxPayloadLength()).append(" |\n\n");
        md.append("R1 整改点：头侧清单由 7 枚扩到 ").append(PROPS.getSensitiveHeaders().size())
                .append(" 枚（补 `apikey`／`api-key`／`password`／`token`），并把名称判定改为"
                        + "`LogMaskingUtils#normalizeName`（小写＋剔 `-`／`_`／空白）双侧归一；"
                        + "`Content-Type`／`contentType` 一类合法复合词因刻意不拆驼峰而不误伤。\n\n");

        md.append("## 二、脱敏前后对照（原文 → 真实出口行）\n\n");
        md.append("### 帧 A：敏感头变体＋敏感体字段\n\n");
        md.append("入站原文（凭据哨兵值，仅在本证据件出现，禁入代码/配置/日志）：\n\n");
        md.append("```text\n");
        md.append("Authorization: Bearer ").append(SECRET).append('\n');
        md.append("X-Api-Key / cookie: ").append(SECRET).append('\n');
        md.append("password: ").append(SECRET_ALT).append('\n');
        md.append("requestBody: ").append(bodyA).append('\n');
        md.append("```\n\n");
        md.append("出口行（采自 `").append(CachedBodyAccessLogFilter.ACCESS_LOGGER_NAME)
                .append("`，本臂实采 ").append(frameA.size()).append(" 行；"
                        + "掩码占位出现 ").append(maskedHits).append(" 次）：\n\n");
        md.append("```json\n").append(clip(joinedA, 1_600)).append("\n```\n\n");

        md.append("### 帧 B：超长体（截断态）\n\n");
        md.append("入站体长度=").append(big.length() + 10)
                .append("（`blob` 字段 ").append(big.length()).append(" 字符）；出口行节选：\n\n");
        md.append("```json\n").append(clip(firstContaining(frameB, "<truncated"), 900))
                .append("\n```\n\n");

        md.append("### 帧 C：具名清单外的业务参数（保留态＝在册边界）\n\n");
        md.append("出口行节选：\n\n");
        md.append("```json\n").append(clip(joinedC, 900)).append("\n```\n\n");

        md.append("## 三、三态分层结论\n\n");
        md.append("| 态 | 触发条件 | 出口表现 | 本臂证据 |\n| --- | --- | --- | --- |\n");
        md.append("| 掩码 | 头名或字段名过 `normalizeName` 后命中清单 | 值整枚替换为 `")
                .append(PROPS.getMaskText())
                .append("`（不做部分保留，避免前后缀泄露长度信息） | 帧 A：实采 ")
                .append(frameA.size()).append(" 行内凭据原文 0 次、占位 ").append(maskedHits).append(" 次 |\n");
        md.append("| 截断 | 文本超 `maxPayloadLength` | 保留前段并追加 `<truncated,originLength=N>` "
                + "| 帧 B：标记在场，N 为原文真实长度 |\n");
        md.append("| 清单外保留 | 名称归一后不命中任何关键字 | 逐字保留 | 帧 C：`tenantId`／`deviceId` "
                + "原文在场 |\n\n");

        md.append("## 四、在册边界与风险（必须显式留痕）\n\n");
        md.append("1. **`tenantId` 不在 `sensitive-fields` 内**：它是业务标识而非凭据，按设计保留。"
                + "R1 曾把此当作缺陷断言（OH-07 首版红），核对清单后改判为设计口径并登记于此；"
                + "若后续把租户标识本身视为敏感，应扩清单而非在报告里默认。\n");
        md.append("2. **入站 `X-Request-Id` 原文以头 echo 形式保留在审计行内**：属攻击尝试的审计事实；"
                + "真正禁止的是它进入 `traceId`／`requestId` 关联轴（OH-06 断言已按此改写，"
                + "并额外断言出口行不得被 `\\n`／`\\t` 分裂＝日志注入面）。\n");
        md.append("3. **掩码在包装后生效**：`CachedBodyAccessLogFilter` 缓存体再交 `maskTree`，"
                + "嵌套对象逐层递归；数组内对象同样命中（帧 A 未覆盖数组嵌套，属 `OM` 族用例）。\n");
        md.append("4. **`exclude-paths` 命中即零出口**：无行即无脱敏可谈，OH-08 已把"
                + "“没采到”与“通过”分开断言。\n");
        md.append("5. 本报告的凭据哨兵值是**测试专用假值**，与任何真实环境的密钥无关；"
                + "按线级 §2.3，真实口令禁入本文件。\n\n");

        md.append("## 五、与判定链的衔接\n\n");
        md.append("出口行只作**取证**；一致性判定仍由 `WorkflowObservationLedger` 产出。"
                + "本臂控制器为测试桩，故落账来源读作 `MOCK`（真实过滤器链＋桩控制器），"
                + "与 `ObservSource.FIXTURE`（内存造数）、`ObservSource.RUNTIME`（真库链路）分栏，"
                + "禁互相冒充（`SOURCE_MIXED` 为 BLOCK 码）。\n");

        Path target = Paths.get("..", "..", "docs", "evidence", "D73", "observability",
                "log-masking-report.md");
        Files.createDirectories(target.getParent());
        Files.writeString(target, md.toString(), StandardCharsets.UTF_8);

        // 写完回读自证（线级 §5.2）：路径、字节、行数、关键锚点
        String back = Files.readString(target, StandardCharsets.UTF_8);
        assertTrue(back.startsWith("# D73-R1 日志脱敏报告"), "回读标题不符");
        assertTrue(back.contains("## 三、三态分层结论") && back.contains("## 四、在册边界"),
                "回读缺分层结论或边界章节");
        assertTrue(back.contains(PROPS.getMaskText()),
                "回读应含掩码占位（清单表与出口样本都要在场）");
        /* 注意：本件刻意保留「入站原文」段以形成前后对照，故此处不断言原文零出现——
           零出现断言只作用于出口行（joinedA），二者口径不同，混用会把证据件本身判成红。 */
        assertTrue(back.contains("入站原文") && back.contains("<truncated,originLength=")
                        && back.contains("DEV-R1-07"),
                "结构对账：前后对照段、截断标记与清单外保留样本三者都须落进证据件");
        System.out.println("[OH-09] log-masking-report.md bytes=" + Files.size(target)
                + " lines=" + back.split("\n", -1).length
                + " 帧A行=" + frameA.size() + " 掩码次=" + maskedHits
                + " sensitiveHeaders=" + PROPS.getSensitiveHeaders().size());
    }

    // ---------- 子程序 ----------

    /** 批次标识：由环境变量注入，未注入即显式记录（禁伪造批次号）。 */
    private static String batchId() {
        String v = System.getenv("D73_BATCH_ID");
        return v == null || v.isBlank() ? "（未注入 D73_BATCH_ID）" : v;
    }

    private static String joinList(List<String> values) {
        StringBuilder sb = new StringBuilder();
        for (String v : values) {
            if (sb.length() > 0) {
                sb.append("、");
            }
            sb.append('`').append(v).append('`');
        }
        return sb.toString();
    }

    private static String clip(String value, int limit) {
        return value.length() <= limit ? value : value.substring(0, limit) + "\n…（本臂仅节选，全文见该次运行出口）";
    }

    private static String firstContaining(List<String> lines, String needle) {
        for (String l : lines) {
            if (l.contains(needle)) {
                return l;
            }
        }
        return "（未采到含 " + needle + " 的出口行，本臂实采 " + lines.size() + " 行）";
    }

    private static int countOccurrences(String text, String needle) {
        int n = 0;
        int idx = text.indexOf(needle);
        while (idx >= 0) {
            n++;
            idx = text.indexOf(needle, idx + needle.length());
        }
        return n;
    }

    /** 本次捕到的出口日志行（仅 ACCESS_LOG，禁混入业务日志）。 */
    private List<String> outletLines() {
        List<String> out = new ArrayList<>();
        for (ILoggingEvent e : appender.list) {
            if (CachedBodyAccessLogFilter.ACCESS_LOGGER_NAME.equals(e.getLoggerName())) {
                out.add(e.getFormattedMessage());
            }
        }
        return out;
    }

    private static List<String> traceIdsIn(List<String> lines) {
        List<String> out = new ArrayList<>();
        for (String line : lines) {
            Matcher m = TRACE_FIELD.matcher(line);
            if (m.find()) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    private static String brief(String value) {
        return value.length() <= 220 ? value : value.substring(0, 220) + "…";
    }

    /** 出口桩控制器：只回显长度与是否存在敏感值，禁把原文写进响应体（否则响应日志二次泄露）。 */
    @RestController
    @RequestMapping("/api/v1/oh")
    static class OutletStubController {

        @GetMapping("/ping")
        public String ping(@RequestParam(required = false) String tenantId,
                           @RequestHeader(value = "X-Obs-Note", required = false) String note) {
            return "pong|" + (tenantId == null ? 0 : tenantId.length())
                    + "|" + (note == null ? 0 : note.length());
        }

        @PostMapping("/echo")
        public String echo(@RequestBody(required = false) String body) {
            return "echo|" + (body == null ? 0 : body.length());
        }
    }
}
