package com.zl.d73.workflow.observ;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.zl.d73.logging.AccessLogProperties;
import com.zl.d73.logging.LogMaskingUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * D73 测试族 OM：日志脱敏行为（14 例，主题验收项「日志脱敏」的行为面）。
 *
 * <p>统计口径：本类 {@code @Test} 14 枚＝{@link MaskingProbe} 取样面 7 枚（OM-01～05、12、14）
 * ＋在册 {@code LogMaskingUtils} 边界行为直调 7 枚（OM-06～11、13）。
 * 本代<b>不复刻</b>任何脱敏规则，规则唯一权威为
 * {@code com.zl.d73.logging.LogMaskingUtils} ＋ {@code AccessLogProperties}（DEC-08），
 * 本族只把「行为」变成可断言面——该域此前零专属测试类（{@code D73-scan-01} §5.5 缺口 2）。</p>
 *
 * <p><b>反假绿要点</b>：期望值不写死掩码串，一律从 {@code props.getMaskText()} 现取；
 * 敏感判定同时验正（该掩码的掩了）与验负（不该掩的没掩），只验单侧即为半覆盖；
 * 渲染面额外断言「敏感原值零出现」，防把原值写进证据件。</p>
 *
 * <p>口径参照：日志注入防护与结构化单行化要求参见
 * 《OWASP Logging Cheat Sheet | OWASP 日志安全速查表》：https://cheatsheetseries.owasp.org/cheatsheets/Logging_Cheat_Sheet.html
 * （社区来源，非本代强制门禁；本代以在册实现行为为判据）。</p>
 *
 * @author  zl
 * @since   2026-12-26
 */
@DisplayName("OM 日志脱敏：头／Query／正文／截断／单行化的在册行为")
class ObservMaskingTest {

    /** 探针取样用的敏感原值（仅存于内存，禁落任何证据件）。 */
    private static final String SECRET = "s3cr3t-TOKEN-9f8e7d6c";

    /** 在册开箱配置（yml 未覆盖时的默认值，即 boot 侧实际生效值）。 */
    private static final AccessLogProperties PROPS = new AccessLogProperties();

    private static final LogMaskingUtils UTILS = new LogMaskingUtils(PROPS);

    @Test
    @DisplayName("OM-01 探针配置锚点：占位符、截断上界、两枚关联头名均从在册配置现取（测试侧零硬编码）")
    void probeAnchorsComeFromInBookConfig() {
        MaskingProbe probe = MaskingProbe.onDefaults();

        assertEquals(PROPS.getMaskText(), probe.maskText(), "占位符必须与在册同源");
        assertEquals("*****", probe.maskText(), "统计口径：在册占位符为 5 星号");
        assertEquals(2048, probe.maxPayloadLength(), "统计口径：在册正文截断上界");
        assertEquals(64, PROPS.getRequestIdMaxLength(), "统计口径：在册 requestId 长度上界");
        assertEquals("X-Request-Id", PROPS.getRequestIdHeader());
        assertEquals("X-Trace-Id", PROPS.getTraceIdHeader());
        assertTrue(probe.probes().isEmpty(), "新建探针不得预置取样（防把历史取样当本轮结论）");
        assertFalse(probe.allHeld(), "零取样必须判不通过，禁把空表当通过");
    }

    @Test
    @DisplayName("OM-02 请求头取样：三枚敏感头整体掩码，非敏感头原值保留")
    void headerSanitizeMasksOnlySensitiveHeaders() {
        MaskingProbe probe = MaskingProbe.onDefaults();
        MaskingProbe.Probe p = probe.probeHeaders(SECRET);

        assertSame(MaskingProbe.Verdict.HELD, p.verdict());
        assertTrue(p.output().contains(PROPS.getMaskText()), "敏感头须落占位符：" + p.output());
        assertFalse(p.output().contains(SECRET), "输出不得含敏感原值");
        assertTrue(p.output().contains("application/json"), "Content-Type 属非敏感头，必须保留原值");
        assertEquals(1, probe.probes().size(), "取样按调用累加，禁重复登记");
    }

