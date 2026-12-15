package com.moyz.adi.common.memory.longterm;

import com.moyz.adi.common.memory.vo.BatchActionMemories;
import lombok.Data;

import java.util.Map;

/**
 * Second-model result persisted on the extraction job.
 * The tmp-id map is the candidate mapping from the search that produced the actions,
 * so a retry can apply the saved actions without calling the model again.
 */
@Data
public class MemoryActionCheckpoint {

    private BatchActionMemories actions;

    private Map<String, Map<String, String>> factToTmpIdToEmbeddingId;
}
