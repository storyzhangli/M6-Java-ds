package com.zl.d68.service;

import com.zl.d68.common.AiConfigurationException;
import com.zl.d68.config.AiConstants;
import com.zl.d68.config.AiProperties;
import com.zl.d68.dto.ChatReplyResponse;
import com.zl.d68.logging.TraceIdFilter;
import com.zl.d68.observability.ModelCallRecorder;
import com.zl.d68.mcp.McpToolBundle;
import com.zl.d68.service.AiChatResult;
import com.zl.d68.service.AiChatService;
import com.zl.d68.service.ChatInvocation;
import com.zl.d68.service.StreamChunk;
import com.zl.d68.service.ThinkingSettings;
import com.zl.d68.tool.callback.CatalogToolCallbackProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.deepseek.DeepSeekAssistantMessage;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * DeepSeek 真实聊天服务。
 *
 * <p>仅当 {@code app.ai.mode=deepseek} 时装配。注入 Spring AI 自动配置产出的 {@link ChatModel}
 * （1.1.8 下唯一实现为 {@code DeepSeekChatModel}），通过受支持的可移植抽象发起同步阻塞调用，
 * 而非直接操作底层 HTTP 客户端。</p>
 *
 * <p>安全约束：每次调用前先校验密钥，缺失/空白/占位密钥一律抛出
 * {@link AiConfigurationException}，<b>在发起外部请求之前快速失败</b>；本类不打印、不回显密钥。</p>
 */
@Slf4j
@Service
@ConditionalOnProperty(
        prefix = "app.ai",
        name = "mode",
        havingValue = AiConstants.MODE_DEEPSEEK
)
public class DeepSeekAiChatService implements AiChatService {

    private static final String PROVIDER = "deepseek";

    private final ChatModel chatModel;

    /**
     * Spring AI 1.1.8 流式客户端入口。同步路径继续使用 ChatModel.call()，
     * 流式路径统一使用 ChatClient.stream()。
     */
    private final ChatClient chatClient;

    private final String apiKey;

    private final String model;

    /**
     * D16 思考模式实际切换到的推理模型名，服务端配置白名单，客户端无法通过请求 DTO 指定任意模型。
     * 默认 deepseek-reasoner（Spring AI 1.1.8 内置 ChatModel 枚举支持的两个模型之一），
     * 可由应用级配置 app.ai.thinking.reasoner-model 或 AI_REASONER_MODEL 覆盖。
     */
    private final String reasonerModel;

    /**
     *  模型面工具挂载集（可选装配，未开即 null）。
     *
     * <p>只在 {@code app.tool.enabled=true ∧ app.tool.model-facing=true} 时由
     * {@code ToolCallbackConfiguration} 产出并被注入。用<b>可选 setter</b> 而非改构造器：
     * 构造器签名 {@code (ChatModel, AiProperties)} 是前代在册形态（且被
     * 本字段不参与构造期不变量，缺省 null 即"零工具"，与 D53 终态逐字段等价。</p>
     */
    private volatile CatalogToolCallbackProvider modelFacingToolCallbacks;

    /** 注入挂载集（{@code required = false}：开关未开时 Bean 不存在，容器仍须能起）。 */
    @Autowired(required = false)
    public void setModelFacingToolCallbacks(CatalogToolCallbackProvider provider) {
        this.modelFacingToolCallbacks = provider;
    }

    /** 诊断面：当前是否已挂载模型侧工具（文档与 T-L 断言用）。 */
    public boolean isModelFacingMounted() {
        return modelFacingToolCallbacks != null;
    }

    /**
     * R01｜MCP 设备工具束（第二可选注入口，裁决三合规形态）。
     *
     * <p>{@code spring.ai.mcp.client.enabled=true} 时由 {@code McpClientBridgeConfiguration}
     * 产出并以<b>可选 setter</b> 注入（与 modelFacing 同纪律：未开即 null，零差异）。
     * 注入的是 bundle（非 ToolCallback/Provider bean——守卫 L236/L246 不受影响），
     * 消费点唯一在 {@link #buildModelOptions(String)} 的数组并入。</p>
     */
    private volatile McpToolBundle mcpDeviceTools;

