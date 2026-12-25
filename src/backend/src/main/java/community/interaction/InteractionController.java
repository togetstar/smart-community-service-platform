package community.interaction;

import community.common.Inputs;
import community.common.Inputs.Paging;
import community.common.RequestAccess;
import community.post.PostController;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Set;

import static community.common.Inputs.id;

@RestController
public class InteractionController {
    private final InteractionService service;
    private final RequestAccess access;

    public InteractionController(InteractionService service,RequestAccess access) {
        this.service=service;
        this.access=access;
    }

    @PutMapping("/posts/{postId}/like")
    public Object like(HttpServletRequest request,@PathVariable String postId,@RequestBody(required=false) byte[] body) {
        noInput(request, body);
        return service.setLike(access.required(),id(postId),true);
    }

    @DeleteMapping("/posts/{postId}/like")
    public Object unlike(HttpServletRequest request,@PathVariable String postId,@RequestBody(required=false) byte[] body) {
        noInput(request, body);
        return service.setLike(access.required(),id(postId),false);
    }

    @PutMapping("/posts/{postId}/favorite")
    public Object favorite(HttpServletRequest request,@PathVariable String postId,@RequestBody(required=false) byte[] body) {
        noInput(request, body);
        return service.setFavorite(access.required(),id(postId),true);
    }

    @DeleteMapping("/posts/{postId}/favorite")
    public Object unfavorite(HttpServletRequest request,@PathVariable String postId,@RequestBody(required=false) byte[] body) {
        noInput(request, body);
        return service.setFavorite(access.required(),id(postId),false);
    }

    @PutMapping("/posts/{postId}/comment-setting")
    public Object setting(HttpServletRequest request,@PathVariable String postId,@RequestBody Map<String,Object> input) {
        Inputs.queryKeys(request, Set.of());
        long actor=access.required();
        Inputs.keys(input, Set.of("commentsEnabled"));
        return service.setCommentsEnabled(actor,id(postId),Inputs.flag(input.get("commentsEnabled")));
    }

    @PostMapping("/posts/{postId}/comments")
    public ResponseEntity<?> comment(HttpServletRequest request,@PathVariable String postId,@RequestBody Map<String,Object> input) {
        Inputs.queryKeys(request, Set.of());
        long actor=access.required();
        Inputs.keys(input,Set.of("body"));
        return ResponseEntity.status(201).body(service.createComment(actor,id(postId),Inputs.text(input.get("body"),2000,false)));
    }

    @DeleteMapping("/comments/{commentId}")
    public ResponseEntity<?> deleteComment(HttpServletRequest request,@PathVariable String commentId,
            @RequestBody(required=false) byte[] body) {
        noInput(request, body);
        var result=service.deleteComment(access.required(),id(commentId));
        return result==null?ResponseEntity.noContent().build():ResponseEntity.ok(result);
    }

    @GetMapping("/me/favorites")
    public ResponseEntity<?> favorites(HttpServletRequest request,
            @RequestParam(defaultValue="1") @Min(1) int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(50) int pageSize) {
        Inputs.queryKeys(request, Set.of("page", "pageSize"));
        return PostController.privateResponse(service.listFavorites(access.required(),new Paging(page,pageSize)));
    }

    private void noInput(HttpServletRequest request, byte[] body) {
        Inputs.queryKeys(request, Set.of());
        Inputs.requireNoBody(body);
    }
}
