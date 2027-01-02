package community.governance;

import community.common.Inputs;
import community.integration.ForumPorts;
import community.post.PostService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Map;
import java.util.Set;

@Service// 匿名帖子追溯服务
class AnonymousTraceService {
    private final GovernanceSupport support;
    private final PostService posts;
    private final ForumPorts.Accounts accounts;

    AnonymousTraceService(GovernanceSupport support, PostService posts, ForumPorts.Accounts accounts) {
        this.support = support;
        this.posts = posts;
        this.accounts = accounts;
    }

    record Result(String auditId, String postId, ForumPorts.MinimalAccount author) {}

    @Transactional
    public Result trace(String id, Map<String,Object> input) {
        support.require("anonymous:trace");
        Inputs.keys(input, Set.of("reason"));
        String reason = Inputs.text(input.get("reason"), 500, true);
        long postId = Inputs.id(id);
        var author = accounts.minimalAccount(posts.getRealAuthor(postId));
        String extra = """
                {"postId":"%d","fields":["userId","nickname"]}""".formatted(postId);
        String auditId = support.audit("TRACE_ANONYMOUS", "POST", postId, reason, extra);
        return new Result(auditId, Long.toString(postId), author);
    }
}
