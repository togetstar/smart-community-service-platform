package community.governance;

import java.sql.SQLException;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Component
final class ConflictTransactions {
    private final TransactionTemplate write;
    private final TransactionTemplate read;

    ConflictTransactions(PlatformTransactionManager manager) {
        write=new TransactionTemplate(manager);
        read=new TransactionTemplate(manager);
        write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        read.setReadOnly(true);
    }

    // 两个入口均挂起外层事务，写事务回滚并释放连接后才启动只读事务。
    <T> T execute(Supplier<T> create, Function<DataAccessException,T> verify) {
        try {
            return write.execute(status -> create.get());
        } catch (InsertConflict conflict) {
            return read.execute(status -> verify.apply(conflict.failure));
        } catch (PessimisticLockingFailureException failure) {
            if (!(failure.getMostSpecificCause() instanceof SQLException sql)
                    || sql.getErrorCode()!=1213) throw failure;
            return read.execute(status -> verify.apply(failure));
        }
    }

    // 只包装目标表的插入冲突。审计或通知写入失败应直接回滚并返回 503。
    long insert(LongSupplier operation) {
        try {
            return operation.getAsLong();
        } catch (DuplicateKeyException duplicate) {
            throw new InsertConflict(duplicate);
        }
    }

    private static final class InsertConflict extends RuntimeException {
        final DuplicateKeyException failure;
        InsertConflict(DuplicateKeyException failure) {
            super(failure);
            this.failure=failure;
        }
    }
}