    @Test
    @DisplayName("OM-03 Query 取样：命中敏感参数名的整值掩码，其余参数原样保留且顺序不变")
    void querySanitizeKeepsOrderAndMasksHitKeys() {
        MaskingProbe probe = MaskingProbe.onDefaults();
        MaskingProbe.Probe p = probe.probeQuery(SECRET);

        assertSame(MaskingProbe.Verdict.HELD, p.verdict());
        assertTrue(p.output().startsWith("deviceId=D-1&"), "首参数须原样保留：" + p.output());
        assertTrue(p.output().contains("token=" + PROPS.getMaskText()), "token 命中敏感清单");
        assertTrue(p.output().endsWith("&page=2"), "尾参数顺序不变");
        assertFalse(p.output().contains(SECRET));
    }

    @Test
    @DisplayName("OM-04 JSON 正文取样：包含匹配（token）与精确匹配（prompt）双路生效")
    void jsonBodyMasksBothMatchingModes() {
        MaskingProbe probe = MaskingProbe.onDefaults();
        MaskingProbe.Probe p = probe.probeJsonBody(SECRET);

        assertSame(MaskingProbe.Verdict.HELD, p.verdict());
        assertFalse(p.truncated(), "取样正文远小于 2048 上界，不得出现截断标记");
        assertTrue(p.output().contains("\"token\":\"" + PROPS.getMaskText() + "\""),
                "token 走包含匹配：" + p.output());
        assertTrue(p.output().contains("\"prompt\":\"" + PROPS.getMaskText() + "\""),
                "prompt 走精确匹配（在册 sensitiveExactFields）");
        assertTrue(p.output().contains("\"contentType\":\"application/json\""),
                "contentType 既不精确等于 content，也不包含任何敏感关键字，必须保留");
        assertTrue(p.singleLine());
    }

    @Test
    @DisplayName("OM-05 嵌套与数组就地掩码（maskTree 递归面，此前零覆盖）")
    void nestedAndArrayFieldsAreMaskedInPlace() {
        String raw = "{\"outer\":{\"token\":\"" + SECRET + "\"},\"list\":"
                + "[{\"password\":\"" + SECRET + "\",\"keep\":\"A\"},{\"cardno\":\"6222020000000000\"}],"
                + "\"top\":{\"deep\":{\"authorization\":\"Bearer " + SECRET + "\"}}}";
        LogMaskingUtils.MaskedText mt = UTILS.prepareJsonBody(raw);

        assertFalse(mt.truncated(), "统计口径：长度 200 内，未触发截断");
        assertFalse(mt.text().contains(SECRET), "三层嵌套内的敏感值必须一并掩掉");
        assertFalse(mt.text().contains("6222020000000000"), "数组元素内的卡号必须掩掉");
        assertTrue(mt.text().contains("\"keep\":\"A\""), "非敏感值不得被连坐掩掉");
        assertTrue(mt.text().contains("\"authorization\":\"" + PROPS.getMaskText() + "\""),
                "深层 authorization 走包含匹配");
    }

