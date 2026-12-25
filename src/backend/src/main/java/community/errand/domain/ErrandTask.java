package community.errand.domain;

import java.time.Instant;
import java.util.Objects;

/** 仅处理锁内读取的任务快照。持久化方负责条件更新和同事务通知。 */
public record ErrandTask(long id, long publisherId, Long acceptorId, Instant deadline,
                         Status status, long version) {
    public enum Status { OPEN, ACCEPTED, AWAITING_CONFIRMATION, COMPLETED, CANCELLED, EXPIRED }
    public enum Error {
        INVALID_INPUT, SELF_ACCEPT, RESOURCE_UNAVAILABLE, FORBIDDEN, PERMISSION_DENIED,
        TASK_STATE_CONFLICT, CANCELLATION_PENDING, CANCELLATION_CLOSED, DISPUTE_CONFLICT
    }
    public static final class Rejected extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final Error code;
        public Rejected(Error code) { super(code.name()); this.code = code; }
        public Error code() { return code; }
    }
    public ErrandTask {
        Objects.requireNonNull(status);
        Objects.requireNonNull(deadline);
        if (id <= 0 || publisherId <= 0 || version <= 0
                || (acceptorId != null && (acceptorId <= 0 || acceptorId == publisherId))) {
            throw new IllegalArgumentException("无效任务或参与人");
        }
        if (status != Status.CANCELLED
                && ((status == Status.OPEN || status == Status.EXPIRED) != (acceptorId == null))) {
            throw new IllegalArgumentException("任务状态与接单人不一致");
        }
    }

    public boolean participates(long user) {
        return user == publisherId || (acceptorId != null && user == acceptorId);
    }

    public void requireParticipant(long user) {
        if (!participates(user)) throw new Rejected(Error.RESOURCE_UNAVAILABLE);
    }

    public ErrandTask accept(long actor, Instant now) {
        if (actor == publisherId) throw new Rejected(Error.SELF_ACCEPT);
        if (acceptorId != null && actor == acceptorId) return this;
        if (status != Status.OPEN || !now.isBefore(deadline)) throw new Rejected(Error.TASK_STATE_CONFLICT);
        return new ErrandTask(id, publisherId, actor, deadline, Status.ACCEPTED, version + 1);
    }

    public ErrandTask expire(Instant now) {
        return status == Status.OPEN && !now.isBefore(deadline) ? advance(Status.EXPIRED) : this;
    }

    public ErrandTask cancelOpen(long actor, Instant now) {
        requireParticipant(actor);
        if (status != Status.OPEN || !now.isBefore(deadline)) throw new Rejected(Error.TASK_STATE_CONFLICT);
        return advance(Status.CANCELLED);
    }

    public ErrandTask submit(long actor, Cancellation pending) {
        requireParticipant(actor);
        if (acceptorId == null || actor != acceptorId) throw new Rejected(Error.FORBIDDEN);
        return progress(Status.ACCEPTED, Status.AWAITING_CONFIRMATION, pending);
    }

    public ErrandTask confirm(long actor, Cancellation pending) {
        requireParticipant(actor);
        if (actor != publisherId) throw new Rejected(Error.FORBIDDEN);
        return progress(Status.AWAITING_CONFIRMATION, Status.COMPLETED, pending);
    }

    private ErrandTask progress(Status required, Status next, Cancellation pending) {
        if (status != required) throw new Rejected(Error.TASK_STATE_CONFLICT);
        if (pending != null) {
            pending.verifyTask(this);
            if (pending.state() == Cancellation.State.PENDING) throw new Rejected(Error.CANCELLATION_PENDING);
        }
        return advance(next);
    }

    public boolean inProgress() {
        return status == Status.ACCEPTED || status == Status.AWAITING_CONFIRMATION;
    }

    ErrandTask advance(Status next) {
        return new ErrandTask(id, publisherId, acceptorId, deadline, next, version + 1);
    }
}