    /** 注入 MCP 设备工具束（{@code required = false}：client 关断时 Bean 不存在，容器仍须能起）。 */
    @Autowired(required = false)
    public void setMcpDeviceTools(McpToolBundle bundle) {
        this.mcpDeviceTools = bundle;
    }

    /** 诊断面：MCP 设备面是否已挂载（T-* 断言用）。 */
    public boolean isMcpDeviceMounted() {
        return mcpDeviceTools != null && !mcpDeviceTools.callbacks().isEmpty();
    }

    public DeepSeekAiChatService(
            ChatModel chatModel,
            AiProperties aiProperties) {
        this.chatModel = chatModel;
        this.chatClient = ChatClient.builder(chatModel).build();
        this.apiKey = aiProperties.getApiKey();
        this.model = aiProperties.getModel();
        this.reasonerModel = aiProperties.getThinking().getReasonerModel();
    }

    @Override
    public ChatReplyResponse chat(String message) {
        // 调用前置校验：占位/空白密钥绝不允许触发真实外部请求
        validateCredential();

        ModelCallRecorder.Call modelCall = ModelCallRecorder.start(
                PROVIDER, this.model, ModelCallRecorder.CallMode.SYNC);
        Prompt prompt = new Prompt(new UserMessage(message));
        log.info("开始同步调用 DeepSeek，model={}", this.model);
        try {
            ChatResponse response = this.chatModel.call(prompt);
            modelCall.observe(response);
            String content = response.getResult().getOutput().getText();
            log.info("同步调用完成，model={}，answerLength={}",
                    this.model, content == null ? 0 : content.length());
            modelCall.success();
            return new ChatReplyResponse(
                    AiConstants.MODE_DEEPSEEK,
                    this.model,
                    Boolean.FALSE,
                    content
            );
        } catch (RuntimeException ex) {
            modelCall.failure(ex);
            throw ex;
        }
    }

    @Override
    public Flux<String> streamChat(String message) {
        // 与同步调用相同的前置校验：占位/空白密钥绝不允许触发真实外部请求
        validateCredential();

        log.info("开始流式调用 DeepSeek，model={}", this.model);

        // ChatClient.stream().content() 返回 Flux<String>，直到 Web 层订阅时才执行。
        // 不假设每块对应一个 token/单词/整句，异常原样传播并由 SSE 层转换成 error 事件。
        return observedStringStream(this.model, () -> this.chatClient.prompt()
                .user(message)
                .stream()
                .chatResponse())
                .doOnComplete(() -> log.info("流式调用正常结束，model={}", this.model))
                .doOnError(ex -> log.error("流式调用异常，异常类型: {}", ex.getClass().getSimpleName()));
    }

    /**
     * 角色链路同步调用：系统角色提示词 → 历史消息 → 当前用户消息，按消息角色独立组装，
     * 用户输入只进入 UserMessage，无法覆盖 SystemMessage 中的角色规则。
     */
    @Override
    public ChatReplyResponse chat(ChatInvocation invocation) {
        validateCredential();

        ModelCallRecorder.Call modelCall = ModelCallRecorder.start(
                PROVIDER, this.model, ModelCallRecorder.CallMode.SYNC);
        Prompt prompt = new Prompt(buildMessages(invocation));
        log.info("角色对话同步调用，model={}，历史消息数={}", this.model, invocation.history().size());
        try {
            ChatResponse response = this.chatModel.call(prompt);
            modelCall.observe(response);
            String content = response.getResult().getOutput().getText();
            modelCall.success();
            return new ChatReplyResponse(AiConstants.MODE_DEEPSEEK, this.model, Boolean.FALSE, content);
        } catch (RuntimeException ex) {
            modelCall.failure(ex);
            throw ex;
        }
    }

