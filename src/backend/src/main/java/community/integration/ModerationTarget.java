package community.integration;

/** Internal M4 lookup. The author ID is for self-report checks only. */
public record ModerationTarget(long id, String status, String summary, long authorId,
                               boolean anonymous, String anonymousAlias) {}
