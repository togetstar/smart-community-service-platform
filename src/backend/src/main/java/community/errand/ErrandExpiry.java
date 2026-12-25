package community.errand;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name="spring.flyway.enabled",matchIfMissing=true)
class ErrandExpiry {
    private final CancellationService service;
    ErrandExpiry(CancellationService service) { this.service=service; }

    @Scheduled(initialDelay=60000, fixedDelay=60000)
    public void sweep() { service.sweep(); }
}
