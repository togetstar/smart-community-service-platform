package community.post;

import community.common.Inputs.Page;
import java.time.Instant;
import java.util.Map;

public final class ForumModels {
    private ForumModels() {}

    public record BoardItem(String id, String name, int sortOrder) {}
    public record BoardView(String id, String name) {}
    public record PostSummary(String id, String title, BoardView board, Instant publishedAt,
                              Map<String, Object> author, long likeCount, long commentCount) {}
    public record ManagedPost(String id, String title, BoardView board, String status, Instant publishedAt) {}
    public record CommentItem(String id, String body, Map<String, Object> author, Instant createdAt) {}
    public record Viewer(boolean isAuthor, boolean liked, boolean favorited) {}
    public record PostDetail(String id, String title, BoardView board, Instant publishedAt,
                             Map<String, Object> author, long likeCount, long commentCount,
                             String body, boolean commentsEnabled, Page<CommentItem> comments, Viewer viewer) {}
    public record PublishResult(String postId, boolean replayed) {}
    public record LikeResult(boolean liked, long likeCount) {}
    public record FavoriteResult(boolean favorited) {}
    public record CommentSetting(boolean commentsEnabled) {}
    public record CommentCreated(CommentItem comment, long commentCount) {}
    public record CommentDeleted(long commentCount) {}
    public record FavoriteItem(String postId, Instant createdAt, boolean available, PostSummary post) {}
}
