package community.post;

import community.common.ApiException;
import community.common.Inputs;
import community.common.Inputs.Paging;
import community.common.Inputs.Page;
import community.integration.ForumPorts;
import community.integration.HideResult;
import community.integration.ModerationTarget;
import community.interaction.InteractionReadService;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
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
public class PostService {
    private final PostRepository posts;
    private final InteractionReadService interaction;
    private final ForumPorts.Accounts accounts;
    private final ForumPorts.Governance governance;
    private final Clock clock;
    private final TransactionTemplate publishTransaction;

    public PostService(PostRepository posts, InteractionReadService interaction, ForumPorts.Accounts accounts,
                       ForumPorts.Governance governance, Clock clock, PlatformTransactionManager transactions) {
        this.posts=posts; this.interaction=interaction; this.accounts=accounts; this.governance=governance;
        this.clock=clock;
        publishTransaction=new TransactionTemplate(transactions);
        publishTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        publishTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public List<BoardItem> boards() { return posts.boards(); }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<PostSummary> listPublic(Long boardId,String query,Paging page) {
        if (boardId!=null&&!posts.activeBoard(boardId,false)) throw ApiException.boardUnavailable(404);
        return page.result(summaries(posts.publicPage(boardId,query,page)));
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PostDetail detail(long id,Long actor,Paging commentPage) {
        var row=posts.find(id).filter(PostRepository.PostRow::visible).orElseThrow(ApiException::postUnavailable);
        var summary=summaries(List.of(row)).getFirst();
        Viewer viewer=actor==null?null:interaction.viewer(id,row.authorId(),actor);
        return new PostDetail(summary.id(),summary.title(),summary.board(),summary.publishedAt(),summary.author(),
                summary.likeCount(),summary.commentCount(),row.body(),row.commentsEnabled(),
                interaction.visibleComments(id,commentPage),viewer);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<Long,PostSummary> batchGetPublicSummaries(List<Long> ids) {
        return summaries(posts.visibleByIds(ids)).stream()
                .collect(Collectors.toMap(p -> Long.parseLong(p.id()),p -> p));
    }

    private List<PostSummary> summaries(List<PostRepository.PostRow> rows) {
        var count=interaction.batchGetCounts(rows.stream().map(PostRepository.PostRow::id).toList());
        return rows.stream().map(row -> new PostSummary(Long.toString(row.id()),row.title(),board(row),
                row.publishedAt(),row.anonymous()?governance.projectAnonymousAuthor(row.alias()):accounts.namedAuthor(row.authorId()),
                count.likes().getOrDefault(row.id(),0L),count.comments().getOrDefault(row.id(),0L))).toList();
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<ManagedPost> mine(long actor,Paging page) {
        return page.result(posts.mine(actor,page).stream().map(this::managed).toList());
    }

    public PublishResult publish(long actor,String key,long boardId,String title,String body,boolean anonymous) {
        if (key==null||!key.matches("[A-Za-z0-9_-]{1,128}")) throw ApiException.invalid();
        String hash=PublishRequestHash.calculate(boardId,title,body,anonymous);
        try {
            var existing=posts.submission(actor,key);
            if (existing.isPresent()) return replay(existing.get(),hash);
            if (governance.restricted(actor,"POST")) {
                throw new ApiException(403,"POSTING_RESTRICTED","当前账号不可发帖");
            }
            return publishTransaction.execute(tx -> {
                var raced=posts.submission(actor,key);
                if (raced.isPresent()) return replay(raced.get(),hash);
                if (governance.restrictedReadOnly(actor,"POST")) {
                    throw new ApiException(403,"POSTING_RESTRICTED","当前账号不可发帖");
                }
                if (!posts.activeBoard(boardId,true)) throw ApiException.boardUnavailable(409);
                long id=posts.insert(boardId,actor,key,hash,title,body,anonymous,
                        anonymous?governance.generateAlias():null,clock.instant());
                return new PublishResult(Long.toString(id),false);
            });
        } catch (DuplicateKeyException error) {
            return publishTransaction.execute(tx -> posts.submission(actor,key)
                    .map(row -> replay(row,hash)).orElseThrow(() -> error));
        } catch (DataAccessException error) {
            throw new ApiException(503,"SUBMISSION_NOT_CONFIRMED","发布结果待确认，请使用原请求重试");
        }
    }

    private PublishResult replay(PostRepository.PostRow row,String hash) {
        if (!row.payloadHash().equals(hash)) {
            throw new ApiException(409,"IDEMPOTENCY_CONFLICT","同一提交键已用于其他内容");
        }
        return new PublishResult(Long.toString(row.id()),true);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ManagedPost edit(long actor,long id,Long targetBoard,String title,String body) {
        // Acquire the board first, even if the requested board happens to be the current board.
        boolean targetActive=targetBoard==null||posts.activeBoard(targetBoard,true);
        var row=lockPostForWrite(id);
        if (row.authorId()!=actor) throw ApiException.postUnavailable();
        if (!row.visible()) throw ApiException.postNotEditable();
        if (targetBoard!=null&&targetBoard!=row.boardId()&&!targetActive) throw ApiException.boardUnavailable(409);
        posts.edit(id,targetBoard==null?row.boardId():targetBoard,title==null?row.title():title,
                body==null?row.body():body,clock.instant());
        return managed(posts.find(id).orElseThrow());
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void delete(long actor,long id) {
        var row=lockPostForWrite(id);
        if (row.authorId()!=actor) throw ApiException.postUnavailable();
        if (!"DELETED".equals(row.status())) posts.delete(id);
    }

    public PostRepository.PostRow lockPostForWrite(long id) {
        return posts.lockPost(id).orElseThrow(ApiException::postUnavailable);
    }

    public void setCommentsEnabledLocked(long id,boolean enabled) {
        posts.commentsEnabled(id,enabled);
    }

    /** M4 must authorize and audit the operation in its caller transaction. */
    @Transactional(propagation=Propagation.MANDATORY)
    public HideResult hide(long postId,long operatorId,String reason) {
        String validReason=Inputs.text(reason,500,true);
        var target=posts.lockPost(postId);
        if (target.isEmpty()) return new HideResult(HideResult.Status.MISSING,false);
        var row=target.get();
        if (!row.visible()) return new HideResult(HideResult.Status.valueOf(row.status()),false);
        posts.hide(postId,operatorId,validReason,clock.instant());
        return new HideResult(HideResult.Status.HIDDEN,true);
    }

    @Transactional(readOnly=true)
    public Optional<ModerationTarget> getModerationTarget(long id) {
        return posts.moderationTargets(List.of(id)).stream().findFirst();
    }

    @Transactional(readOnly=true)
    public Map<Long,ModerationTarget> batchGetModerationTargets(List<Long> ids) {
        return posts.moderationTargets(ids).stream().collect(Collectors.toMap(ModerationTarget::id,target -> target));
    }

    /** Internal M4 trace path, never part of the public post projection. */
    @Transactional(propagation=Propagation.MANDATORY)
    public long getRealAuthor(long postId) {
        var post=posts.find(postId).orElseThrow(ApiException::postUnavailable);
        if (!post.anonymous()) throw new ApiException(400,"POST_NOT_ANONYMOUS","该帖子不是匿名帖");
        return post.authorId();
    }

    private ManagedPost managed(PostRepository.PostRow row) {
        return new ManagedPost(Long.toString(row.id()),row.title(),board(row),row.status(),row.publishedAt());
    }

    private BoardView board(PostRepository.PostRow row) {
        return new BoardView(Long.toString(row.boardId()),row.boardName());
    }
}
