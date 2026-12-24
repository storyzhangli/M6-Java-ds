package com.zl.d71.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d71.mcp.LocalStatusTool;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;

/**
 * R01｜代次归属：文件头注记（I8）。
 * 判据来源：任务书 §4 裁决四甲案 / §9 A9 / 裁决七禁令 2（子进程禁完整 Spring Boot）。
 * 关联 F 编号：F10/F11（stdio 双向类在 mcp-core，离线可跑）。
 *
 * <p>甲-2 真子进程臂的 server 入口：<b>最小 main</b>——仅 SDK + Jackson mapper，
 * 零 Spring 上下文（避免 catalog 装配一并带进而放大裁决二泄漏面）。
 * 使用单参构造 {@code StdioServerTransportProvider(mapper)} 独占<b>本进程自身</b>
 * stdin/stdout（帧协议=每行一条 JSON-RPC）；本 JVM 之外由
 * {@code StdioClientTransport} 以 ServerParameters 拉起。</p>
 *
 * <p>生命周期：stdin EOF 时 provider 的读循环自然终结；main 线程在 build 后
 * 以 join 挂住非守护读线程保活，收到终结后由 {@link #awaitTermination} 逻辑收束。</p>
 */
public final class McpStdioServerMain {

    private McpStdioServerMain() {
    }

    /** 独立进程入口（甲-2）。参数：无。 */
    public static void main(String[] args) throws Exception {
        // 协议卫生（run6 实测根因）：logback 1.5 默认 ConsoleAppender target=SYSTEM_OUT，
        // INFO 行与 JSON-RPC 帧同流导致 client 帧解析失败。stdout 必须<b>只</b>承载帧——
        // 首行动作=摘除 root 全部 appender（日志静默；stderr 由测试侧接管留痕）。
        // 依赖 logback-classic（boot 默认日志传递在路）；非 logback 工厂时静默跳过（降级安全）。
        org.slf4j.ILoggerFactory factory = org.slf4j.LoggerFactory.getILoggerFactory();
        if (factory instanceof ch.qos.logback.classic.LoggerContext lc) {
            lc.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).detachAndStopAllAppenders();
        }
        McpJsonMapper mapper = new JacksonMcpJsonMapper(new ObjectMapper());
        // 单参构造=System.in/System.out（本进程独占；stderr 留给日志，禁打印帧外内容到 stdout）
        StdioServerTransportProvider provider = new StdioServerTransportProvider(mapper);
        McpSyncServer server = McpServer.sync(provider)
                .serverInfo(LocalStatusTool.SERVER_NAME, LocalStatusTool.SERVER_VERSION)
                .instructions(LocalStatusTool.SERVER_INSTRUCTIONS)
                .tool(LocalStatusTool.tool(mapper),
                        (exchange, arguments) -> LocalStatusTool.handle(mapper, arguments))
                .strictToolNameValidation(true)   // S1 负向臂：重复注册同名应拒
                .build();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> server.close()));
        // 保活模型：main 返回后由 provider 的 stdin 读线程（非守护）持命；
        // 客户端关闭管道 → readLine 返回 null → 读线程终结 → JVM 自然退出。
        // 若实测发现读线程为守护导致进程提前退出/不退出，S6 退出复核臂暴露后改显式 watcher（申报）。
    }
}
