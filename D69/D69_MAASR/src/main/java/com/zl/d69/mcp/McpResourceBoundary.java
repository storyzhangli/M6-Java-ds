package com.zl.d69.mcp;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * R01｜代次归属：本代新增主源码件（§6.3 件1，≤4 件约束内）。
 * 判据来源：§4 裁决二（边界纯函数唯一入口）；R1-b/I1（词法拒绝集：..、%2e、%2f、反斜杠、
 * 超长段、非白名单枚举、query/fragment 一律不受理）。
 * 关联实物锚：KnowledgeCorpus.java load()（3 文档 8 片段真实 id，白名单逐字取自其静态语料）；
 * AccessPolicyService.java:30-31（标识段字符集与 128 长度上限复用 F17 同口径——
 * SAFE_VALUE_PATTERN 为包私有无法跨包引用，本件按同值字符集声明并在此注释锚定）；
 * sdk-probe P1（未注册 uri 由 SDK 注册表先挡 -32002，本件是模板展开态与双保险防线）。
 *
 * <p>MCP 资源 URI 边界：scheme/宿主双段等值 + 段集结构核对 + 标识符逐字白名单。
 * 白名单为显式枚举 Set（禁前缀匹配 / 禁通配 / 禁大小写折叠——I1 判据）；
 * 任何未命中输入统一 {@link Optional#empty()}，由调用方转协议层同形拒绝（I8）。</p>
 */
public final class McpResourceBoundary {

    /** 契约前缀（§6.1）：本代资源面唯一合法 scheme + 宿主。 */
    public static final String URI_PREFIX = "d69://fault-manual/";

    /** 片段级 URI 模板（D-07 甲：ResourceTemplate 注册值；占位符由 SDK 展开后走本件解析）。 */
    public static final String CHUNK_URI_TEMPLATE = "d69://fault-manual/{documentId}/chunks/{chunkId}";

    /** 文档级白名单（KnowledgeCorpus 静态语料逐字三枚）。 */
    public static final Set<String> DOCUMENT_IDS = Set.of(
            "DOC-CNC-COOLING-001", "DOC-SERVO-TROUBLE-002", "DOC-WORKORDER-SPEC-003");

    /** 片段级白名单（同上逐字八枚；归属一致性由 chunkId.startsWith(documentId + "-") 证明）。 */
    public static final Set<String> CHUNK_IDS = Set.of(
            "DOC-CNC-COOLING-001-C01", "DOC-CNC-COOLING-001-C02", "DOC-CNC-COOLING-001-C03",
            "DOC-SERVO-TROUBLE-002-C01", "DOC-SERVO-TROUBLE-002-C02", "DOC-SERVO-TROUBLE-002-C03",
            "DOC-WORKORDER-SPEC-003-C01", "DOC-WORKORDER-SPEC-003-C02");

    /** 标识符段长度上限：与 AccessPolicyService.java:30 MAX_VALUE_LENGTH 同值同口径（注释锚定）。 */
    static final int MAX_SEGMENT_LENGTH = 128;

    /** 标识符段字符集：与 AccessPolicyService.java:31 SAFE_VALUE_PATTERN 同口径（F17）。 */
    private static final Pattern SEGMENT = Pattern.compile("[A-Za-z0-9._:-]+");

    /** 模板占位段（uriTemplate 声明文本，非合法具体标识符，显式拒绝防误调）。 */
    private static final String TEMPLATE_SEGMENT_DOCUMENT_ID = "{documentId}";
    private static final String TEMPLATE_SEGMENT_CHUNK_ID = "{chunkId}";

    private McpResourceBoundary() {
    }

    /** 解析结果：chunkId=null 表示文档级；非 null 表示片段级（pair 一致性已在 parse 内证明）。 */
    public record Ref(String documentId, String chunkId) {
        public boolean chunkLevel() {
            return chunkId != null;
        }
    }

    /**
     * 唯一解析入口（R1-b）：结构非法 / 段非法 / 白名单未命中一律 empty。
     * 大小写敏感（URI scheme 与白名单 id 逐字等值）；query 与 fragment 不受理；
     * 百分号编码序列（%2e/%2f 等）因 '%' 不在段字符集而天然拒绝。
     */
    public static Optional<Ref> parse(String uri) {
        if (uri == null || !uri.startsWith(URI_PREFIX)) {
            return Optional.empty();
        }
        String rest = uri.substring(URI_PREFIX.length());
        // query/fragment/反斜杠/空路径整体拒绝（空串与首尾斜杠由段级校验兜底）
        if (rest.isEmpty() || rest.indexOf('?') >= 0 || rest.indexOf('#') >= 0 || rest.indexOf('\\') >= 0) {
            return Optional.empty();
        }
        String[] segs = rest.split("/", -1);
        if (segs.length == 1) {
            return validSegment(segs[0]) && DOCUMENT_IDS.contains(segs[0])
                    ? Optional.of(new Ref(segs[0], null)) : Optional.empty();
        }
        if (segs.length == 3 && "chunks".equals(segs[1])) {
            String doc = segs[0];
            String chunk = segs[2];
            if (!validSegment(doc) || !validSegment(chunk)) {
                return Optional.empty();
            }
            // pair 白名单：双段逐字命中 + 归属前缀一致（跨文档错配一律 empty）
            if (DOCUMENT_IDS.contains(doc) && CHUNK_IDS.contains(chunk)
                    && chunk.startsWith(doc + "-")) {
                return Optional.of(new Ref(doc, chunk));
            }
            return Optional.empty();
        }
        return Optional.empty();
    }

    /** 段级词法校验：字符集 + 长度 + 显式拒绝 "."/".."/含连续点序列（I1 点名判据）。 */
    static boolean validSegment(String seg) {
        return seg != null
                && !seg.isEmpty()
                && seg.length() <= MAX_SEGMENT_LENGTH
                && !seg.contains("..")
                && !seg.equals(".")
                && !seg.equals(TEMPLATE_SEGMENT_DOCUMENT_ID)
                && !seg.equals(TEMPLATE_SEGMENT_CHUNK_ID)
                && SEGMENT.matcher(seg).matches();
    }

    /** 文档级 URI 组装（注册与断言的唯一口径源，防手拼漂移）。 */
    public static String documentUri(String documentId) {
        return URI_PREFIX + Objects.requireNonNull(documentId, "documentId");
    }

    /** 片段级 URI 组装（同上）。 */
    public static String chunkUri(String documentId, String chunkId) {
        return URI_PREFIX + Objects.requireNonNull(documentId, "documentId")
                + "/chunks/" + Objects.requireNonNull(chunkId, "chunkId");
    }
}