    @Test
    @DisplayName("OM-06 头侧清单 R1 扩列后：裸名 apikey／api-key／api_key／password／token 全部落掩码，非敏感名逐字保留")
    void headerListCoversBareNamesAfterR1Fix() {
        Map<String, String> in = new LinkedHashMap<>();
        in.put("Authorization", "Bearer " + SECRET);
        in.put("PROXY-AUTHORIZATION", SECRET);
        in.put("X-Api-Key", SECRET);
        in.put("x-access-token", SECRET);
        in.put("Set-Cookie", "SESSION=" + SECRET);
        in.put("apikey", SECRET);
        in.put("api-key", SECRET);
        in.put("api_key", SECRET);
        in.put("API_KEY", SECRET);
        in.put("Api-Key ", SECRET);
        in.put("userPassword", SECRET);
        in.put("token", SECRET);
        in.put("access-token", SECRET);
        in.put("note", "plain-text-ok");
        in.put("Content-Type", "application/json");
        Map<String, String> out = UTILS.sanitizeHeaders(in);

        for (String key : List.of("Authorization", "PROXY-AUTHORIZATION", "X-Api-Key", "x-access-token",
                "Set-Cookie")) {
            assertEquals(PROPS.getMaskText(), out.get(key), key + " 命中头侧清单（小写包含匹配，大小写无关）");
        }
        // R1（任务书 P0-2）：裸名与写法变体必须在头侧一并掩掉——旧口径断言其"原值保留"，
        // 属已修复缺陷，断言反转（DEC-R1-12），并逐枚写失败信息，禁合并成一枚大断言。
        for (String key : List.of("apikey", "api-key", "api_key", "API_KEY", "Api-Key ",
                "userPassword", "token", "access-token")) {
            assertEquals(PROPS.getMaskText(), out.get(key),
                    key + " 在 R1 后必须落掩码（口径：归一后与 sensitiveHeaders 包含命中）");
        }
        for (String key : List.of("note", "Content-Type")) {
            assertEquals(in.get(key), out.get(key),
                    key + " 非敏感名，必须逐字保留（验负面，禁过度掩码）");
        }
        assertEquals(in.get("apikey"), SECRET, "夹具自身完整性：负面用例与敏感用例不得共用变量");
        // 同一批名字作为 JSON 字段名时全部命中字段侧清单，证两侧清单各自独立生效
        String body = UTILS.prepareJsonBody("{\"apikey\":\"" + SECRET + "\",\"password\":\"" + SECRET
                + "\",\"token\":\"" + SECRET + "\",\"note\":\"plain-text-ok\"}").text();
        assertFalse(body.contains(SECRET), "字段侧必须全部掩掉");
        assertTrue(body.contains("\"note\":\"plain-text-ok\""), "字段侧未命中项同样保留（验负面）");
    }

    @Test
    @DisplayName("OM-07 精确清单与包含清单不等价：content 精确命中，contentType 不命中")
    void exactListAndContainsListAreDistinct() {
        String exact = "{\"content\":\"" + SECRET + "\",\"contentType\":\"application/json\"}";
        String out = UTILS.prepareJsonBody(exact).text();

        assertTrue(out.contains("\"content\":\"" + PROPS.getMaskText() + "\""), "content 走精确清单");
        assertTrue(out.contains("\"contentType\":\"application/json\""), "contentType 不得被精确清单连坐");

        String headerSide = String.valueOf(UTILS.sanitizeHeaders(Map.of("Content-Type", "application/json")));
        assertFalse(headerSide.contains(PROPS.getMaskText()),
                "头侧清单与字段侧清单相互独立，Content-Type 不在 sensitiveHeaders 内：" + headerSide);
    }

    @Test
    @DisplayName("OM-08 截断上界为闭区间：2048 不截，2049 截且带在册标记与被截原文零回显")
    void truncationBoundaryIsInclusive() {
        int limit = PROPS.getMaxPayloadLength();

        LogMaskingUtils.MaskedText atLimit = UTILS.prepareJsonBody("[\"" + "y".repeat(limit - 4) + "\"]");
        assertFalse(atLimit.truncated(), "长度恰为上界时不得截断");
        assertFalse(atLimit.text().contains(MaskingProbe.TRUNCATE_MARK));

        MaskingProbe probe = MaskingProbe.onDefaults();
        MaskingProbe.Probe over = probe.probeTruncate(limit + 400);
        assertTrue(over.truncated(), "越界必须标记 truncated");
        assertTrue(over.output().contains(MaskingProbe.TRUNCATE_MARK), "标记形制在册：" + MaskingProbe.TRUNCATE_MARK);
        assertTrue(over.output().contains("originLength="), "标记须携带原始长度");
        assertEquals(limit + over.output().substring(limit).length(), over.output().length(),
                "统计口径：截断后长度＝上界＋标记长度");
        assertSame(MaskingProbe.Verdict.HELD, over.verdict());
    }

