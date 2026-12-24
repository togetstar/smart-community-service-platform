package community.interaction;

import community.common.Inputs.Paging;
import community.integration.ModerationTarget;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
public class InteractionRepository {
    public record CommentRow(long id,long postId,long authorId,String body,String status,Instant createdAt) {}
    public record FavoriteRow(long postId,Instant createdAt) {}
    private record Count(long id,long count) {}

    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    public InteractionRepository(JdbcClient jdbc, JdbcTemplate template) {
        this.jdbc = jdbc;
        this.template = template;
    }

    public Map<Long,Long> counts(List<Long> ids, boolean comments) {
        if (ids.isEmpty()) return Map.of();
        String table = comments ? "comment" : "post_like";
        String condition = comments ? " AND status='VISIBLE'" : "";
        return jdbc.sql("SELECT post_id,COUNT(*) AS total FROM " + table
                        + " WHERE post_id IN (:ids)" + condition + " GROUP BY post_id")
                .param("ids",ids).query((rs,i) -> new Count(rs.getLong("post_id"),rs.getLong("total")))
                .list().stream().collect(Collectors.toMap(Count::id, Count::count));
    }

    public long count(long postId, boolean comments) {
        return counts(List.of(postId),comments).getOrDefault(postId,0L);
    }

    public boolean relation(long post, long actor, boolean favorite) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table(favorite) + " WHERE post_id=:post AND user_id=:actor")
                .param("post",post).param("actor",actor).query(Long.class).single() > 0;
    }

    public void setRelation(long post,long actor,boolean favorite,boolean desired,Instant now) {
        if (!desired) {
            jdbc.sql("DELETE FROM " + table(favorite) + " WHERE post_id=:post AND user_id=:actor")
                    .param("post",post).param("actor",actor).update();
        } else {
            try {
                jdbc.sql("INSERT INTO " + table(favorite) + "(post_id,user_id,created_at) VALUES(:post,:actor,:now)")
                        .param("post",post).param("actor",actor).param("now",Timestamp.from(now)).update();
            } catch (DuplicateKeyException error) {
                if (!relation(post,actor,favorite)) throw error;
            }
        }
    }

    private String table(boolean favorite) {
        return favorite ? "favorite" : "post_like";
    }

    public List<CommentRow> comments(long postId, Paging page) {
        return jdbc.sql("""
                SELECT * FROM comment WHERE post_id=:post AND status='VISIBLE'
                ORDER BY created_at,id LIMIT :limit OFFSET :offset
                """).param("post",postId).param("limit",page.limit()).param("offset",page.offset())
                .query((rs,row) -> map(rs)).list();
    }

    public Optional<CommentRow> comment(long id, boolean lock) {
        return jdbc.sql("SELECT * FROM comment WHERE id=:id" + (lock ? " FOR UPDATE" : ""))
                .param("id",id).query((rs,row) -> map(rs)).optional();
    }

    public List<ModerationTarget> moderationTargets(List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbc.sql("""
                SELECT id,status,CASE WHEN status <> 'DELETED' THEN LEFT(body,120) END AS summary,author_id
                FROM comment WHERE id IN (:ids)
                """).param("ids",ids).query((rs,row) -> new ModerationTarget(
                rs.getLong("id"),rs.getString("status"),rs.getString("summary"),rs.getLong("author_id"),
                false,null)).list();
    }

    private CommentRow map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new CommentRow(rs.getLong("id"),rs.getLong("post_id"),rs.getLong("author_id"),
                rs.getString("body"),rs.getString("status"),rs.getTimestamp("created_at").toInstant());
    }

    public CommentRow insertComment(long post,long actor,String body,Instant now) {
        var keys = new GeneratedKeyHolder();
        template.update(connection -> {
            var ps = connection.prepareStatement("""
                    INSERT INTO comment(post_id,author_id,body,status,created_at) VALUES(?,?,?,'VISIBLE',?)
                    """,Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1,post); ps.setLong(2,actor); ps.setString(3,body); ps.setTimestamp(4,Timestamp.from(now));
            return ps;
        }, keys);
        return new CommentRow(keys.getKey().longValue(),post,actor,body,"VISIBLE",now);
    }

    public void deleteComment(long id) {
        jdbc.sql("UPDATE comment SET status='DELETED' WHERE id=:id").param("id",id).update();
    }

    public void hideComment(long id,long operator,String reason,Instant now) {
        jdbc.sql("""
                UPDATE comment SET status='HIDDEN',removed_by=:operator,removed_at=:now,remove_reason=:reason
                WHERE id=:id AND status='VISIBLE'
                """).param("operator",operator).param("now",Timestamp.from(now)).param("reason",reason)
                .param("id",id).update();
    }

    public List<FavoriteRow> favorites(long actor,Paging page) {
        return jdbc.sql("""
                SELECT post_id,created_at FROM favorite WHERE user_id=:actor
                ORDER BY created_at DESC,post_id DESC LIMIT :limit OFFSET :offset
                """).param("actor",actor).param("limit",page.limit()).param("offset",page.offset())
                .query((rs,i) -> new FavoriteRow(rs.getLong("post_id"),rs.getTimestamp("created_at").toInstant())).list();
    }
}
