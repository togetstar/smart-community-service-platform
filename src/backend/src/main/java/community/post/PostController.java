package community.post;

import community.common.ApiException;
import community.common.Inputs;
import community.common.Inputs.Paging;
import community.common.RequestAccess;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Set;

import static community.common.Inputs.id;

@RestController
public class PostController {
    private final PostService service;
    private final RequestAccess access;

    public PostController(PostService service,RequestAccess access) {
        this.service=service;
        this.access=access;
    }

    @GetMapping("/boards")
    public Object boards(HttpServletRequest request) {
        Inputs.queryKeys(request, Set.of());
        return Map.of("items",service.boards());
    }

    @GetMapping("/posts")
    public Object list(HttpServletRequest request, @RequestParam(required=false) String boardId,@RequestParam(defaultValue="") String q,
                       @RequestParam(defaultValue="1") @Min(1) int page,
                       @RequestParam(defaultValue="20") @Min(1) @Max(50) int pageSize) {
        Inputs.queryKeys(request, Set.of("boardId", "q", "page", "pageSize"));
        String query=q.strip();
        if (query.codePointCount(0,query.length())>100) throw ApiException.invalid();
        return service.listPublic(boardId==null?null:id(boardId),query,new Paging(page,pageSize));
    }

    @GetMapping("/posts/{postId}")
    public ResponseEntity<?> detail(HttpServletRequest request, @PathVariable String postId,
            @RequestParam(defaultValue="1") @Min(1) int commentPage,
            @RequestParam(defaultValue="20") @Min(1) @Max(50) int commentPageSize) {
        Inputs.queryKeys(request, Set.of("commentPage", "commentPageSize"));
        return privateResponse(service.detail(id(postId),access.optional(),new Paging(commentPage,commentPageSize)));
    }

    @GetMapping("/me/posts")
    public ResponseEntity<?> mine(HttpServletRequest request,
            @RequestParam(defaultValue="1") @Min(1) int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(50) int pageSize) {
        Inputs.queryKeys(request, Set.of("page", "pageSize"));
        return privateResponse(service.mine(access.required(),new Paging(page,pageSize)));
    }

    @PostMapping("/posts")
    public ResponseEntity<?> publish(HttpServletRequest request, @RequestHeader("Idempotency-Key") String key,
            @RequestBody Map<String,Object> input) {
        Inputs.queryKeys(request, Set.of());
        long actor=access.required();
        Inputs.keys(input,Set.of("boardId","title","body","isAnonymous"));
        if (!(input.get("boardId") instanceof String board)) throw ApiException.invalid();
        boolean anonymous=input.containsKey("isAnonymous")&&Inputs.flag(input.get("isAnonymous"));
        var result=service.publish(actor,key,id(board),Inputs.text(input.get("title"),120,true),
                Inputs.text(input.get("body"),10000,false),anonymous);
        return ResponseEntity.status(result.replayed()?200:201).body(Map.of("postId",result.postId()));
    }

    @PatchMapping("/posts/{postId}")
    public Object edit(HttpServletRequest request,@PathVariable String postId,@RequestBody Map<String,Object> input) {
        Inputs.queryKeys(request, Set.of());
        long actor=access.required();
        Inputs.keys(input,Set.of("boardId","title","body"));
        if (input.isEmpty()) throw ApiException.invalid();
        Long board=null;
        if (input.containsKey("boardId")) {
            if (!(input.get("boardId") instanceof String boardId)) throw ApiException.invalid();
            board=id(boardId);
        }
        String title=input.containsKey("title")?Inputs.text(input.get("title"),120,true):null;
        String body=input.containsKey("body")?Inputs.text(input.get("body"),10000,false):null;
        return service.edit(actor,id(postId),board,title,body);
    }

    @DeleteMapping("/posts/{postId}")
    public ResponseEntity<?> delete(HttpServletRequest request,@PathVariable String postId,
            @RequestBody(required=false) byte[] body) {
        Inputs.queryKeys(request, Set.of());
        Inputs.requireNoBody(body);
        service.delete(access.required(),id(postId));
        return ResponseEntity.noContent().build();
    }

    public static ResponseEntity<?> privateResponse(Object response) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate()).body(response);
    }
}
