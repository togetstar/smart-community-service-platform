package community.errand.domain;

import java.time.Instant;
import community.errand.domain.ErrandTask.Error;
import community.errand.domain.ErrandTask.Rejected;
import community.errand.domain.ErrandTask.Status;

/** 无副作用的结案决策。权限和确认依据的核验结果由服务端提供。 */
public final class DisputeResolution {
    private DisputeResolution() {}
    public enum Action { NONE, COMPLETE }
    public record Snapshot(long id, long taskId, boolean pending, long messageCount) {}
    public record Command(Action action, long expectedVersion, long expectedMessageCount,
                          String opinion, String reason, String confirmationRef) {}
    public record Authority(boolean canHandle, boolean canAdjust, boolean confirmationVerified) {}
    public record Plan(long disputeId, Status before, ErrandTask task, Cancellation cancellation,
                       String opinion, String reason, String confirmationRef) {
        public String eventId() { return "dispute:" + disputeId + ":RESOLVED"; }
    }

    public static Plan decide(ErrandTask task, Snapshot dispute, Cancellation request,
                              Command command, Authority auth, Instant now) {
        if (!auth.canHandle()) throw new Rejected(Error.PERMISSION_DENIED);
        if (task.id() != dispute.taskId() || task.acceptorId() == null)
            throw new Rejected(Error.RESOURCE_UNAVAILABLE);
        if (command.action() == null || blank(command.opinion()) ||
                command.expectedMessageCount() < 1 || command.expectedVersion() < 1)
            throw new Rejected(Error.INVALID_INPUT);
        boolean adjust = command.action() == Action.COMPLETE;
        if (adjust && !auth.canAdjust()) throw new Rejected(Error.PERMISSION_DENIED);
        if (adjust && (blank(command.reason()) || blank(command.confirmationRef())))
            throw new Rejected(Error.INVALID_INPUT);
        if (!dispute.pending() || command.expectedVersion() != task.version()
                || command.expectedMessageCount() != dispute.messageCount()
                || (adjust && (task.status() != Status.AWAITING_CONFIRMATION || !auth.confirmationVerified())))
            throw new Rejected(Error.DISPUTE_CONFLICT);
        if (request != null) request.verifyTask(task);
        return new Plan(dispute.id(), task.status(), adjust ? task.advance(Status.COMPLETED) : task,
                request == null ? null : request.closeForResolution(now), command.opinion(),
                adjust ? command.reason() : command.opinion(), adjust ? command.confirmationRef() : null);
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }
}
