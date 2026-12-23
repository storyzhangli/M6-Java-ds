package com.zl.d70.tool.adapter;

import com.zl.d70.access.AuthContext;
import com.zl.d70.access.AuthContextHolder;
import com.zl.d70.common.ResultCode;
import com.zl.d70.equipment.EquipmentFacts;
import com.zl.d70.equipment.EquipmentInformationExtractor;
import com.zl.d70.knowledge.retrieval.RetrievalException;
import com.zl.d70.tool.ToolCallContext;
import com.zl.d70.tool.port.DataUnavailableException;
import com.zl.d70.tool.port.EquipmentQueryPort;
import com.zl.d70.tool.port.SessionEquipmentFactReader;
import com.zl.d70.tool.port.model.EquipmentFactSource;
import com.zl.d70.tool.port.model.EquipmentQueryArgs;
import com.zl.d70.tool.port.model.EquipmentStatusView;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

/**
 * 会话派生设备适配器（D-02 靶心修复：替换 {@code .empty()} 空心装配）。
 *
 * <p>数据流（§7.2）：ctx.actorUserId → {@link SessionEquipmentFactReader} 只读回
 * 历史用户消息 → 复用 {@link EquipmentInformationExtractor} 六正则重算事实 →
 * deviceId/deviceModel 精确匹配 → EquipmentStatusView 九字段（禁补造 H4/F07）。</p>
 *
 * <p>权限纪律（H5）：本类零权限码。IllegalArgumentException（requireOwnedSession
 * 的"不存在或无权"同型异常）桥接为既有 RetrievalException(AUTH_FORBIDDEN)，
 * 由 ToolInvokeService 现有映射统一给出 TOOL_DENIED_SCOPE——判定与映射的权威
 * 仍只在 G3；本类不引入第二套拒绝语义。</p>
 */
public class SessionDerivedEquipmentAdapter implements EquipmentQueryPort {

    private final SessionEquipmentFactReader factReader;
    private final EquipmentInformationExtractor extractor;

    public SessionDerivedEquipmentAdapter(SessionEquipmentFactReader factReader,
                                          EquipmentInformationExtractor extractor) {
        this.factReader = factReader;
        this.extractor = extractor;
    }

    @Override
    public List<EquipmentStatusView> lookupEquipmentStatus(EquipmentQueryArgs args) {
        return lookupEquipmentStatus(args, currentContext()); // D45 兼容面：ThreadLocal 现取
    }

    @Override
    public List<EquipmentStatusView> lookupEquipmentStatus(EquipmentQueryArgs args, ToolCallContext ctx) {
        if (ctx == null || ctx.actorUserId() == null || ctx.actorUserId().isBlank()) {
            throw new RetrievalException(ResultCode.PARAM_INVALID, "缺少调用身份上下文", "AUTH_CONTEXT_MISSING");
        }
        List<String> messages;
        try {
            // sessionId 恒 null=owner 聚合读（D-10：ToolCallContext 实测 7 组件无 sessionId，
            // 扩组件必然连坐非白名单内的 service.buildContext；显式会话轴由 reader 形参预留，
            //  ChatClient toolContext 供给接入点，零结构变更）。
            EquipmentFactSource source = factReader.readFacts(ctx.actorUserId(), null);
            messages = source.userMessages();
        } catch (DataUnavailableException e) {
            throw e; // KP4：历史层不可达 ≠ EMPTY，走 UNSUPPORTED 通道
        } catch (IllegalArgumentException e) {
            throw new RetrievalException(ResultCode.PARAM_INVALID, "无权访问该资源", "AUTH_FORBIDDEN");
        } catch (IOException e) {
            throw new IllegalStateException("会话事实读取 IO 失败", e); // service→UPSTREAM_ERROR
        }
        if (messages.isEmpty()) {
            return List.of(); // 合法空：会话内无用户消息=无事实（EMPTY 诚实口径）
        }
        EquipmentFacts facts = extractor.extract(messages);
        if (!facts.hasDeviceIdentity()) {
            return List.of();
        }
        boolean deviceIdMatch = args.deviceId() != null
                && args.deviceId().equals(facts.deviceIdentifier());
        boolean modelMatch = args.deviceModel() != null
                && args.deviceModel().equals(facts.deviceModel());
        if (!deviceIdMatch && !modelMatch) {
            return List.of();
        }
        if (args.faultCode() != null && !args.faultCode().equals(facts.faultCode())) {
            return List.of();
        }
        return List.of(new EquipmentStatusView(
                facts.deviceIdentifier(), facts.deviceModel(), facts.deviceType(),
                facts.faultCode(), facts.currentState(), facts.onset(), facts.frequency(),
                facts.highRiskMentioned(),
                facts.observedSymptoms() == null ? List.of() : List.copyOf(facts.observedSymptoms())));
    }

    /** 兼容面上下文：仅取 ThreadLocal 身份（scopeSnapshot=null 不参与本类任何判定）。 */
    static ToolCallContext currentContext() {
        AuthContext auth = AuthContextHolder.get();
        if (auth == null) {
            return null;
        }
        return new ToolCallContext("NA", auth.userId(), auth.tenantId(),
                auth.isAdmin() ? "ADMIN" : "USER", null, "NA", Instant.now());
    }

    @Tool(name = "get_device_status",
            description = "查询设备当前运行状态。仅回显服务端会话历史用户消息重算出的设备事实（型号/标识/故障码/观测症状），来源为会话重算（SESSION_DERIVED），本阶段无设备台账主数据源。何时用：用户询问某台设备现状且会话内已出现该设备标识。何时不该用：需要历史趋势、跨租户设备、或工单/备件信息时。")
    public List<EquipmentStatusView> lookupEquipmentStatusTool(
            @ToolParam(required = false, description = "设备唯一标识（精确单设备）。只允许字母数字与 . _ : - 安全字符集，最长 128。") String deviceId,
            @ToolParam(required = false, description = "设备型号（与 deviceId 二选一）。允许字母数字、空格、点、下划线、连字符，最长 64。") String deviceModel,
            @ToolParam(required = false, description = "可选故障码过滤。大写字母数字与 . _ -，最长 32。") String faultCode) {
        return lookupEquipmentStatus(new EquipmentQueryArgs(deviceId, deviceModel, faultCode));
    }
}
