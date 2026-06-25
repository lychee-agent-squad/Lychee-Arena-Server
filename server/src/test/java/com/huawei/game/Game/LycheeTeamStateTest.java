package com.huawei.game.Game;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LycheeTeamStateTest {
    @Test
    void goodFruitZeroResetsFreshnessToZero() {
        LycheeTeamState state = new LycheeTeamState();
        state.setFreshness(73.25D);

        state.setGoodFruit(0);

        assertThat(state.getGoodFruit()).isZero();
        assertThat(state.getFreshness()).isZero();
    }
}
