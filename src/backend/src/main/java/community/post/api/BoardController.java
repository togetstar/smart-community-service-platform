package community.post.api;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class BoardController {
    private final JdbcClient jdbc;

    BoardController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/boards")
    BoardList listBoards() {
        var boards = jdbc.sql("""
                SELECT id, name, sort_order FROM board
                WHERE status = 'ACTIVE' ORDER BY sort_order, id
                """).query((row, index) -> new BoardItem(
                row.getString("id"), row.getString("name"), row.getInt("sort_order"))).list();
        return new BoardList(boards);
    }

    record BoardList(List<BoardItem> items) {}
    record BoardItem(String id, String name, int sortOrder) {}
}
