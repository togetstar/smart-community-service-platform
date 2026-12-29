package community.pet;

import community.pet.domain.GrowthRule;
import community.pet.domain.Pet;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Optional;

@Repository
class PetRepository {
    private final JdbcClient db;

    PetRepository(JdbcClient db) { this.db = db; }

    Optional<Pet> find(long userId, boolean lock) {
        String sql = "SELECT id, user_id, growth_value, rule_version FROM pet WHERE user_id = :user";
        return db.sql(lock ? sql + " FOR UPDATE" : sql).param("user", userId)
                .query((rs, row) -> new Pet(rs.getLong("id"), rs.getLong("user_id"),
                        rs.getLong("growth_value"), rs.getString("rule_version"))).optional();
    }

    void create(Pet.Entry entry, String version) {
        db.sql("""
                INSERT INTO pet(user_id, growth_value, rule_version, created_at)
                VALUES (:user, 0, :version, :now)
                """).param("user", entry.actorId()).param("version", version)
                .param("now", Timestamp.from(entry.enteredAt())).update();
    }

    GrowthRule loadRule(String version) {
        var stages = db.sql("""
                SELECT name, minimum_growth FROM growth_stage
                WHERE rule_version = :version ORDER BY stage_order
                """).param("version", version)
                .query((rs, row) -> new GrowthRule.Stage(rs.getString(1), rs.getLong(2))).list();
        return db.sql("SELECT daily_growth, description FROM growth_rule WHERE rule_version = :version")
                .param("version", version)
                .query((rs, row) -> new GrowthRule(version, rs.getLong(1), rs.getString(2), stages))
                .single();
    }

    Optional<Pet.Reward> reward(Pet.RecordKey key) {
        return db.sql("""
                SELECT growth_delta, rule_version FROM check_in_record
                WHERE pet_id = :pet AND business_date = :day
                """).param("pet", key.petId()).param("day", key.businessDate())
                .query((rs, row) -> new Pet.Reward(key, rs.getLong(1), rs.getString(2))).optional();
    }

    void apply(Pet pet, Pet.Entry entry, Pet.Reward reward) {
        int inserted = db.sql("""
                INSERT INTO check_in_record(pet_id, business_date, growth_delta, rule_version, created_at)
                VALUES (:pet, :day, :delta, :version, :now)
                """).param("pet", pet.id()).param("day", entry.day()).param("delta", reward.growthDelta())
                .param("version", reward.ruleVersion()).param("now", Timestamp.from(entry.enteredAt())).update();
        int changed = db.sql("""
                UPDATE pet SET growth_value = growth_value + :delta
                WHERE id = :pet AND user_id = :user AND growth_value = :old AND rule_version = :version
                """).param("delta", reward.growthDelta()).param("pet", pet.id()).param("user", entry.actorId())
                .param("old", pet.growthValue()).param("version", reward.ruleVersion()).update();
        if (inserted != 1 || changed != 1) throw new IllegalStateException("签到记录与宠物进度未同步");
    }
}
