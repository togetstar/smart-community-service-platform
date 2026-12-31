package community.governance;

import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class ConflictTransactionsTest {
    private final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);
    private final ConflictTransactions transactions=new ConflictTransactions(manager);

    @Test
    void deadlockRollsBackBeforeStartingIndependentRead() {
        var write=mock(TransactionStatus.class);
        var read=mock(TransactionStatus.class);
        when(manager.getTransaction(any())).thenReturn(write,read);
        var deadlock=new CannotAcquireLockException("deadlock",new SQLException("deadlock","40001",1213));
        String result=transactions.execute(()->{ throw deadlock; }, failure->{
            assertThat(failure).isSameAs(deadlock);
            verify(manager).rollback(write);
            return "verified";
        });
        assertThat(result).isEqualTo("verified");
        var order=inOrder(manager);
        order.verify(manager).rollback(write);
        order.verify(manager).getTransaction(argThat(tx->tx.isReadOnly()
                && tx.getPropagationBehavior()==TransactionDefinition.PROPAGATION_REQUIRES_NEW));
        order.verify(manager).commit(read);
    }

    @Test
    void timeoutAndUnrelatedDuplicatesBypassConflictRecovery() {
        var timeout=new CannotAcquireLockException("timeout",new SQLException("timeout","HY000",1205));
        var duplicate=new DuplicateKeyException("audit");
        for (var error:java.util.List.of(timeout,duplicate)) {
            assertThatThrownBy(()->transactions.execute(()->{ throw error; }, failure->"unexpected"))
                    .isSameAs(error);
        }
        verify(manager,times(2)).getTransaction(any());
    }
}
