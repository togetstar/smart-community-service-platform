import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import pet.domain.GrowthRule;
import pet.domain.GrowthRule.Stage;
import pet.domain.Pet;
import pet.domain.Pet.Entry;

public class PetRulesTest {
    static int checks;
    static void check(boolean ok) {
        if (!ok) throw new AssertionError("failed check " + (checks + 1));
        checks++;
    }
    static void fails(Class<? extends RuntimeException> type, Runnable fn) {
        try { fn.run(); }
        catch (RuntimeException e) { check(type.isInstance(e)); return; }
        throw new AssertionError("expected " + type.getName());
    }
    public static void main(String[] args) {
        var stages = new ArrayList<>(List.of(new Stage("幼年", 0), new Stage("成长", 10), new Stage("成熟", 20)));
        var rule = new GrowthRule("demo-1", 5, "每日首次签到增加5点", stages);
        var nextRule = new GrowthRule("demo-2", 8, "每日首次签到增加8点",
                List.of(new Stage("初生", 0), new Stage("活跃", 8), new Stage("稳定", 16)));
        stages.clear();
        check(rule.stages().size() == 3);
        var invalid = IllegalArgumentException.class;
        fails(invalid, () -> new GrowthRule("x", 0, "x", rule.stages()));
        fails(invalid, () -> new GrowthRule("x", 1, "x", List.of()));
        fails(invalid, () -> new GrowthRule("x", 1, "x", List.of(new Stage("a", 1))));
        fails(invalid, () -> new GrowthRule("x", 1, "x", List.of(new Stage("a", 0), new Stage("b", 0))));
        fails(invalid, () -> new GrowthRule("x", 1, "x",
                List.of(new Stage("a", 0), new Stage("b", 9), new Stage("c", 8))));
        long[] values = {0, 9, 10, 11, 19, 20, 21};
        String[] expected = {"幼年", "幼年", "成长", "成长", "成长", "成熟", "成熟"};
        for (int i = 0; i < values.length; i++) check(rule.stageFor(values[i]).name().equals(expected[i]));

        Pet pet = Pet.initialize(81, 1, rule);
        check(pet.growthValue() == 0 && !pet.view(rule, false).checkedInToday());
        var before = new Entry(1, Instant.parse("2026-12-24T15:59:59Z"));
        var after = new Entry(1, before.enteredAt().plusSeconds(1));
        check(before.day().equals(LocalDate.of(2026, 12, 24)));
        check(after.day().equals(LocalDate.of(2026, 12, 25)));
        var first = pet.checkIn(before, rule, Optional.empty());
        check(first.growthDelta() == 5 && !first.duplicate() && first.view().checkedInToday());
        check(first.insert().orElseThrow().key().equals(pet.keyFor(before)));
        check(first.view().growthValue() == 5 && first.view().stage().equals("幼年"));
        check(pet.growthValue() == 0);
        var duplicate = first.updated().checkIn(before, rule, first.insert());
        check(duplicate.duplicate() && duplicate.growthDelta() == 0 && duplicate.insert().isEmpty());
        check(duplicate.updated().equals(first.updated()) && duplicate.view().dailyGrowth() == 5);
        var second = duplicate.updated().checkIn(after, rule, Optional.empty());
        check(second.updated().growthValue() == 10 && second.view().stage().equals("成长"));
        var reverse = pet.checkIn(after, rule, Optional.empty()).updated().checkIn(before, rule, Optional.empty());
        check(reverse.updated().equals(second.updated()) && reverse.businessDate().equals(before.day()));
        fails(IllegalStateException.class, () -> first.updated().checkIn(after, rule, first.insert()));
        fails(invalid, () -> pet.keyFor(new Entry(2, before.enteredAt())));
        fails(invalid, () -> pet.checkIn(after, nextRule, Optional.empty()));
        var other = Pet.initialize(82, 2, nextRule);
        var otherPlan = other.checkIn(new Entry(2, before.enteredAt()), nextRule, Optional.empty());
        check(otherPlan.growthDelta() == 8 && otherPlan.view().stage().equals("活跃"));
        var grown = new Pet(81, 1, 20, rule.version()).checkIn(after, rule, Optional.empty());
        check(grown.view().growthValue() == 25 && grown.view().stage().equals("成熟"));
        fails(ArithmeticException.class, () -> new Pet(81, 1, Long.MAX_VALUE, rule.version())
                .checkIn(before, rule, Optional.empty()));
        System.out.println("M8 checks passed: " + checks);
    }
}