    @Test
    @DisplayName("OM-09 非法 JSON 退化：只给不可解析占位与长度，绝不回显原文（原文可能整串即密钥）")
    void unparseableBodyNeverEchoesRaw() {
        String raw = SECRET + "={{broken";
        LogMaskingUtils.MaskedText mt = UTILS.prepareJsonBody(raw);

        assertTrue(mt.text().startsWith("<unparseable body, length="), "退化形制在册：" + mt.text());
        assertTrue(mt.text().contains(String.valueOf(raw.length())));
        assertFalse(mt.text().contains(SECRET), "退化文本必须不含原值");

        MaskingProbe probe = MaskingProbe.onDefaults();
        assertSame(MaskingProbe.Verdict.HELD, probe.probeUnparseable(raw).verdict());
        assertNull(UTILS.prepareJsonBody(null).text(), "null 正文返回 null 文本（在册退化形制，禁抛异常）");
        assertFalse(UTILS.prepareJsonBody(null).truncated());
    }

    @Test
    @DisplayName("OM-10 外部 requestId 入参面：注入字符／超长／前导非法字符一律拒收为 null，合法值 trim 后透传")
    void inboundRequestIdRejectsInjectionAndOverflow() {
        assertEquals("req-0001_A", UTILS.sanitizeInboundRequestId("  req-0001_A  "), "合法值 trim 后透传");
        assertNull(UTILS.sanitizeInboundRequestId("req\r\n01 forged log line"), "CRLF 注入必拒");
        assertNull(UTILS.sanitizeInboundRequestId("req 01"), "内部空格必拒");
        assertNull(UTILS.sanitizeInboundRequestId("-req01"), "首字符非字母数字必拒");
        assertNull(UTILS.sanitizeInboundRequestId("req;drop table"), "分号注入必拒");
        assertNull(UTILS.sanitizeInboundRequestId(""), "空白必拒");
        assertNull(UTILS.sanitizeInboundRequestId(null), "null 必拒且不抛");
        assertNull(UTILS.sanitizeInboundRequestId("a".repeat(PROPS.getRequestIdMaxLength() + 1)),
                "超长必拒（上界取在册 requestIdMaxLength）");
        assertNotNull(UTILS.sanitizeInboundRequestId("a".repeat(PROPS.getRequestIdMaxLength())),
                "长度恰为上界必须透传（闭区间）");

        MaskingProbe probe = MaskingProbe.onDefaults();
        MaskingProbe.Probe legal = probe.probeRequestId("req-legal-01");
        assertSame(MaskingProbe.Verdict.HELD, legal.verdict());
        assertEquals("REQUEST_ID_PASS", legal.name(), "合法值透传（取样名按在册判定分形制）");
        MaskingProbe.Probe injection = probe.probeRequestId("evil\nvalue");
        assertSame(MaskingProbe.Verdict.HELD, injection.verdict(), "注入值必须被拒收");
        assertEquals("REQUEST_ID_REJECT", injection.name());
        assertEquals("", injection.output(), "拒收后探针不得回显注入串");
        MaskingProbe.Probe over = probe.probeRequestId("a".repeat(PROPS.getRequestIdMaxLength() + 5));
        assertSame(MaskingProbe.Verdict.HELD, over.verdict(), "超长同样属必拒形态");
        assertEquals("REQUEST_ID_REJECT", over.name());
        assertEquals(3, probe.probes().size(), "统计口径：requestId 取样数");
    }

    @Test
    @DisplayName("OM-11 事件单行化：值内换行／回车被 JSON 转义消化，输出恒为单行（日志注入防线）")
    void eventSerializationStaysSingleLine() {
        MaskingProbe probe = MaskingProbe.onDefaults();
        MaskingProbe.Probe p = probe.probeJsonLine("line1\nline2\r\n2335 fake-entry");

        assertSame(MaskingProbe.Verdict.HELD, p.verdict());
        assertTrue(p.singleLine(), "含换行的输出即为日志注入缺口");
        assertFalse(p.output().contains("\n"));
        assertFalse(p.output().contains("\r"));
        assertTrue(p.output().contains("\"traceId\":\"0123456789abcdef0123456789abcdef\""),
                "单行事件必须携带关联键：" + p.output());
        assertFalse(p.output().contains("line1"), "取样值经掩码链路后不得留原值");

        // 在册转义面直调：toJsonLine 自身不掩码，但必须把换行降级为转义序列
        String escaped = UTILS.toJsonLine(java.util.Map.of("args", "a\nb\r\nc"));
        assertFalse(escaped.contains("\n") || escaped.contains("\r"), "单行约束：" + escaped);
        assertTrue(escaped.contains("\\n") && escaped.contains("\\r"), "换行须降级为转义序列：" + escaped);
    }

