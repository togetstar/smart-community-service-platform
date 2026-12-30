package community.pet.domain;

import java.util.List;

/** 已发布的规则不可变。阶段由仓储按 stage_order 升序传入。 */
public record GrowthRule(String version, long dailyGrowth, String description, List<Stage> stages) {
    public record Stage(String name, long minimumGrowth) {
        public Stage {
            if (name == null || name.isBlank() || minimumGrowth < 0)
                throw new IllegalArgumentException("无效阶段");
        }
    }

    public GrowthRule {
        if (version == null || version.isBlank() || dailyGrowth <= 0
                || description == null || description.isBlank())
            throw new IllegalArgumentException("无效成长规则");
        stages = List.copyOf(stages);
        if (stages.isEmpty() || stages.get(0).minimumGrowth() != 0)
            throw new IllegalArgumentException("首个阈值必须为零");
        for (int i = 1; i < stages.size(); i++) {
            if (stages.get(i).minimumGrowth() <= stages.get(i - 1).minimumGrowth())
                throw new IllegalArgumentException("阈值必须严格递增");
        }
    }

    public Stage stageFor(long growth) {
        if (growth < 0) throw new IllegalArgumentException("成长值不能为负");
        Stage current = stages.get(0);
        for (Stage stage : stages) {
            if (growth < stage.minimumGrowth()) break;
            current = stage;
        }
        return current;
    }
}