    /**
     * 角色链路流式调用，消息组装顺序与同步链路保持一致。
     */
    @Override
    public Flux<String> streamChat(ChatInvocation invocation) {
        validateCredential();

        log.info("角色对话流式调用，model={}，历史消息数={}", this.model, invocation.history().size());

        return observedStringStream(this.model, () -> this.chatClient.prompt()
                .messages(buildMessages(invocation))
                .stream()
                .chatResponse())
                .doOnComplete(() -> log.info("角色对话流式调用正常结束，model={}", this.model))
                .doOnError(ex -> log.error("角色对话流式调用异常，异常类型: {}", ex.getClass().getSimpleName()));
    }

    // ------------------------------------------------------------------
    // D16 思考模式（Thinking Mode）：通过按请求覆盖模型为 deepseek-reasoner 开启，
    // 复用同一 ChatModel 调用链，不新增第二套 HTTP 客户端。
    // ------------------------------------------------------------------

    /**
     * D16 带思考设置的同步调用。
     *
     * <p>Spring AI 1.1.8 不支持 thinking/reasoning_effort 请求参数（已核验 jar），思考开关只能通过
     * 选择 deepseek-reasoner 模型实现；响应中的 reasoning_content 由
     * {@link DeepSeekAssistantMessage#getReasoningContent()} 单独取出，绝不与 content 拼接。</p>
     */
    @Override
    public AiChatResult chat(ChatInvocation invocation, ThinkingSettings settings) {
        validateCredential();
        String effectiveModel = effectiveModel(settings);
        ModelCallRecorder.Call modelCall = ModelCallRecorder.start(
                PROVIDER, effectiveModel, ModelCallRecorder.CallMode.SYNC);
        Prompt prompt = new Prompt(buildMessages(invocation), buildModelOptions(effectiveModel));
        log.info("D16 角色对话同步调用，thinkingEnabled={}，model={}，历史消息数={}",
                settings.enabled(), effectiveModel, invocation.history().size());

        try {
            ChatResponse response = this.chatModel.call(prompt);
            modelCall.observe(response);
            AssistantMessage output = response.getResult().getOutput();
            String content = output.getText();
            String reasoning = extractReasoning(output);
            // 推理全文不入日志，仅记录长度，避免内部思维链泄漏到业务审计日志
            log.info("D16 同步调用完成，model={}，answerLength={}，reasoningLength={}",
                    effectiveModel, content == null ? 0 : content.length(),
                    reasoning == null ? 0 : reasoning.length());
            modelCall.success();
            return new AiChatResult(AiConstants.MODE_DEEPSEEK, effectiveModel, false,
                    settings.enabled(), content, reasoning);
        } catch (RuntimeException ex) {
            modelCall.failure(ex);
            throw ex;
        }
    }

    @Override
    public AiChatResult chat(String message, ThinkingSettings settings) {
        validateCredential();
        String effectiveModel = effectiveModel(settings);
        ModelCallRecorder.Call modelCall = ModelCallRecorder.start(
                PROVIDER, effectiveModel, ModelCallRecorder.CallMode.SYNC);
        Prompt prompt = new Prompt(List.of(new UserMessage(message)), buildModelOptions(effectiveModel));
        log.info("D16 同步调用，thinkingEnabled={}，model={}", settings.enabled(), effectiveModel);

        try {
            ChatResponse response = this.chatModel.call(prompt);
            modelCall.observe(response);
            AssistantMessage output = response.getResult().getOutput();
            String reasoning = extractReasoning(output);
            modelCall.success();
            return new AiChatResult(AiConstants.MODE_DEEPSEEK, effectiveModel, false,
                    settings.enabled(), output.getText(), reasoning);
        } catch (RuntimeException ex) {
            modelCall.failure(ex);
            throw ex;
        }
    }

