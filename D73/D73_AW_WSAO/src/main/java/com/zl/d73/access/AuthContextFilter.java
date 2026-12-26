package com.zl.d73.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d73.access.AuthContext;
import com.zl.d73.access.AuthContextHolder;
import com.zl.d73.access.AuthPrincipal;
import com.zl.d73.access.AuthTokenHasher;
import com.zl.d73.access.McpBearerContext;
import com.zl.d73.access.PrincipalRepository;
import com.zl.d73.common.Result;
import com.zl.d73.common.ResultCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 服务端可信身份过滤器（仅 app.access.enabled=true 装配，H2）。
 *
 * <p>解析 {@code Authorization: Bearer <token>} → SHA-256 → 凭据表 → AuthContext。
 * fail-closed（H5）：缺失 AUTH_REQUIRED、未命中 AUTH_INVALID、禁用 AUTH_DISABLED、
 * 过期 AUTH_EXPIRED、存储不可达 AUTH_STORE_UNAVAILABLE——一律 4001 稳定拒绝，
 * 不返回部分结果、不降级为无过滤。只回显稳定 reasonCode，不泄内部细节（H8）。</p>
 *
 * <p>日志卫生：任何分支都不打印 token 明文或其哈希（C20）。</p>
 */
public class AuthContextFilter extends OncePerRequestFilter {

    /** 请求属性键：供非 ThreadLocal 消费点（如 SSE 装配断言）读取。 */
    public static final String REQUEST_ATTRIBUTE = "d73.auth.context";

    /** MCP 端点面（三处双锁之一）：仅该前缀内的身份拒绝走 401/403/503 分流。 */
    static final String MCP_ENDPOINT_PATH = "/api/v1/mcp";

    private static final Logger log = LoggerFactory.getLogger(AuthContextFilter.class);
    private static final String BEARER_PREFIX = "Bearer ";

    private final PrincipalRepository principalRepository;

    private final ObjectMapper objectMapper;

    public AuthContextFilter(PrincipalRepository principalRepository, ObjectMapper objectMapper) {
        this.principalRepository = principalRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        AuthContext established = null;
        try {
            String header = request.getHeader("Authorization");
            if (header == null || header.isBlank()) {
                reject(request, response, "AUTH_REQUIRED");
                return;
            }
            if (!header.startsWith(BEARER_PREFIX) || header.length() <= BEARER_PREFIX.length()) {
                reject(request, response, "AUTH_FORMAT_INVALID");
                return;
            }
            String token = header.substring(BEARER_PREFIX.length()).strip();
            List<AuthPrincipal> rows;
            try {
                rows = principalRepository.findByTokenHash(AuthTokenHasher.sha256Hex(token));
            } catch (DataAccessException | IllegalStateException ex) {
                log.warn("凭据存储不可达，fail-closed 拒绝，异常类型={}", ex.getClass().getSimpleName());
                reject(request, response, "AUTH_STORE_UNAVAILABLE");
                return;
            }
            if (rows.isEmpty()) {
                reject(request, response, "AUTH_INVALID");
                return;
            }
            AuthPrincipal principal = rows.get(0);
            if (!principal.enabled()) {
                reject(request, response, "AUTH_DISABLED");
                return;
            }
            if (principal.expiresAt() != null && principal.expiresAt().isBefore(LocalDateTime.now())) {
                reject(request, response, "AUTH_EXPIRED");
                return;
            }
            established = principal.toContext();
            AuthContextHolder.set(established);
            // R1-a：Bearer 原文入请求态载体，供 MCP client 以调用者身份出帧（全仓唯一写入点）
            McpBearerContext.set(token);
            request.setAttribute(REQUEST_ATTRIBUTE, established);
            chain.doFilter(request, response);
        } finally {
            AuthContextHolder.clear();
            McpBearerContext.clear();
        }
    }

    private void reject(HttpServletRequest request, HttpServletResponse response,
                        String reasonCode) throws IOException {
        log.info("访问拒绝: reason={}, path={}", reasonCode, request.getRequestURI());
        if (targetsMcpEndpoint(request)) {
            // R1-d（D-04 甲）：MCP 面的身份拒绝必须在**传输层可判别**。
            // 旧形制（HTTP 200 + 业务信封 4001）喂进 JSON-RPC 解析器后，客户端只能得到
            // 「Invalid SSE response. Status code: 200 Line: {...}」+ 隐式 8s 握手阻塞，
            // 运维侧表现为「工具莫名消失」——拒绝语义与协议/网络故障不可分。
            // 分流只作用于 MCP 端点，REST 面（/api/v1/tools 等）的 200+4001 形态逐字保留。
            response.setStatus(mcpRejectStatus(reasonCode));
            response.setContentType("application/json;charset=UTF-8");
            // JSON-RPC 错误对象（协议层可解析形制）；message 只带稳定 reasonCode，
            // 零凭据、零堆栈、零内部路径（H8 口径不变）。
            objectMapper.writeValue(response.getOutputStream(), java.util.Map.of(
                    "jsonrpc", "2.0",
                    "id", com.fasterxml.jackson.databind.node.NullNode.getInstance(),
                    "error", java.util.Map.of(
                            "code", -32001,
                            "message", "identity rejected: " + reasonCode)));
            return;
        }
        // 不暴露受保护资源是否存在差异，统一稳定提示（OWASP Access Control 口径）
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("application/json;charset=UTF-8");
        objectMapper.writeValue(response.getOutputStream(),
                Result.fail(ResultCode.PARAM_INVALID.getCode(),
                        "身份凭据无效或缺失，拒绝访问：" + reasonCode));
    }

    /**
     * MCP 端点判定。{@value #MCP_ENDPOINT_PATH} 与
     * {@code McpServerTransportConfiguration#MCP_ENDPOINT}、Servlet 注册 urlMapping
     * 构成三处双锁（同 {@code spring.ai.mcp.server.name} 的在册纪律），
     * 一致性由 {@code AuthContextFilterRejectSplitTest} 反射断言锁定。
     */
    private static boolean targetsMcpEndpoint(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path == null) {
            return false;
        }
        return path.equals(MCP_ENDPOINT_PATH) || path.startsWith(MCP_ENDPOINT_PATH + "/");
    }

    /** 拒绝原因 → HTTP 语义码（401 未认证／403 已认证但被拒／503 依赖不可达）。 */
    private static int mcpRejectStatus(String reasonCode) {
        return switch (reasonCode) {
            case "AUTH_DISABLED" -> HttpServletResponse.SC_FORBIDDEN;
            case "AUTH_STORE_UNAVAILABLE" -> HttpServletResponse.SC_SERVICE_UNAVAILABLE;
            default -> HttpServletResponse.SC_UNAUTHORIZED;
        };
    }
}