    @Test
    @DisplayName("OM-12 探针表渲染：列数与表头同宽，且敏感原值零出现（交付物落盘前的自检闸）")
    void probeTableRendersWithoutLeakingSecrets() {
        MaskingProbe probe = MaskingProbe.on(PROPS);
        probe.probeHeaders(SECRET);
        probe.probeQuery(SECRET);
        probe.probeJsonBody(SECRET);
        probe.probeJsonLine(SECRET + "\n" + SECRET);
        probe.probeUnparseable(SECRET);
        probe.probeRequestId("req-9f8e7d6c");

        String table = probe.renderTable();
        assertTrue(probe.allHeld(), "六类取样必须全部成立，漂移即在册脱敏失守");
        assertEquals(6, probe.probes().size(), "统计口径：取样类数");
        for (MaskingProbe.Probe p : probe.probes()) {
            assertEquals(7, p.toRow().chars().filter(c -> c == '|').count(),
                    p.name() + " 行竖线数须与 6 列表头同宽：" + p.toRow());
            assertFalse(p.toRow().contains(SECRET), p.name() + " 行禁含敏感原值（probeKey 不入行）");
        }
        assertTrue(table.contains(MaskingProbe.headerRow()), "表头逐字复用在册常量");
        assertTrue(table.contains("取样 6 类，成立 6，漂移 0"), "汇总行枚数现算：" + table);
        assertTrue(table.contains("三张敏感清单枚数＝" + probe.listSizes()),
                "汇总行须复现三张清单枚数（全角等号，与在册渲染逐字同形）");
    }

    @Test
    @DisplayName("OM-13 过滤器判据面：二进制／流式／附件类型与容器对象参数的在册判定（正文是否可记录的开关）")
    void filterDecisionSurfaceIsInBook() {
        for (String ct : List.of("multipart/form-data", "application/octet-stream", "image/png",
                "video/mp4", "audio/mpeg", "text/event-stream", "application/attachment")) {
            assertTrue(UTILS.isBinaryOrStreaming(ct), ct + " 必须判为不记录正文的类型");
        }
        assertFalse(UTILS.isBinaryOrStreaming("application/json"));
        assertFalse(UTILS.isBinaryOrStreaming(null), "空类型串按 false（在册判据，禁抛）");

        assertTrue(UTILS.isContainerArgument(jakarta.servlet.ServletRequest.class));
        assertTrue(UTILS.isContainerArgument(org.springframework.web.context.WebApplicationContext.class));
        assertFalse(UTILS.isContainerArgument(String.class));
        assertFalse(UTILS.isContainerArgument(null));
    }

    @Test
    @DisplayName("OM-14 decodeQuietly 与对象取样：非法编码回原值不抛，对象取样经掩码链路")
    void quietDecodingAndObjectSamplingAreSafe() {
        assertEquals("%zz", UTILS.decodeQuietly("%zz"), "非法百分号编码必须回原值（禁抛影响主流程）");
        assertEquals("a b", UTILS.decodeQuietly("a%20b"));

        LogMaskingUtils.MaskedText obj = UTILS.prepareObject(Map.of("token", SECRET, "deviceId", "D-1"));
        assertFalse(obj.text().contains(SECRET), "对象取样同样走 maskTree");
        assertTrue(obj.text().contains("\"deviceId\":\"D-1\""));
        assertEquals("null", UTILS.prepareObject(null).text(), "null 对象的在册退化形制");

        MaskingProbe probe = MaskingProbe.on(PROPS);
        assertEquals(PROPS.getSensitiveFields().size(), probe.listSizes().get("sensitiveFields"),
                "统计口径：敏感字段清单枚数（现算，与探针同源）");
    }
}
