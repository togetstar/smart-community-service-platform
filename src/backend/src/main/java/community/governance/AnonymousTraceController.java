package community.governance;

import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
record AnonymousTraceController(AnonymousTraceService service) {
    @PostMapping("/admin/posts/{id}/trace-anonymous")
    AnonymousTraceService.Result trace(@PathVariable String id, @RequestBody Map<String,Object> input) {
        return service.trace(id, input);
    }
}
