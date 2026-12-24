package community.post;

import community.common.Inputs.Paging;
import community.integration.ModerationTarget;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class PostRepository {
    public record PostRow(long id, long boardId, String boardName, long authorId, String title, String body,
                          String status, boolean commentsEnabled, boolean anonymous, String alias,
                          Instant publishedAt, String payloadHash) {
        public boolean visible() { return "VISIBLE".equals(status); }
    }

    private static final String SELECT = "SELECT p.*,b.name AS board_name FROM post p JOIN board b ON b.id=p.board_id";
    private static final RowMapper<PostRow> ROW = (rs, row) -> new PostRow(rs.getLong("id"),rs.getLong("board_id"),
            rs.getString("board_name"),rs.getLong("author_id"),rs.getString("title"),rs.getString("body"),
            rs.getString("status"),rs.getBoolean("comments_enabled"),rs.getBoolean("is_anonymous"),
            rs.getString("anonymous_alias"),rs.getTimestamp("published_at").toInstant(),rs.getString("payload_hash"));

    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    public PostRepository(JdbcClient jdbc, JdbcTemplate template) {
        this.jdbc = jdbc;
        this.template = template;
    }

    public List<ForumModels.BoardItem> boards() {
        return jdbc.sql("SELECT id,name,sort_order FROM board WHERE status='ACTIVE' ORDER BY sort_order,id")
                .query((rs, i) -> new ForumModels.BoardItem(rs.getString("id"),rs.getString("name"),
                        rs.getInt("sort_order"))).list();
    }

    public boolean activeBoard(long id, boolean lock) {
        return jdbc.sql("SELECT status FROM board WHERE id=:id" + (lock ? " FOR UPDATE" : ""))
                .param("id",id).query(String.class).optional().filter("ACTIVE"::equals).isPresent();
    }

    public Optional<PostRow> find(long id) {
        return jdbc.sql(SELECT + " WHERE p.id=:id").param("id",id).query(ROW).optional();
    }

    public Optional<PostRow> lockPost(long id) {
        // Return a current locking read of the post, without locking its board row.
        return jdbc.sql("""
                SELECT p.*,(SELECT name FROM board WHERE board.id=p.board_id) AS board_name
                FROM post p WHERE p.id=:id FOR UPDATE
                """).param("id",id).query(ROW).optional();
    }

    public Optional<PostRow> submission(long author, String key) {
        return jdbc.sql(SELECT + " WHERE p.author_id=:author AND p.idempotency_key=:key")
                .param("author",author).param("key",key).query(ROW).optional();
    }

    public List<PostRow> publicPage(Long boardId, String query, Paging paging) {
        String sql = SELECT + " WHERE p.status='VISIBLE'";
        if (boardId != null) sql += " AND p.board_id=:board";
        if (!query.isEmpty()) sql += " AND (p.title LIKE :phrase ESCAPE '!' OR p.body LIKE :phrase ESCAPE '!')";
        sql += " ORDER BY p.published_at DESC,p.id DESC LIMIT :limit OFFSET :offset";
        var statement = jdbc.sql(sql).param("limit",paging.limit()).param("offset",paging.offset());
        if (boardId != null) statement.param("board",boardId);
        if (!query.isEmpty()) {
            String escaped = query.replace("!","!!").replace("%","!%").replace("_","!_");
            statement.param("phrase","%" + escaped + "%");
        }
        return statement.query(ROW).list();
    }

    public List<PostRow> mine(long actor, Paging page) {
        return jdbc.sql(SELECT + " WHERE p.author_id=:actor ORDER BY p.published_at DESC,p.id DESC LIMIT :limit OFFSET :offset")
                .param("actor",actor).param("limit",page.limit()).param("offset",page.offset()).query(ROW).list();
    }

    public List<PostRow> visibleByIds(List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbc.sql(SELECT + " WHERE p.status='VISIBLE' AND p.id IN (:ids)").param("ids",ids).query(ROW).list();
    }

    public List<ModerationTarget> moderationTargets(List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbc.sql("""
                SELECT id,status,CASE WHEN status <> 'DELETED' THEN title END AS summary,
                       author_id,is_anonymous,anonymous_alias
                FROM post WHERE id IN (:ids)
                """).param("ids",ids).query((rs,row) -> new ModerationTarget(
                rs.getLong("id"),rs.getString("status"),rs.getString("summary"),rs.getLong("author_id"),
                rs.getBoolean("is_anonymous"),rs.getString("anonymous_alias"))).list();
    }

    public long insert(long board,long author,String key,String hash,String title,String body,boolean anonymous,
                       String alias,Instant now) {
        var keys = new GeneratedKeyHolder();
        template.update(connection -> {
            var ps = connection.prepareStatement("""
                    INSERT INTO post(board_id,author_id,idempotency_key,payload_hash,title,body,status,
                    comments_enabled,is_anonymous,anonymous_alias,published_at,updated_at)
                    VALUES(?,?,?,?,?,?,'VISIBLE',true,?,?,?,?)
                    """,Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1,board); ps.setLong(2,author); ps.setString(3,key); ps.setString(4,hash);
            ps.setString(5,title); ps.setString(6,body); ps.setBoolean(7,anonymous); ps.setString(8,alias);
            ps.setTimestamp(9,Timestamp.from(now)); ps.setTimestamp(10,Timestamp.from(now));
            return ps;
        },keys);
        return keys.getKey().longValue();
    }

    public void edit(long id,long board,String title,String body,Instant now) {
        jdbc.sql("UPDATE post SET board_id=:board,title=:title,body=:body,updated_at=:now WHERE id=:id")
                .param("board",board).param("title",title).param("body",body)
                .param("now",Timestamp.from(now)).param("id",id).update();
    }

    public void delete(long id) {
        jdbc.sql("UPDATE post SET status='DELETED' WHERE id=:id").param("id",id).update();
    }

    public void commentsEnabled(long id, boolean enabled) {
        jdbc.sql("UPDATE post SET comments_enabled=:enabled WHERE id=:id")
                .param("id",id).param("enabled",enabled).update();
    }

    public void hide(long id,long operator,String reason,Instant now) {
        jdbc.sql("""
                UPDATE post SET status='HIDDEN',removed_by=:operator,removed_at=:now,remove_reason=:reason
                WHERE id=:id AND status='VISIBLE'
                """).param("operator",operator).param("now",Timestamp.from(now)).param("reason",reason)
                .param("id",id).update();
    }
}