    /**
     * D16 带思考设置的流式调用。每个 ChatResponse 分片可能携带推理增量、答案增量或二者之一，
     * 这里拆成独立的类型化分片并保持到达顺序；使用 concatMap 保证分片顺序不被并发打乱。
     */
    @Override
    public Flux<StreamChunk> streamChat(ChatInvocation invocation,
                                        ThinkingSettings settings) {
        validateCredential();
        String effectiveModel = effectiveModel(settings);
        log.info("D16 角色对话流式调用，thinkingEnabled={}，model={}，历史消息数={}",
                settings.enabled(), effectiveModel, invocation.history().size());
        return observedTypedStream(effectiveModel, () -> this.chatClient.prompt()
                .messages(buildMessages(invocation))
                .options(buildModelOptions(effectiveModel))
                .stream()
                .chatResponse())
                .doOnComplete(() -> log.info("D16 角色对话流式调用正常结束，model={}", effectiveModel))
                .doOnError(ex -> log.error("D16 角色对话流式调用异常，异常类型: {}",
                        ex.getClass().getSimpleName()));
    }

    @Override
    public Flux<StreamChunk> streamChat(String message, ThinkingSettings settings) {
        validateCredential();
        String effectiveModel = effectiveModel(settings);
        log.info("D16 流式调用，thinkingEnabled={}，model={}", settings.enabled(), effectiveModel);
        return observedTypedStream(effectiveModel, () -> this.chatClient.prompt()
                .user(message)
                .options(buildModelOptions(effectiveModel))
                .stream()
                .chatResponse())
                .doOnComplete(() -> log.info("D16 流式调用正常结束，model={}", effectiveModel))
                .doOnError(ex -> log.error("D16 流式调用异常，异常类型: {}",
                        ex.getClass().getSimpleName()));
    }

    private Flux<StreamChunk> observedTypedStream(
            String effectiveModel, Supplier<Flux<ChatResponse>> responseSupplier) {
        String traceId = TraceIdFilter.currentTraceId();
        return observedResponses(traceId, effectiveModel, responseSupplier)
                .concatMap(this::toTypedChunks);
    }

    private Flux<String> observedStringStream(
            String effectiveModel, Supplier<Flux<ChatResponse>> responseSupplier) {
        String traceId = TraceIdFilter.currentTraceId();
        return observedResponses(traceId, effectiveModel, responseSupplier)
                .map(this::extractContent)
                .filter(StringUtils::hasText);
    }

    private Flux<ChatResponse> observedResponses(
            String traceId,
            String effectiveModel,
            Supplier<Flux<ChatResponse>> responseSupplier) {
        return Flux.defer(() -> {
            ModelCallRecorder.Call modelCall = ModelCallRecorder.start(
                    traceId, PROVIDER, effectiveModel, ModelCallRecorder.CallMode.STREAM);
            Flux<ChatResponse> responses;
            try {
                responses = responseSupplier.get();
                if (responses == null) {
                    throw new IllegalStateException("ChatClient returned null stream");
                }
            } catch (RuntimeException ex) {
                modelCall.failure(ex);
                return Flux.error(ex);
            }
            return responses
                    .doOnNext(response -> {
                        modelCall.observe(response);
                        if (hasOutput(response)) {
                            modelCall.markFirstChunk();
                        }
                    })
                    .doOnComplete(modelCall::success)
                    .doOnError(modelCall::failure)
                    .doFinally(modelCall::finishForSignal);
        });
    }

    private boolean hasOutput(ChatResponse response) {
        if (response == null || response.getResult() == null
                || response.getResult().getOutput() == null) {
            return false;
        }
        AssistantMessage output = response.getResult().getOutput();
        return StringUtils.hasText(output.getText())
                || StringUtils.hasText(extractReasoning(output));
    }

    private String extractContent(ChatResponse response) {
        if (response == null || response.getResult() == null
                || response.getResult().getOutput() == null) {
            return null;
        }
        return response.getResult().getOutput().getText();
    }

