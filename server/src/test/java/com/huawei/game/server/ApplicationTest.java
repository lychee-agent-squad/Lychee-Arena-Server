package com.huawei.game.server;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicationTest {
    @Test
    void defaultOutputDirectoryMatchesRuntimeLayout() {
        assertThat(Application.DEFAULT_OUTPUT_DIRECTORY).isEqualTo("match_outputs");
    }

    @Test
    void playerNumberMustBeExactlyTwo() {
        assertThat(Application.requireTwoPlayers("2")).isEqualTo("2");
        assertThatThrownBy(() -> Application.requireTwoPlayers("1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exactly 2");
        assertThatThrownBy(() -> Application.requireTwoPlayers("3"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exactly 2");
    }
}
