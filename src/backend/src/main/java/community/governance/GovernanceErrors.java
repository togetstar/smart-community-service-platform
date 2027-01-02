package community.governance;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestControllerAdvice(assignableTypes={ReportController.class,ManagementController.class,AnonymousTraceController.class})
class GovernanceErrors {
    @ExceptionHandler({org.springframework.dao.DataAccessException.class,org.springframework.transaction.TransactionException.class})
    ResponseEntity<?> unavailable(RuntimeException error) {
        org.slf4j.LoggerFactory.getLogger(getClass()).error("Governance transaction failed",error);
        return ResponseEntity.status(503).body(Map.of("code","SERVICE_UNAVAILABLE","message","操作未完成，请稍后重试"));
    }
}