    /**
     * 把模型原生 ChatResponse 流拆成推理/答案两类分片；空块与空白文本均过滤。
     */
    private Flux<StreamChunk> toTypedChunks(ChatResponse chunk) {
        List<StreamChunk> pieces = new ArrayList<>(2);
        if (chunk == null || chunk.getResult() == null
                || chunk.getResult().getOutput() == null) {
            return Flux.empty();
        }
        AssistantMessage output = chunk.getResult().getOutput();
        String reasoning = extractReasoning(output);
        if (StringUtils.hasText(reasoning)) {
            pieces.add(new StreamChunk.ReasoningChunk(reasoning));
        }
        if (StringUtils.hasText(output.getText())) {
            pieces.add(new StreamChunk.ContentChunk(output.getText()));
        }
        return Flux.fromIterable(pieces);
    }

    /**
     * 按请求构造模型覆盖选项；1.1.8 仅支持模型级开关，不存在 effort 字段，故此处只设置 model。
     *
     * <p><b> 本方法是 桥接层的唯一注入点</b>（§4 裁决七：制定轮"挂
     * {@code ChatClient:77}"的形态被行级实测推翻——演示链走
     * {@code chat(ChatInvocation, ThinkingSettings)} 的 {@code chatModel.call(prompt)}，
     * 根本不经 ChatClient）。它是 {@code :187/:216/:246/:261} 四个带 options 出口的
     * 唯一产地，改这一处即覆盖四点，<b>无需</b>动 ChatClient 构造（未授权面）。</p>
     *
     * <p><b>零差异承诺（§15-1 硬判据）</b>：挂载集未注入（双闸任一为 false）时
     * <b>逐字返回原表达式结果</b>——不调 {@code beginChain()}、不建工具列表，
     * 返回对象的 {@code getToolCallbacks()}/{@code getToolNames()} 恒空。</p>
     *
     * <p><b>刻意只注入 {@code toolCallbacks}，不注入 {@code toolNames}</b>：
     * 字符串式挂载会经自动装配的 {@code SpringBeanToolCallbackResolver} 回落到
     * bean 扫描，正中 F06/F07 重名 {@code @Tool} 抢注（I10/§13 死路 18）。</p>
     *
     * <p><b>有意不覆盖的三个出口</b>：{@code chat(String)}、{@code chat(ChatInvocation)}、
     * {@code streamChat(String)} 的 {@code Prompt} 不带 options，保持零工具是<b>受意的
     * 设计边界</b>（它们服务 D44–D52 既有对话业务，注入即扩面），并由 T-L 负向断言钉死。</p>
     *
     * <p><b>口径修订（DEC-10 乙，取代"两源原样并入"的旧承诺）</b>：双源并存时先按合并序
     * 去重（同名保留原生件）再投模型，并出 {@code d68_model_facing_duplicate_dropped} 留痕；
     * 单源与"两源无重名"两种情形的产出与改造前逐字一致。旧句"合并序＝catalog 在前、MCP 设备束
     * 在后"仍然成立，仅追加"重名不再双投"一条。</p>
     */
    private DeepSeekChatOptions buildModelOptions(String effectiveModel) {
        CatalogToolCallbackProvider provider = this.modelFacingToolCallbacks;
        McpToolBundle bundle = this.mcpDeviceTools;
        if (provider == null && bundle == null) {
            return DeepSeekChatOptions.builder().model(effectiveModel).build();
        }
        // R01（裁决三/裁决五甲）：合并序=catalog 在前、MCP 设备束在后；
        // 零差异承诺＝bundle 未注入（client.enabled=false）时逐字回落原表达式语义。
        List<ToolCallback> merged = new ArrayList<>();
        if (provider != null) {
            // 链轴起点：一次模型请求 = 一条 chainId，本请求内工具回调各跳归入该链。
            provider.beginChain();
            merged.addAll(List.of(provider.getToolCallbacks()));
        }
        if (bundle != null) {
            merged.addAll(bundle.callbacks());
        }
        // DEC-10 乙｜同名双投去重：只投一份，丢弃后到者（合并序＝catalog 在前、MCP 在后，
        // 故保留的是原生件）。理由：D62 实测两源并存时 merged=8 而唯一名=7（get_device_status
        // 两份，DEF-D62-06），上游 DeepSeek 对重复 function name 的行为属未证事实——阶段验收基线
        // 不接受"把未证事实交给上游"。零差异承诺仍成立：单源（bundle==null）时本段整体跳过，
        // merged 与改造前逐元素同值同序。
        if (provider != null && bundle != null) {
            merged = dedupeByName(merged);
        }
        if (merged.isEmpty()) {
            return DeepSeekChatOptions.builder().model(effectiveModel).build();
        }
        return DeepSeekChatOptions.builder()
                .model(effectiveModel)
                .toolCallbacks(merged)
                .build();
    }

