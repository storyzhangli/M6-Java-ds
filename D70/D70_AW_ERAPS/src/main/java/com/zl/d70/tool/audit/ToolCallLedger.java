package com.zl.d70.tool.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d70.tool.audit.ToolCallLedgerEntry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 工具调用 JSONL 台账（同构 {@code rerank.RerankCallLedger}，F13：
 * Path file + synchronized write + toOrderedMap + sha256Hex；不新增日志框架，不写库 D7）。
 */
public final class ToolCallLedger {

    private final Path file;
    private final ObjectMapper mapper = new ObjectMapper();

    public ToolCallLedger(Path file) {
        this.file = file;
    }

    /** 追加一行；写失败返回 false（调用侧登记，不吞不抛主链）。 */
    public synchronized boolean write(ToolCallLedgerEntry entry) {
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

    /** sha256 摘要（argsSha256/targetRef 脱敏共用，UTF-8）。 */
    public static String sha256Hex(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public Path file() {
        return file;
    }
}
