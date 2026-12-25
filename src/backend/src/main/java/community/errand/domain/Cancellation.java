package community.errand.domain;

import java.time.Instant;
import java.util.Objects;
import community.errand.domain.ErrandTask.Error;
import community.errand.domain.ErrandTask.Rejected;

/** 调用方先锁任务及相关申请。 */
public record Cancellation(long id, long taskId, long requesterId, Instant expiresAt, State state) {
    public enum State { PENDING, APPROVED, REJECTED, WITHDRAWN, TIMED_OUT, CLOSED }
    public enum Action { APPROVE, REJECT, WITHDRAW }
    public record Outcome(ErrandTask task, Cancellation request, boolean changed, boolean late) {}

    public Cancellation {
        Objects.requireNonNull(state);
        Objects.requireNonNull(expiresAt);
        if (id <= 0 || taskId <= 0 || requesterId <= 0) throw new IllegalArgumentException("编号无效");
    }

    void verifyTask(ErrandTask task) {
        if (task.id() != taskId || task.acceptorId() == null || !task.participates(requesterId)) {
            throw new Rejected(Error.RESOURCE_UNAVAILABLE);
        }
    }

    public Cancellation expire(Instant now) {
        return state == State.PENDING && !now.isBefore(expiresAt) ? withState(State.TIMED_OUT) : this;
    }

    public Outcome respond(ErrandTask task, long actor, Action action, Instant now) {
        verifyTask(task);
        task.requireParticipant(actor);
        if (action == null) throw new Rejected(Error.INVALID_INPUT);
        if ((actor == requesterId) != (action == Action.WITHDRAW)) throw new Rejected(Error.FORBIDDEN);
        State target = switch (action) {
            case APPROVE -> State.APPROVED;
            case REJECT -> State.REJECTED;
            case WITHDRAW -> State.WITHDRAWN;
        };
        if (state == target && action != Action.WITHDRAW) return new Outcome(task, this, false, false);
        if (state != State.PENDING) throw new Rejected(Error.CANCELLATION_CLOSED);
        // 首次发现迟到时须先持久化超时，再由控制器返回 409。
        if (!now.isBefore(expiresAt)) return new Outcome(task, expire(now), true, true);
        if (!task.inProgress()) throw new Rejected(Error.TASK_STATE_CONFLICT);
        ErrandTask result = action == Action.APPROVE ? task.advance(ErrandTask.Status.CANCELLED) : task;
        return new Outcome(result, withState(target), true, false);
    }

    Cancellation closeForResolution(Instant now) {
        if (state != State.PENDING) return this;
        return now.isBefore(expiresAt) ? withState(State.CLOSED) : expire(now);
    }

    private Cancellation withState(State next) {
        return new Cancellation(id, taskId, requesterId, expiresAt, next);
    }
}