    /**
     * 按工具名去重（保序，首次出现者胜出），并给出去留计数与被弃名（机器可读，供 boot 臂取证）。
     *
     * <p>{@code getToolDefinition()} 取名失败或为空的件一律保留，不参与去重——去重闸的用途是
     * 消除"两份同名 function"，而不是顺手删掉读不出名字的件（那会把可观测的畸形变成不可见的丢失）。</p>
     */
    private List<ToolCallback> dedupeByName(List<ToolCallback> in) {
        Set<String> seen = new LinkedHashSet<>();
        List<ToolCallback> out = new ArrayList<>(in.size());
        List<String> dropped = new ArrayList<>();
        for (ToolCallback cb : in) {
            String name = null;
            try {
                name = cb.getToolDefinition() == null ? null : cb.getToolDefinition().name();
            } catch (RuntimeException ex) {
                log.warn("模型面工具名读取失败，按保留处理：type={} cause={}",
                        cb.getClass().getName(), ex.getClass().getSimpleName());
            }
            if (name == null || name.isEmpty()) {
                out.add(cb);
                continue;
            }
            if (seen.add(name)) {
                out.add(cb);
            } else {
                dropped.add(name);
            }
        }
        if (!dropped.isEmpty()) {
            log.info("d68_model_facing_duplicate_dropped before={} after={} dropped={}",
                    in.size(), out.size(), String.join(",", dropped));
        }
        return out;
    }

    private String effectiveModel(ThinkingSettings settings) {
        return settings.enabled() ? this.reasonerModel : this.model;
    }

    /**
     * 仅当输出是 DeepSeek 专属消息类型时才能取到 reasoning_content；普通 AssistantMessage 返回 null。
     */
    private String extractReasoning(AssistantMessage output) {
        if (output instanceof DeepSeekAssistantMessage deepSeekOutput) {
            return deepSeekOutput.getReasoningContent();
        }
        return null;
    }

    /**
     * 按“系统提示词 + 多轮历史 + 当前用户消息”的顺序组装模型消息列表。
     */
    private List<Message> buildMessages(ChatInvocation invocation) {
        List<Message> messages = new ArrayList<>();
        if (StringUtils.hasText(invocation.systemPrompt())) {
            messages.add(new SystemMessage(invocation.systemPrompt()));
        }
        for (ChatInvocation.Turn turn : invocation.history()) {
            if ("assistant".equals(turn.role())) {
                messages.add(new AssistantMessage(turn.content()));
            } else {
                messages.add(new UserMessage(turn.content()));
            }
        }
        messages.add(new UserMessage(invocation.userMessage()));
        return messages;
    }

    private void validateCredential() {
        if (!StringUtils.hasText(this.apiKey)) {
            throw new AiConfigurationException(
                    "deepseek 真实模式未配置有效密钥：AI_API_KEY 缺失或为空白，已阻止发起外部请求");
        }
    }
}
