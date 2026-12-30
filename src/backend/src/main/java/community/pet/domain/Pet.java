package community.pet.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;

public record Pet(long id, long userId, long growthValue, String ruleVersion) {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    public Pet {
        if (id <= 0 || userId <= 0 || growthValue < 0 || ruleVersion == null || ruleVersion.isBlank())
            throw new IllegalArgumentException("无效宠物快照");
    }

    // 只在首次插入成功并分配持久化 ID 后使用。
    public static Pet initialize(long id, long userId, GrowthRule initial) {
        return new Pet(id, userId, 0, initial.version());
    }

    /** 服务端进入业务时构造一次。等待锁及内部重试复用同一实例。 */
    public record Entry(long actorId, Instant enteredAt) {
        public Entry {
            if (actorId <= 0) throw new IllegalArgumentException("无效用户");
            Objects.requireNonNull(enteredAt);
        }
        public LocalDate day() { return enteredAt.atZone(SHANGHAI).toLocalDate(); }
    }

    public record RecordKey(long petId, LocalDate businessDate) {}
    public record Reward(RecordKey key, long growthDelta, String ruleVersion) {}
    public record View(String id, long growthValue, String stage, String ruleVersion,
                       String ruleDescription, long dailyGrowth, boolean checkedInToday) {}
    public record Plan(Pet updated, LocalDate businessDate, Optional<Reward> insert, View view) {
        public boolean duplicate() { return insert.isEmpty(); }
        public long growthDelta() { return insert.map(Reward::growthDelta).orElse(0L); }
    }

    public RecordKey keyFor(Entry entry) {
        if (entry.actorId() != userId) throw new IllegalArgumentException("账号与宠物不匹配");
        return new RecordKey(id, entry.day());
    }

    public View view(GrowthRule rule, boolean checkedInToday) {
        requireBoundRule(rule);
        return new View(Long.toString(id), growthValue, rule.stageFor(growthValue).name(),
                ruleVersion, rule.description(), rule.dailyGrowth(), checkedInToday);
    }

    /** existing 必须来自事务内按 keyFor(entry) 查到的当日记录。 */
    public Plan checkIn(Entry entry, GrowthRule rule, Optional<Reward> existing) {
        RecordKey key = keyFor(entry);
        requireBoundRule(rule);
        if (existing.isPresent()) {
            Reward saved = existing.get();
            if (!key.equals(saved.key()) || !ruleVersion.equals(saved.ruleVersion())
                    || saved.growthDelta() != rule.dailyGrowth() || growthValue < saved.growthDelta())
                throw new IllegalStateException("签到明细与宠物快照不一致");
            return new Plan(this, entry.day(), Optional.empty(), view(rule, true));
        }
        long nextValue = Math.addExact(growthValue, rule.dailyGrowth());
        Pet next = new Pet(id, userId, nextValue, ruleVersion);
        Reward reward = new Reward(key, rule.dailyGrowth(), ruleVersion);
        return new Plan(next, entry.day(), Optional.of(reward), next.view(rule, true));
    }

    private void requireBoundRule(GrowthRule rule) {
        if (!ruleVersion.equals(rule.version()))
            throw new IllegalArgumentException("禁止用默认新版本替换已绑定规则");
    }
}
