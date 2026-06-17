package com.huawei.game.server;

import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.Option;
import org.apache.commons.cli.Options;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicationTest {
    @Test
    void defaultOutputDirectoryMatchesRuntimeLayout() {
        assertThat(Application.DEFAULT_OUTPUT_DIRECTORY).isEqualTo(".");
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

    @Test
    void shortMapOptionOverridesGameMapPath() throws Exception {
        assertMapOverride("-m", "/opt/lychee/maps/map_config.json");
    }

    @Test
    void longMapOptionOverridesGameMapPath() throws Exception {
        assertMapOverride("--map", "/opt/lychee/maps/map_config_medium.json");
    }

    @Test
    void missingMapOptionKeepsExistingGameMapPath() throws Exception {
        String previous = System.getProperty("game.map.path");
        System.setProperty("game.map.path", "classpath:maps/map_config.json");
        try {
            Application.applyMapPathOverride(parseMapArgs());
            assertThat(System.getProperty("game.map.path")).isEqualTo("classpath:maps/map_config.json");
        } finally {
            restoreGameMapPath(previous);
        }
    }

    private void assertMapOverride(String option, String mapPath) throws Exception {
        String previous = System.getProperty("game.map.path");
        try {
            Application.applyMapPathOverride(parseMapArgs(option, mapPath));
            assertThat(System.getProperty("game.map.path")).isEqualTo(mapPath);
        } finally {
            restoreGameMapPath(previous);
        }
    }

    private CommandLine parseMapArgs(String... args) throws Exception {
        Options options = new Options();
        options.addOption(Option.builder().option("m").longOpt("map").hasArg(true).build());
        return new DefaultParser().parse(options, args);
    }

    private void restoreGameMapPath(String previous) {
        if (previous == null) {
            System.clearProperty("game.map.path");
            return;
        }
        System.setProperty("game.map.path", previous);
    }
}
