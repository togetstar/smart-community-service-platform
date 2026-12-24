package community.integration;

/** Final outcome observed under the target's write lock in the M4 caller's transaction. */
public record HideResult(Status finalStatus, boolean changed) {
    public enum Status { HIDDEN, DELETED, MISSING }
}
