package community.pet;

import community.common.ApiException;
import community.pet.domain.Pet;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.util.function.Supplier;

import static org.springframework.transaction.TransactionDefinition.*;

@Service
public class PetService {
    public record Initialization(boolean created, Pet.View pet) {}
    public record CheckIn(LocalDate businessDate, boolean duplicate, long growthDelta, Pet.View pet) {}

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(PetService.class);
    private final PetRepository pets;
    private final Clock clock;
    private final String initialRule;
    private final TransactionTemplate read;
    private final TransactionTemplate write;

    PetService(PetRepository pets, Clock clock, PlatformTransactionManager manager,
               @Value("${app.pet.initial-rule}") String initialRule) {
        this.pets = pets;
        this.clock = clock;
        this.initialRule = initialRule;
        read = new TransactionTemplate(manager);
        read.setPropagationBehavior(PROPAGATION_REQUIRES_NEW);
        read.setReadOnly(true);
        read.setIsolationLevel(ISOLATION_REPEATABLE_READ);
        write = new TransactionTemplate(manager);
        write.setPropagationBehavior(PROPAGATION_REQUIRES_NEW);
        write.setIsolationLevel(ISOLATION_READ_COMMITTED);
    }

    public Pet.View get(long actor) {
        var entry = new Pet.Entry(actor, clock.instant());
        return guarded(() -> read.execute(tx -> {
            Pet pet = pets.find(actor, false).orElseThrow(() ->
                    new ApiException(404, "PET_NOT_FOUND", "尚未领养宠物"));
            return snapshot(pet, entry);
        }));
    }

    public Initialization ensure(long actor) {
        var entry = new Pet.Entry(actor, clock.instant());
        return guarded(() -> {
            try {
                return write.execute(tx -> {
                    var saved = pets.find(actor, true);
                    if (saved.isPresent()) return new Initialization(false, snapshot(saved.get(), entry));
                    var rule = pets.loadRule(initialRule);
                    pets.create(entry, rule.version());
                    Pet pet = pets.find(actor, false).orElseThrow(PetService::unavailable);
                    return new Initialization(true, pet.view(rule, false));
                });
            } catch (DuplicateKeyException | TransactionSystemException uncertain) {
                // 原事务已结束。只回查，不覆盖另一个窗口已经累积的成长值。
                return read.execute(tx -> new Initialization(false,
                        snapshot(pets.find(actor, false).orElseThrow(PetService::unavailable), entry)));
            }
        });
    }

    public CheckIn checkIn(long actor) {
        // 排队等锁前固定业务日期，回查也沿用这一次请求的日期。
        var entry = new Pet.Entry(actor, clock.instant());
        return guarded(() -> {
            try {
                return write.execute(tx -> {
                    Pet pet = pets.find(actor, true).orElseThrow(() ->
                            new ApiException(409, "PET_NOT_INITIALIZED", "请先进入宠物页面"));
                    var plan = pet.checkIn(entry, pets.loadRule(pet.ruleVersion()), pets.reward(pet.keyFor(entry)));
                    plan.insert().ifPresent(reward -> pets.apply(pet, entry, reward));
                    return new CheckIn(entry.day(), plan.duplicate(), plan.growthDelta(), plan.view());
                });
            } catch (DuplicateKeyException | TransactionSystemException uncertain) {
                return read.execute(tx -> {
                    Pet pet = pets.find(actor, false).orElseThrow(PetService::unavailable);
                    var view = snapshot(pet, entry);
                    if (!view.checkedInToday()) throw unavailable();
                    return new CheckIn(entry.day(), true, 0, view);
                });
            }
        });
    }

    private Pet.View snapshot(Pet pet, Pet.Entry entry) {
        return pet.view(pets.loadRule(pet.ruleVersion()), pets.reward(pet.keyFor(entry)).isPresent());
    }

    private static <T> T guarded(Supplier<T> action) {
        try {
            return action.get();
        } catch (DataAccessException | TransactionException | IllegalStateException |
                 IllegalArgumentException | ArithmeticException failure) {
            LOG.warn("Pet operation failed ({})", failure.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private static ApiException unavailable() {
        return new ApiException(503, "SERVICE_UNAVAILABLE", "暂时无法确认宠物进度，请刷新后重试");
    }
}
