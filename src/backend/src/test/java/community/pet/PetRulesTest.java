package community.pet;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import community.pet.domain.GrowthRule;
import community.pet.domain.GrowthRule.Stage;
import community.pet.domain.Pet;
import community.pet.domain.Pet.Entry;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PetRulesTest {
    private static GrowthRule sample() {
        return new GrowthRule("demo-1", 5, "每日首次签到增加5点",
                List.of(new Stage("幼年", 0), new Stage("成长", 10), new Stage("成熟", 20)));
    }

    @Test
    void rulesAreImmutableAndRequirePositiveRewardsAndOrderedThresholds() {
        var stages = new ArrayList<>(List.of(new Stage("幼年", 0), new Stage("成长", 10), new Stage("成熟", 20)));
        var rule = new GrowthRule("demo-1", 5, "每日首次签到增加5点", stages);
        stages.clear();
        assertTrue(rule.stages().size() == 3);
        var invalid = IllegalArgumentException.class;
        assertThrows(invalid, () -> new GrowthRule("x", 0, "x", rule.stages()));
        assertThrows(invalid, () -> new GrowthRule("x", 1, "x", List.of()));
        assertThrows(invalid, () -> new GrowthRule("x", 1, "x", List.of(new Stage("a", 1))));
        assertThrows(invalid, () -> new GrowthRule("x", 1, "x", List.of(new Stage("a", 0), new Stage("b", 0))));
        assertThrows(invalid, () -> new GrowthRule("x", 1, "x",
                List.of(new Stage("a", 0), new Stage("b", 9), new Stage("c", 8))));
    }

    @Test
    void stageThresholdsAreInclusive() {
        var rule = sample();
        long[] values = {0, 9, 10, 11, 19, 20, 21};
        String[] expected = {"幼年", "幼年", "成长", "成长", "成长", "成熟", "成熟"};
        for (int i = 0; i < values.length; i++) assertTrue(rule.stageFor(values[i]).name().equals(expected[i]));
    }

    @Test
    void dailyRewardIsBoundToAccountDateAndVersion() {
        var rule = sample();
        var invalid = IllegalArgumentException.class;
        var nextRule = new GrowthRule("demo-2", 8, "每日首次签到增加8点",
                List.of(new Stage("初生", 0), new Stage("活跃", 8), new Stage("稳定", 16)));
        Pet pet = Pet.initialize(81, 1, rule);
        assertTrue(pet.growthValue() == 0 && !pet.view(rule, false).checkedInToday());
        var before = new Entry(1, Instant.parse("2026-12-24T15:59:59Z"));
        var after = new Entry(1, before.enteredAt().plusSeconds(1));
        assertTrue(before.day().equals(LocalDate.of(2026, 12, 24)));
        assertTrue(after.day().equals(LocalDate.of(2026, 12, 25)));
        var first = pet.checkIn(before, rule, Optional.empty());
        assertTrue(first.growthDelta() == 5 && !first.duplicate() && first.view().checkedInToday());
        assertTrue(first.insert().orElseThrow().key().equals(pet.keyFor(before)));
        assertTrue(first.view().growthValue() == 5 && first.view().stage().equals("幼年"));
        assertTrue(pet.growthValue() == 0);
        var duplicate = first.updated().checkIn(before, rule, first.insert());
        assertTrue(duplicate.duplicate() && duplicate.growthDelta() == 0 && duplicate.insert().isEmpty());
        assertTrue(duplicate.updated().equals(first.updated()) && duplicate.view().dailyGrowth() == 5);
        var second = duplicate.updated().checkIn(after, rule, Optional.empty());
        assertTrue(second.updated().growthValue() == 10 && second.view().stage().equals("成长"));
        var reverse = pet.checkIn(after, rule, Optional.empty()).updated().checkIn(before, rule, Optional.empty());
        assertTrue(reverse.updated().equals(second.updated()) && reverse.businessDate().equals(before.day()));
        assertThrows(IllegalStateException.class, () -> first.updated().checkIn(after, rule, first.insert()));
        assertThrows(invalid, () -> pet.keyFor(new Entry(2, before.enteredAt())));
        assertThrows(invalid, () -> pet.checkIn(after, nextRule, Optional.empty()));
        var other = Pet.initialize(82, 2, nextRule);
        var otherPlan = other.checkIn(new Entry(2, before.enteredAt()), nextRule, Optional.empty());
        assertTrue(otherPlan.growthDelta() == 8 && otherPlan.view().stage().equals("活跃"));
        var grown = new Pet(81, 1, 20, rule.version()).checkIn(after, rule, Optional.empty());
        assertTrue(grown.view().growthValue() == 25 && grown.view().stage().equals("成熟"));
        assertThrows(ArithmeticException.class, () -> new Pet(81, 1, Long.MAX_VALUE, rule.version())
                .checkIn(before, rule, Optional.empty()));
    }
}
