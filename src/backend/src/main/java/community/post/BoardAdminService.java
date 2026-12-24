package community.post;

import community.common.ApiException;
import community.common.Inputs;
import community.common.Inputs.Page;
import community.common.Inputs.Paging;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Statement;

@Service
public class BoardAdminService {
    public record BoardState(String id,String name,String status,int sortOrder) {}
    private static final RowMapper<BoardState> BOARD = (rs,row) -> new BoardState(
            rs.getString("id"),rs.getString("name"),rs.getString("status"),rs.getInt("sort_order"));
    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    public BoardAdminService(JdbcClient jdbc,JdbcTemplate template) {
        this.jdbc=jdbc;
        this.template=template;
    }

    /** Internal M4 read after its board:manage permission check. */
    @Transactional(readOnly=true)
    public Page<BoardState> listAdminBoards(String status,Paging page) {
        if (status!=null && !"ACTIVE".equals(status) && !"DISABLED".equals(status)) throw ApiException.invalid();
        String filter=status==null?"":" WHERE status=:status";
        var query=jdbc.sql("SELECT id,name,status,sort_order FROM board"+filter
                        +" ORDER BY sort_order,id LIMIT :limit OFFSET :offset")
                .param("limit",page.limit()).param("offset",page.offset());
        if (status!=null) query.param("status",status);
        return page.result(query.query(BOARD).list());
    }

    // M4 authorizes the caller and writes the audit record within its own transaction.
    @Transactional(propagation=Propagation.MANDATORY)
    public BoardState create(String name,int sortOrder) {
        String valid=Inputs.text(name,120,true);
        var keys=new GeneratedKeyHolder();
        template.update(connection -> {
            var ps=connection.prepareStatement("INSERT INTO board(name,status,sort_order) VALUES(?,'ACTIVE',?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1,valid);
            ps.setInt(2,sortOrder);
            return ps;
        },keys);
        return lock(keys.getKey().longValue());
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public BoardState update(long id,String name,Integer sortOrder) {
        var row=lock(id);
        jdbc.sql("UPDATE board SET name=:name,sort_order=:sort WHERE id=:id")
                .param("name",name==null?row.name():Inputs.text(name,120,true))
                .param("sort",sortOrder==null?row.sortOrder():sortOrder).param("id",id).update();
        return lock(id);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public BoardState disable(long id) {
        var row=lock(id);
        if ("DISABLED".equals(row.status())) {
            throw new ApiException(409,"BOARD_ALREADY_DISABLED","板块已停用");
        }
        jdbc.sql("UPDATE board SET status='DISABLED' WHERE id=:id").param("id",id).update();
        return lock(id);
    }

    private BoardState lock(long id) {
        return jdbc.sql("SELECT * FROM board WHERE id=:id FOR UPDATE").param("id",id)
                .query(BOARD).optional().orElseThrow(()->ApiException.boardUnavailable(404));
    }
}
