package com.zl.d65.mcp;

import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * R02｜代次归属：执行轮新增主源码件（§14 D-13 甲，用户「全部走推荐」；本代第 2 枚新增件，
 * 仍在上限 3 件内）。承载需求②「相同请求错误语义一致」中唯一落在判定权威之外的一格：
 * 非法帧在传输层（SDK {@code HttpServletStreamableServerTransportProvider#doPost}）失败时的
 * 对外错误体。
 *
 * localizedMessage} 五键，实测长度 11480 字符），内含 SDK 类的文件名·行号·方法名与解析器
 * 报错原文。这与本项目在治理面已经承诺的「只出机器码，不出堆栈」（
 * {@code ToolInvokeController} 响应纪律、{@code CatalogBackedToolCallback} L230 注释）直接冲突，
 * 也使三面错误语义不可对齐，故本代立项整改。</p>
 *
 * <p><b>最小面形制（为何是包装 servlet 而非改前代件）</b>：任务书 D-13 甲授权形态为
 * 「新增件 或 改 {@code McpServerTransportConfiguration}」，不含改 {@code AuthContextFilter}
 * 与 SDK；且泄漏发生在 SDK 写出时刻，只有位于其上游、又能完全掌控响应对象的层才能改写。
 * 因此本件以 <b>委托 servlet</b> 形式包住既有 transport bean：转发全部请求，只在
 * 「状态码 ≥ 400 且响应尚未真正发出」时把错误体替换为固定 JSON-RPC 错误帧，
 * 堆栈改记服务端日志（不外显）。其余路径逐字透传，零语义变更。</p>
 *
 * <p><b>流式安全（关键设计）</b>：STREAMABLE 的正常应答可能是 {@code text/event-stream}
 * 分帧推送，绝不能被缓冲吞掉。故本件采用「<i>先缓冲、满足任一逃逸条件立即转直通</i>」：
 * ① 响应已提交（{@code isCommitted}）；② 内容类型含 {@code text/event-stream}；
 * ③ 显式 {@code flushBuffer()}／{@code sendError}；④ 缓冲超过 {@link #BUFFER_CAP} 字节。
 * 任一命中即把已缓冲字节按序推给真实流并进入直通模式，此后不再改写。</p>
 *
 * <p><b>关联不变量</b>：I2 判定权威唯一（本件不产生任何 {@code ToolStatus}/{@code reasonCode}
 * 判定，只处理传输层错误体形状）；I9 在册事实更正——整改后本代文档方可写「非法帧错误体已
 * 收敛为固定帧」，且仅指 MCP 传输面 4xx，不含其它面。</p>
 *
 * <p><b>DEC-07 甲追加职责（第二道）</b>：除错误体收敛外，本代把「能力未声明却仍被调用」
 * 的 method 面从 SDK 的<b>沉默</b>收口为确定性 {@code -32601}。立项依据是 D62 S35 实测的不对称：
 * 关态 {@code resources/list} 有 {@code -32601}，而关态 {@code prompts/list} 服务端不回任何帧，
 * 客户端只能等超时（DEF-D62-07）。截击集合＝{@link #RESOURCE_METHODS}／{@link #PROMPT_METHODS}／
 * {@link #COMPLETION_METHODS}，三键真值由 {@code spring.ai.mcp.server.capabilities.*} 注入，
 * 声明为 true 的面一律放行。工具面、{@code initialize}、{@code ping}、{@code notifications/*}
 * 永不被本件截击。为读 method 而消费过一次输入流，故以 {@code CachedBodyRequest} 回放字节，
 * 保证委托件读到的请求体与改造前逐字相同。</p>
 */
public final class McpErrorBodySanitizingServlet extends HttpServlet {

    private static final Logger LOG = LoggerFactory.getLogger(McpErrorBodySanitizingServlet.class);

    private static final long serialVersionUID = 1L;

    /** 对外唯一稳定错误帧（与 {@code AuthContextFilter} 的拒绝帧同形制，无细节、无回显）。 */
    static final String STABLE_ERROR_BODY =
            "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32600,\"message\":\"invalid request\"}}";

    /**
     * 泄漏标记（判据源：S33 实测错误体原文键集与 SDK 帧名，非推测）。
     * 命中任一即改写；未命中的 4xx 原样透传，避免把既有业务错误帧改成通用帧。
     */
    private static final List<String> LEAK_MARKERS = List.of(
            "stackTrace", "\"className\"", "\"fileName\"", "\"lineNumber\"",
            "\"localizedMessage\"", "\"suppressed\"",
            "io.modelcontextprotocol", "org.springframework", "java.lang.", "\tat ", "Caused by:");

    /** 缓冲上限：超过即转直通（错误体实测最者为 11 KB 量级，64 KB 足够且远小于流式响应）。 */
    private static final int BUFFER_CAP = 64 * 1024;

    /**
     * DEC-07 甲｜未声明能力的沉默面（实测锚：D62 S35 臂——关态 {@code resources/list} 由 SDK
     * 回 {@code -32601}，而关态 {@code prompts/list} <b>服务端完全不回帧</b>，客户端只能等
     * request-timeout 到点，见 {@code docs/evidence/D62/verify/defects-registered.md} 与
     * {@code test/boot-flow.md}）。本集合把该不对称收口为确定性拒绝。
     */
    private static final Set<String> RESOURCE_METHODS = Set.of(
            "resources/list", "resources/templates/list", "resources/read",
            "resources/subscribe", "resources/unsubscribe");

    private static final Set<String> PROMPT_METHODS =
            Set.of("prompts/list", "prompts/get");

    private static final Set<String> COMPLETION_METHODS = Set.of("completion/complete");

    /** 未声明时的稳定拒绝体（-32601 Method not found，与 SDK 自带 resources 面拒绝同码同形）。 */
    static final String UNDECLARED_METHOD_BODY_TEMPLATE =
            "{\"jsonrpc\":\"2.0\",\"id\":%s,\"error\":{\"code\":-32601,"
                    + "\"message\":\"method not found: capability not declared\"}}";

    private final HttpServletStreamableServerTransportProvider delegate;

    /** 服务端是否声明 resources 能力（源＝{@code spring.ai.mcp.server.capabilities.resource}）。 */
    private final boolean resourceCapabilityDeclared;

    /** 服务端是否声明 prompts 能力（源＝{@code spring.ai.mcp.server.capabilities.prompt}）。 */
    private final boolean promptCapabilityDeclared;

    /** 服务端是否声明 completion 能力（源＝{@code spring.ai.mcp.server.capabilities.completion}）。 */
    private final boolean completionCapabilityDeclared;

    /**
     * 兼容形制：三能力全视为已声明 → 本件退化为"纯错误体收敛"，行为与 D62 终版逐字一致。
     * 生产装配不走此口（见 {@code McpServerTransportConfiguration} 显式传三键）。
     */
    public McpErrorBodySanitizingServlet(HttpServletStreamableServerTransportProvider delegate) {
        this(delegate, true, true, true);
    }

    public McpErrorBodySanitizingServlet(HttpServletStreamableServerTransportProvider delegate,
                                         boolean resourceCapabilityDeclared,
                                         boolean promptCapabilityDeclared,
                                         boolean completionCapabilityDeclared) {
        this.delegate = delegate;
        this.resourceCapabilityDeclared = resourceCapabilityDeclared;
        this.promptCapabilityDeclared = promptCapabilityDeclared;
        this.completionCapabilityDeclared = completionCapabilityDeclared;
    }

    /** 只读探针（供装配自证测试断言三键真值，不暴露可变状态）。 */
    public boolean isResourceCapabilityDeclared() {
        return resourceCapabilityDeclared;
    }

    public boolean isPromptCapabilityDeclared() {
        return promptCapabilityDeclared;
    }

    public boolean isCompletionCapabilityDeclared() {
        return completionCapabilityDeclared;
    }

    @Override
    public void init(ServletConfig config) throws ServletException {
        super.init(config);
        // 委托件不再由容器实例化，其 ServletConfig/ServletContext 须由本件显式补喂，
        // 否则 SDK 内部取 getServletContext() 会为 null（GenericServlet.init 仅赋值，可安全重复调）。
        delegate.init(config);
    }

    @Override
    public void destroy() {
        try {
            delegate.destroy();
        } finally {
            super.destroy();
        }
    }

    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        // DEC-07 甲｜第一道：未声明能力的 method 面在此显式拒绝，不再交给委托件沉默。
        HttpServletRequest target = req;
        String frameBody = null;
        long len = req.getContentLengthLong();
        if (len >= 0 && len <= BUFFER_CAP && isJsonPost(req)) {
            frameBody = new String(req.getInputStream().readNBytes((int) len), StandardCharsets.UTF_8);
            String method = topLevelValue(frameBody, "method");
            if (method != null && !method.startsWith("[") && isUndeclared(method)) {
                LOG.info("d65_mcp_undeclared_method_intercepted method={} capResource={} capPrompt={} capCompletion={}",
                        method, resourceCapabilityDeclared, promptCapabilityDeclared,
                        completionCapabilityDeclared);
                writeUndeclared(resp, frameBody);
                return;
            }
            target = new CachedBodyRequest(req, frameBody);
        }

        SanitizingResponse wrapped = new SanitizingResponse(resp);
        try {
            delegate.service(target, wrapped);
        } catch (RuntimeException | ServletException | IOException ex) {
            // 委托件把异常抛出（未自行写响应）：堆栈只进服务端日志，对外给固定帧。
            LOG.warn("d65_mcp_transport_exception type={} message={} passthrough={}",
                    ex.getClass().getName(), brief(ex.getMessage()), wrapped.passthrough);
            if (wrapped.passthrough || resp.isCommitted()) {
                throw ex;
            }
            wrapped.discardBuffer();
            writeStable(resp, HttpServletResponse.SC_BAD_REQUEST);
            return;
        }

        int status = wrapped.getStatus();
        if (status >= 400 && !wrapped.passthrough && !resp.isCommitted()) {
            String body = wrapped.bufferedText();
            String marker = firstMarker(body);
            if (marker != null) {
                LOG.info("d65_mcp_error_body_sanitized status={} rawLen={} marker={} clientLen={}",
                        status, body.length(), marker, STABLE_ERROR_BODY.length());
                wrapped.discardBuffer();
                writeStable(resp, status);
                return;
            }
        }
        wrapped.releaseBuffered();
    }

    private void writeStable(HttpServletResponse resp, int status) throws IOException {
        resp.setStatus(status);
        resp.setContentType("application/json;charset=UTF-8");
        byte[] out = STABLE_ERROR_BODY.getBytes(StandardCharsets.UTF_8);
        resp.setContentLength(out.length);
        resp.getOutputStream().write(out);
        resp.getOutputStream().flush();
    }

    private static String firstMarker(String body) {
        for (String marker : LEAK_MARKERS) {
            if (body.contains(marker)) {
                return marker;
            }
        }
        return null;
    }

    private static String brief(String s) {
        return s == null || s.length() <= 160 ? s : s.substring(0, 160) + "...";
    }

    /** 仅处理「POST ＋ application/json」帧；GET（SSE 订阅流）与 DELETE（会话终止）零介入。 */
    private static boolean isJsonPost(HttpServletRequest req) {
        if (!"POST".equalsIgnoreCase(req.getMethod())) {
            return false;
        }
        String ct = req.getContentType();
        return ct != null && ct.toLowerCase(Locale.ROOT).contains("application/json");
    }

    /**
     * 判定 method 是否落在"能力未声明"的面上。
     *
     * <p>只在对应能力键为 false 时截击；{@code notifications/*} 永不截击（通知无响应体，
     * 自造 -32601 反而破坏 JSON-RPC 语义）。工具面与 initialize／ping 等基础面永不截击——
     * 本件无权判定工具可达性（I2 判定权威唯一），越权与未知工具仍由 {@code ToolInvokeService}
     * 与 SDK 自己给码。</p>
     */
    private boolean isUndeclared(String rawMethod) {
        String method = unquote(rawMethod);
        if (method.isEmpty() || method.startsWith("notifications/")) {
            return false;
        }
        if (RESOURCE_METHODS.contains(method)) {
            return !resourceCapabilityDeclared;
        }
        if (PROMPT_METHODS.contains(method)) {
            return !promptCapabilityDeclared;
        }
        return COMPLETION_METHODS.contains(method) && !completionCapabilityDeclared;
    }

    private static String unquote(String token) {
        if (token == null) {
            return "";
        }
        String t = token.trim();
        if (t.length() >= 2 && t.charAt(0) == '"' && t.charAt(t.length() - 1) == '"') {
            return t.substring(1, t.length() - 1);
        }
        return t;
    }

    /**
     * 顶层 JSON-RPC 取值器（零新增依赖，非通用解析器）：只在最外层对象（depth==1）找键，
     * 返回原始 token（字符串含引号，数字/布尔/null 为字面量），找不到返回 null。
     *
     * <p>刻意不引入 Jackson 绑定：本件位于传输层最外侧，解析失败必须退化为"不截击、原样转发"，
     * 不能因为一个自写解析器抛异常而把正常请求带崩（S33 那一类"判据本身有洞"的教训）。</p>
     */
    static String topLevelValue(String json, String key) {
        if (json == null || json.isEmpty()) {
            return null;
        }
        String needle = "\"" + key + "\"";
        int depth = 0;
        boolean inString = false;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '{' || c == '[') {
                depth++;
            } else if (c == '}' || c == ']') {
                depth--;
            } else if (c == '"') {
                if (depth == 1 && json.regionMatches(i, needle, 0, needle.length())) {
                    int j = i + needle.length();
                    while (j < json.length() && Character.isWhitespace(json.charAt(j))) {
                        j++;
                    }
                    if (j >= json.length() || json.charAt(j) != ':') {
                        return null;
                    }
                    j++;
                    while (j < json.length() && Character.isWhitespace(json.charAt(j))) {
                        j++;
                    }
                    if (j >= json.length()) {
                        return null;
                    }
                    int start = j;
                    if (json.charAt(j) == '"') {
                        j++;
                        while (j < json.length()) {
                            char d = json.charAt(j);
                            if (d == '\\') {
                                j += 2;
                                continue;
                            }
                            if (d == '"') {
                                j++;
                                break;
                            }
                            j++;
                        }
                        return json.substring(start, j);
                    }
                    while (j < json.length() && ",}]\r\n\t ".indexOf(json.charAt(j)) < 0) {
                        j++;
                    }
                    return json.substring(start, j);
                }
                inString = true;
            }
        }
        return null;
    }

    /** 关态能力面的确定性拒绝：HTTP 200 ＋ JSON-RPC -32601（对齐 SDK 对 resources 面的实测形态）。 */
    private void writeUndeclared(HttpServletResponse resp, String body) throws IOException {
        String id = unquoteId(topLevelValue(body, "id"));
        String frame = String.format(Locale.ROOT, UNDECLARED_METHOD_BODY_TEMPLATE, id);
        resp.setStatus(HttpServletResponse.SC_OK);
        resp.setContentType("application/json;charset=UTF-8");
        byte[] out = frame.getBytes(StandardCharsets.UTF_8);
        resp.setContentLength(out.length);
        resp.getOutputStream().write(out);
        resp.getOutputStream().flush();
    }

    private static String unquoteId(String raw) {
        return (raw == null || raw.isEmpty()) ? "null" : raw;
    }

    /**
     * 请求体回放包装：本件为判定 method 读过一次输入流，必须让委托件仍能读到同一份字节，
     * 否则 SDK 解析为空帧——这是"截击"改造唯一的真实风险点，故 getInputStream/getReader
     * 一并覆盖，且仅在完整读取（readNBytes 按 Content-Length 取足）后才启用。
     */
    private static final class CachedBodyRequest extends HttpServletRequestWrapper {

        private final byte[] body;

        CachedBodyRequest(HttpServletRequest request, String body) {
            super(request);
            this.body = body.getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream src = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return src.read();
                }

                @Override
                public boolean isFinished() {
                    return src.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(jakarta.servlet.ReadListener listener) {
                    // 同步读模式：本面不驱动异步读。契约方法名实测为 onAllDataRead()
                    // （不是 onAllDataReadCompleted()，mvn-03 编译失败已证），且声明
                    // throws IOException（mvn-04 二次失败已证）→ 必须捕获，不外抛。
                    if (listener != null && isFinished()) {
                        try {
                            listener.onAllDataRead();
                        } catch (IOException ex) {
                            listener.onError(ex);
                        }
                    }
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(
                    new ByteArrayInputStream(body), StandardCharsets.UTF_8));
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }
    }

    /**
     * 缓冲型响应包装：未直通前写入进内存，直通后一律落真实流。
     */
    private static final class SanitizingResponse extends HttpServletResponseWrapper {

        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream(4096);
        private final HttpServletResponse raw;
        private boolean passthrough;
        private boolean usingOutputStream;
        private boolean usingWriter;
        private PrintWriter writer;

        SanitizingResponse(HttpServletResponse response) {
            super(response);
            this.raw = response;
        }

        @Override
        public ServletOutputStream getOutputStream() throws IOException {
            if (usingWriter) {
                throw new IllegalStateException("getWriter() 已被调用");
            }
            usingOutputStream = true;
            if (passthrough) {
                return raw.getOutputStream();
            }
            return new BufferingOutputStream();
        }

        @Override
        public PrintWriter getWriter() throws IOException {
            if (usingOutputStream) {
                throw new IllegalStateException("getOutputStream() 已被调用");
            }
            usingWriter = true;
            if (writer == null) {
                String enc = getCharacterEncoding();
                java.nio.charset.Charset cs = (enc == null || enc.isEmpty())
                        ? StandardCharsets.UTF_8
                        : java.nio.charset.Charset.forName(enc);
                writer = new PrintWriter(new java.io.OutputStreamWriter(new BufferingOutputStream(), cs), true);
            }
            return writer;
        }

        @Override
        public void setContentType(String type) {
            super.setContentType(type);
            if (type != null && type.toLowerCase(Locale.ROOT).contains("text/event-stream")) {
                // 流式应答：立即直通，禁止缓冲（否则 SSE 分帧会被压成一次性响应）。
                switchToPassthrough();
            }
        }

        @Override
        public void setHeader(String name, String value) {
            super.setHeader(name, value);
            maybeEscape(name, value);
        }

        @Override
        public void addHeader(String name, String value) {
            super.addHeader(name, value);
            maybeEscape(name, value);
        }

        private void maybeEscape(String name, String value) {
            if (!passthrough && "Content-Type".equalsIgnoreCase(name) && value != null
                    && value.toLowerCase(Locale.ROOT).contains("text/event-stream")) {
                switchToPassthrough();
            }
        }

        @Override
        public void flushBuffer() throws IOException {
            if (passthrough) {
                raw.flushBuffer();
                return;
            }
            // 调用方要求刷新＝要立刻可见，缓冲语义让位于直通。
            switchToPassthrough();
            raw.flushBuffer();
        }

        @Override
        public void sendError(int sc, String msg) throws IOException {
            switchToPassthrough();
            raw.sendError(sc, msg);
        }

        @Override
        public void sendError(int sc) throws IOException {
            switchToPassthrough();
            raw.sendError(sc);
        }

        @Override
        public void sendRedirect(String location) throws IOException {
            switchToPassthrough();
            raw.sendRedirect(location);
        }

        @Override
        public void reset() {
            buffer.reset();
            passthrough = false;
            raw.reset();
        }

        @Override
        public void resetBuffer() {
            buffer.reset();
            raw.resetBuffer();
        }

        @Override
        public boolean isCommitted() {
            return raw.isCommitted();
        }

        String bufferedText() {
            return buffer.toString(StandardCharsets.UTF_8);
        }

        void discardBuffer() {
            buffer.reset();
        }

        /** 正常出口：把缓冲内容按序交给真实流（未改写时等价于逐字透传）。 */
        void releaseBuffered() throws IOException {
            if (passthrough) {
                raw.flushBuffer();
                return;
            }
            if (writer != null) {
                writer.flush();
            }
            byte[] bytes = buffer.toByteArray();
            buffer.reset();
            passthrough = true;
            if (bytes.length > 0) {
                raw.getOutputStream().write(bytes);
            }
            raw.flushBuffer();
        }

        private void switchToPassthrough() {
            if (passthrough) {
                return;
            }
            passthrough = true;
            try {
                if (writer != null) {
                    writer.flush();
                }
                byte[] bytes = buffer.toByteArray();
                buffer.reset();
                if (bytes.length > 0) {
                    raw.getOutputStream().write(bytes);
                    raw.flushBuffer();
                }
            } catch (IOException e) {
                LOG.warn("d65_mcp_sse_passthrough_flush_failed type={}", e.getClass().getName());
            }
        }

        private final class BufferingOutputStream extends ServletOutputStream {

            private boolean escaped;

            @Override
            public void write(int b) throws IOException {
                if (passthrough || escaped) {
                    raw.getOutputStream().write(b);
                    return;
                }
                buffer.write(b);
                if (buffer.size() > BUFFER_CAP) {
                    escaped = true;
                    switchToPassthrough();
                    raw.getOutputStream().write(b);
                }
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                if (passthrough || escaped) {
                    raw.getOutputStream().write(b, off, len);
                    return;
                }
                if (buffer.size() + len > BUFFER_CAP) {
                    escaped = true;
                    switchToPassthrough();
                    raw.getOutputStream().write(b, off, len);
                    return;
                }
                buffer.write(b, off, len);
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setWriteListener(WriteListener listener) {
                // 同步写出模式，容器异步写不在本端面使用；仍需按契约注册，避免 SDK 侧空指针。
                LOG.debug("d65_mcp_write_listener_registered");
            }

            @Override
            public void flush() throws IOException {
                if (passthrough || escaped) {
                    raw.getOutputStream().flush();
                }
            }

            @Override
            public void close() throws IOException {
                if (!passthrough && !escaped) {
                    // 委托件关闭流：视为写出完成，交由 service 收尾统一放行。
                    return;
                }
                raw.getOutputStream().close();
            }
        }
    }
}
