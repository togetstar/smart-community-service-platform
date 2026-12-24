package community.interaction;

import community.common.Inputs.Paging;
import community.common.Inputs.Page;
import community.integration.ForumPorts;
import community.post.ForumModels;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class InteractionReadService {
    public record Counts(Map<Long,Long> likes, Map<Long,Long> comments) {}
    private final InteractionRepository repository;
    private final ForumPorts.Accounts accounts;

    public InteractionReadService(InteractionRepository repository, ForumPorts.Accounts accounts) {
        this.repository = repository;
        this.accounts = accounts;
    }

    public Counts batchGetCounts(List<Long> ids) {
        return new Counts(repository.counts(ids,false),repository.counts(ids,true));
    }

    public Page<ForumModels.CommentItem> visibleComments(long postId,Paging page) {
        return page.result(repository.comments(postId,page).stream().map(this::project).toList());
    }

    public ForumModels.CommentItem project(InteractionRepository.CommentRow row) {
        return new ForumModels.CommentItem(Long.toString(row.id()),row.body(),accounts.namedAuthor(row.authorId()),
                row.createdAt());
    }

    public ForumModels.Viewer viewer(long id,long author,long actor) {
        return new ForumModels.Viewer(actor==author,repository.relation(id,actor,false),repository.relation(id,actor,true));
    }
}
