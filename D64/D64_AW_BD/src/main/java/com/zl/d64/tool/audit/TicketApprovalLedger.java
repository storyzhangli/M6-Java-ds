package com.zl.d64.tool.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d64.tool.audit.TicketApprovalLedgerEntry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * 审批审计 JSONL 台账（同构 {@code ToolCallLedger}，F20 范式：Path file + synchronized
 * write + toOrderedMap；行分隔符随 {@code System.lineSeparator()}，测试生成件随 CRLF，
 * 任务书 §12「禁为凑口径改写原始证据」）。
 *
 * <p>与工具台账<b>物理分文件</b>（H2-5：不动 {@code tool-ledger.jsonl} 列面），缺省落点
 * {@code app.tool.ledger-path} 同目录族的 {@code approval-ledger.jsonl}（装配点注入 Path）。
 * 写失败返回 false——调用侧（TicketApprovalService）必须把它当<b>审批失败</b>处理并回滚
 * 事务（§6.3 第 9 行 AUDIT_UNAVAILABLE fail-closed，禁静默放行）。</p>
 */
public final class TicketApprovalLedger {

    private final Path file;
    private final ObjectMapper mapper = new ObjectMapper();

    public TicketApprovalLedger(Path file) {
        this.file = file;
    }

    /** 追加一行；写失败返回 false（调用侧登记并 fail-closed，不吞不抛主链）。 */
    public synchronized boolean write(TicketApprovalLedgerEntry entry) {
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            String line = mapper.writeValueAsString(entry.toOrderedMap()) + System.lineSeparator();
            Files.writeString(file, line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public Path file() {
        return file;
    }
}
