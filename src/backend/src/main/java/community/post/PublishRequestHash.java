package community.post;

import community.common.Digests;
import tools.jackson.databind.json.JsonMapper;
import java.util.List;

/**
 * Hash the original, validated request in contract field order, independent of
 * the post's later edits or visibility.
 */
public final class PublishRequestHash {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private PublishRequestHash() {}

    public static String calculate(long boardId, String title, String body, boolean anonymous) {
        return Digests.sha256(JSON.writeValueAsString(List.of(Long.toString(boardId), title.strip(), body, anonymous)));
    }
}
