package com.zl.d71.workflow.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d71.knowledge.KnowledgeChunk;
import com.zl.d71.knowledge.KnowledgeCorpus;
import com.zl.d71.knowledge.KnowledgeProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 评测用证据语料视图（D71 DEC-07 甲：<b>零第二权威</b>，直接复用既有 {@link KnowledgeCorpus}）。
 *
 * <p><b>为什么不在本包再写一个 JSON 解析器</b>：语料文件 {@code knowledge/equipment-fault-corpus.json}
 * 的解析形制（顶层文档数组→扁平化片段、字段名、{@code page} 可为空）在 {@link KnowledgeCorpus#load()}
 * 里已经有一份。评测侧若另写一份，一旦前者的字段口径调整，评测集就会"用旧口径评新数据"——
 * 这类漂移在首轮结果里表现为整批证据断言翻面，而根因藏在解析器，极难定位。</p>
 *
 * <p><b>为什么可以脱离 Spring 构造</b>：{@link KnowledgeCorpus#load()} 的注释已明确
 * "public 可见性同时允许纯单元测试在不启动 Spring 容器的情况下手动触发"。本件即用该入口，
 * 配 {@link KnowledgeProperties} 的在册默认路径（缺省即 {@code knowledge/equipment-fault-corpus.json}），
 * 不读任何配置键、不起容器、不连库。</p>
 *
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
public final class EvalCorpus {

    /** 扁平化后的片段视图（只留证据断言真正要用的轴，禁把 12 轴整条搬进评测域）。 */
    public record Entry(String documentId, String chunkId, String title, String section,
                        Integer page, String excerpt) {

        public Entry {
            Objects.requireNonNull(documentId, "documentId");
            Objects.requireNonNull(chunkId, "chunkId");
            title = title == null ? "" : title;
            section = section == null ? "" : section;
            excerpt = excerpt == null ? "" : excerpt;
        }

        /** 匹配用文本（标题＋章节＋摘录；顺序固定，保证同一输入永远同一判定）。 */
        public String haystack() {
            return title + " " + section + " " + excerpt;
        }
    }

    private final List<Entry> entries;
    private final Set<String> documentIds;

    private EvalCorpus(List<Entry> entries) {
        this.entries = List.copyOf(entries);
        Set<String> docs = new LinkedHashSet<>();
        for (Entry e : this.entries) {
            docs.add(e.documentId());
        }
        this.documentIds = Collections.unmodifiableSet(docs);
    }

    /**
     * 从 classpath 在册路径装载语料（唯一装载入口）。
     *
     * <p>装载即校验"非空"：语料为空时所有 {@code requireHit=true} 的证据断言都会翻成
     * "确无命中"，评测集会静默变成一份只测路由的集，这比直接抛错更危险。</p>
     */
    public static EvalCorpus fromClasspath() {
        KnowledgeProperties properties = new KnowledgeProperties();
        KnowledgeCorpus corpus = new KnowledgeCorpus(new ObjectMapper(), properties);
        corpus.load();
        List<KnowledgeChunk> chunks = corpus.allChunks();
        if (chunks == null || chunks.isEmpty()) {
            throw new IllegalStateException("WF_EVAL_CORPUS_EMPTY: 语料装载为空，路径="
                    + properties.getCorpusLocation());
        }
        List<Entry> entries = new ArrayList<>(chunks.size());
        for (KnowledgeChunk chunk : chunks) {
            entries.add(new Entry(chunk.documentId(), chunk.chunkId(), chunk.title(),
                    chunk.section(), chunk.page(), chunk.excerpt()));
        }
        return new EvalCorpus(entries);
    }

    /** 测试侧自造语料的显式入口（仅用于负向断言形制，不参与首轮结果统计）。 */
    public static EvalCorpus of(List<Entry> entries) {
        Objects.requireNonNull(entries, "entries");
        return new EvalCorpus(entries);
    }

    public List<Entry> chunks() {
        return entries;
    }

    public Set<String> documentIds() {
        return documentIds;
    }

    public int chunkCount() {
        return entries.size();
    }

    public int documentCount() {
        return documentIds.size();
    }

    public boolean containsDocument(String documentId) {
        return documentIds.contains(documentId);
    }

    public boolean containsChunk(String chunkId) {
        for (Entry e : entries) {
            if (e.chunkId().equals(chunkId)) {
                return true;
            }
        }
        return false;
    }
}
