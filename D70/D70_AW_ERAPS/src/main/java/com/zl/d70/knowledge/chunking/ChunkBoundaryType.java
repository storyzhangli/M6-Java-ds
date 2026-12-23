package com.zl.d70.knowledge.chunking;

/**
 * End boundary selected for a chunk.
 */
public enum ChunkBoundaryType {
    PARAGRAPH,
    SENTENCE,
    WHITESPACE,
    HARD_LIMIT,
    DOCUMENT_END
}
