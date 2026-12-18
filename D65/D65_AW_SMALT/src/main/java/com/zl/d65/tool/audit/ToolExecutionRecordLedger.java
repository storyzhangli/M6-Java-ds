package com.zl.d65.tool.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d65.tool.audit.ToolCallLedger;
import com.zl.d65.tool.audit.ToolExecutionRecord;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * 工具执行记录账（ §4 裁决三）——与 21 列权威台账<b>不同文件</b>的 JSONL 观测账。
 *
 * <p>实现手法逐字对齐同包 {@link ToolCallLedger} 与 D52 {@code TicketApprovalLedger}
 * 的"另立分文件"先例：{@code Path file + synchronized write + toOrderedMap + ObjectMapper}；
 * <b>写失败返回 false、不抛、不阻断主链</b>（审计面失败禁把一次成功的只读调用变成失败调用，
 * 与 D51 的 {@code tool_audit_write_failed} 同纪律）。</p>
 *
 * <p>行分隔符随 {@link System#lineSeparator()}：测试生成件即随 Windows CRLF，
 * 这是原始证据的真实形态（任务书 §12 明令禁为凑口径改写生成件行尾）。</p>
 *
 * <p>（由 {@code ToolProperties#getExecRecordPath()} 提供，测试可用
 * {@code @DynamicPropertySource}/独立实例改到临时目录，禁污染在册台账目录）。</p>
 */
public final class ToolExecutionRecordLedger {

    private final Path file;
    private final ObjectMapper mapper = new ObjectMapper();

    public ToolExecutionRecordLedger(Path file) {
        this.file = file;
    }

    /** 追加一行；写失败返回 false（调用侧记 ERROR 日志，不吞成"没发生"）。 */
    public synchronized boolean write(ToolExecutionRecord record) {
        if (record == null) {
            return false;
        }
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            String line = mapper.writeValueAsString(record.toOrderedMap()) + System.lineSeparator();
            Files.writeString(file, line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            return true;
        } catch (IOException | RuntimeException e) {
            return false; // 调用侧登记，禁静默
        }
    }

    public Path file() {
        return file;
    }
}
