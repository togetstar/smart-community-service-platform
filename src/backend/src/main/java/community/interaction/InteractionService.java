package community.interaction;

import community.common.ApiException;
import community.common.Inputs;
import community.common.Inputs.Page;
import community.common.Inputs.Paging;
import community.integration.ForumPorts;
import community.integration.HideResult;
import community.integration.ModerationTarget;
import community.post.PostRepository.PostRow;
import community.post.PostService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static community.post.ForumModels.*;

@Service
public class InteractionService {
    private final InteractionRepository repository;
    private final InteractionReadService read;
    private final PostService posts;
    private final ForumPorts.Governance governance;
    private final ForumPorts.Notifications notifications;
    private final Clock clock;
    private final TransactionTemplate commentTransaction;

    public InteractionService(InteractionRepository repository,InteractionReadService read,PostService posts,
                              ForumPorts.Governance governance,ForumPorts.Notifications notifications,Clock clock,
                              PlatformTransactionManager transactions) {
        this.repository=repository; this.read=read; this.posts=posts; this.governance=governance;
        this.notifications=notifications; this.clock=clock;
        commentTransaction=new TransactionTemplate(transactions);
        commentTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public LikeResult setLike(long actor,long id,boolean liked) {
        visibleLocked(id);
        repository.setRelation(id,actor,false,liked,clock.instant());
        return new LikeResult(liked,repository.count(id,false));
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public FavoriteResult setFavorite(long actor,long id,boolean favorited) {
        if (favorited) visibleLocked(id);
        repository.setRelation(id,actor,true,favorited,clock.instant());
        return new FavoriteResult(favorited);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public CommentSetting setCommentsEnabled(long actor,long id,boolean enabled) {
        var row=posts.lockPostForWrite(id);
        if (row.authorId()!=actor) throw ApiException.postUnavailable();
        if (!row.visible()) throw ApiException.postNotEditable();
        posts.setCommentsEnabledLocked(id,enabled);
        return new CommentSetting(enabled);
    }

    public CommentCreated createComment(long actor,long id,String body) {
        if (governance.restricted(actor,"COMMENT")) {
            throw new ApiException(403,"COMMENTING_RESTRICTED","当前账号不可评论");
        }
        return commentTransaction.execute(status -> {
            if (governance.restrictedReadOnly(actor,"COMMENT")) {
                throw new ApiException(403,"COMMENTING_RESTRICTED","当前账号不可评论");
            }
            var parent=visibleLocked(id);
            if (!parent.commentsEnabled()) throw new ApiException(409,"COMMENTS_CLOSED","该帖已关闭评论");
            var comment=repository.insertComment(id,actor,body,clock.instant());
            try {
                String commentId=Long.toString(comment.id());
                String postId=Long.toString(id);
                notifications.notify(commentId,"COMMENT",List.of(parent.authorId()),"POST",postId,
                        Map.of("commentId",commentId,"postId",postId));
            } catch (RuntimeException failure) {
                throw new ApiException(503,"SERVICE_UNAVAILABLE","评论未保存，请稍后重试");
            }
            return new CommentCreated(read.project(comment),repository.count(id,true));
        });
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public CommentDeleted deleteComment(long actor,long id) {
        var initial=repository.comment(id,false).orElseThrow(ApiException::commentUnavailable);
        var parent=posts.lockPostForWrite(initial.postId());
        var row=repository.comment(id,true).orElseThrow(ApiException::commentUnavailable);
        if (row.postId()!=parent.id()||row.authorId()!=actor) throw ApiException.commentUnavailable();
        if (!"DELETED".equals(row.status())) repository.deleteComment(id);
        return parent.visible()?new CommentDeleted(repository.count(parent.id(),true)):null;
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<FavoriteItem> listFavorites(long actor,Paging page) {
        var rows=repository.favorites(actor,page);
        var summaries=posts.batchGetPublicSummaries(rows.stream().map(InteractionRepository.FavoriteRow::postId).toList());
        return page.result(rows.stream().map(row -> {
            var summary=summaries.get(row.postId());
            return new FavoriteItem(Long.toString(row.postId()),row.createdAt(),summary!=null,summary);
        }).toList());
    }

    /** M4 supplies the authenticated operator and audit record in the same transaction. */
    @Transactional(propagation=Propagation.MANDATORY)
    public HideResult hideComment(long commentId,long operatorId,String reason) {
        String validReason=Inputs.text(reason,500,true);
        var initial=repository.comment(commentId,false);
        if (initial.isEmpty()) return new HideResult(HideResult.Status.MISSING,false);
        var parent=posts.lockPostForWrite(initial.get().postId());
        var target=repository.comment(commentId,true).filter(row -> row.postId()==parent.id());
        if (target.isEmpty()) return new HideResult(HideResult.Status.MISSING,false);
        var row=target.get();
        if (!"VISIBLE".equals(row.status())) return new HideResult(HideResult.Status.valueOf(row.status()),false);
        // Public counts are computed from VISIBLE rows, so this update changes the count in the same transaction.
        repository.hideComment(commentId,operatorId,validReason,clock.instant());
        return new HideResult(HideResult.Status.HIDDEN,true);
    }

    @Transactional(readOnly=true)
    public Optional<ModerationTarget> getModerationTarget(long id) {
        return repository.moderationTargets(List.of(id)).stream().findFirst();
    }

    @Transactional(readOnly=true)
    public Map<Long,ModerationTarget> batchGetModerationTargets(List<Long> ids) {
        return repository.moderationTargets(ids).stream().collect(Collectors.toMap(ModerationTarget::id,target -> target));
    }

    private PostRow visibleLocked(long id) {
        var row=posts.lockPostForWrite(id);
        if (!row.visible()) throw ApiException.postUnavailable();
        return row;
    }
}
