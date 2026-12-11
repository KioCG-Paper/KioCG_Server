package com.kiocg.world.level.levelgen.structure.templatesystem;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleTestType;

public class RandomMatchTest extends RuleTest {
    public static final MapCodec<RandomMatchTest> CODEC = RecordCodecBuilder.mapCodec(
        i -> i.group(
                RuleTest.CODEC.fieldOf("rule").forGetter(t -> t.rule),
                Codec.FLOAT.fieldOf("probability").forGetter(t -> t.probability)
            )
            .apply(i, RandomMatchTest::new)
    );
    private final RuleTest rule;
    private final float probability;

    public RandomMatchTest(final RuleTest rule, final float probability) {
        this.rule = rule;
        this.probability = probability;
    }

    @Override
    public boolean test(final BlockState blockState, final BlockPos pos, final RandomSource random) {
        return this.rule.test(blockState, pos, random) && random.nextFloat() < this.probability;
    }

    @Override
    protected RuleTestType<?> getType() {
        return RuleTestType.KIOCG_RANDOM_MATCH_TEST;
    }
}
