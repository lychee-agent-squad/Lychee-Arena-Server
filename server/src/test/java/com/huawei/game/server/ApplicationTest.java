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

    @Test
    void localOpponentOptionOverridesLocalOpponentMode() throws Exception {
        String previous = System.getProperty("game.localOpponent");
        try {
            Application.applyLocalOpponentOverride(parseLocalOpponentArgs("--local-opponent", "baseline"));

            assertThat(System.getProperty("game.localOpponent")).isEqualTo("baseline");
        } finally {
            restoreProperty("game.localOpponent", previous);
        }
    }

    @Test
    void invalidLocalOpponentModeIsRejected() throws Exception {
        assertThatThrownBy(() -> Application.applyLocalOpponentOverride(
                parseLocalOpponentArgs("--local-opponent", "aggressive")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("local-opponent");
    }

    @Test
    void localOpponentClientModeLivesInClientPackage() throws Exception {
        assertThat(Class.forName("com.huawei.game.client.LocalOpponentMode").getPackage().getName())
                .isEqualTo("com.huawei.game.client");
    }

    @Test
    void startupModeClientDebugEnablesClearModeWithoutChangingLocalOpponent() throws Exception {
        String previousMode = System.getProperty("game.startupMode");
        String previousVisibility = System.getProperty("game.debugVisibility");
        String previousLocalOpponent = System.getProperty("game.localOpponent");
        try {
            System.clearProperty("game.localOpponent");

            Application.applyStartupModeOverride(parseRuntimeArgs("--mode", "client-debug"));

            assertThat(System.getProperty("game.startupMode")).isEqualTo("client-debug");
            assertThat(System.getProperty("game.debugVisibility")).isEqualTo("summary");
            assertThat(System.getProperty("game.localOpponent")).isNull();
        } finally {
            restoreProperty("game.startupMode", previousMode);
            restoreProperty("game.debugVisibility", previousVisibility);
            restoreProperty("game.localOpponent", previousLocalOpponent);
        }
    }

    @Test
    void debugVisibilityOptionConfiguresVisibilityLevelAndLegacyViewRangeFlag() throws Exception {
        String previousVisibility = System.getProperty("game.debugVisibility");
        String previousViewRange = System.getProperty("game.debugWithViewRange");
        try {
            Application.applyDebugVisibilityOverride(parseRuntimeArgs("--debug-visibility", "full"));

            assertThat(System.getProperty("game.debugVisibility")).isEqualTo("full");
            assertThat(System.getProperty("game.debugWithViewRange")).isEqualTo("true");
        } finally {
            restoreProperty("game.debugVisibility", previousVisibility);
            restoreProperty("game.debugWithViewRange", previousViewRange);
        }
    }

    @Test
    void legacyDebugViewSelfAndMatchIdOptionsAreAcceptedForClientDebugStartup() throws Exception {
        String previousVisibility = System.getProperty("game.debugVisibility");
        String previousViewRange = System.getProperty("game.debugWithViewRange");
        String previousMatchId = System.getProperty("game.matchId");
        try {
            CommandLine cmd = new DefaultParser().parse(Application.buildOptions(),
                    new String[]{"--mode=client-debug", "--debug-view=self", "--seed=20260618",
                            "--match-id=debug-001"});

            Application.applyDebugVisibilityOverride(cmd);
            Application.applyMatchIdOverride(cmd);

            assertThat(System.getProperty("game.debugVisibility")).isEqualTo("summary");
            assertThat(System.getProperty("game.debugWithViewRange")).isEqualTo("false");
            assertThat(System.getProperty("game.matchId")).isEqualTo("debug-001");
        } finally {
            restoreProperty("game.debugVisibility", previousVisibility);
            restoreProperty("game.debugWithViewRange", previousViewRange);
            restoreProperty("game.matchId", previousMatchId);
        }
    }

    @Test
    void seedOptionConfiguresFixedMatchSeed() throws Exception {
        String previousSeed = System.getProperty("game.seed");
        try {
            Application.applySeedOverride(parseRuntimeArgs("--seed", "20260618"));

            assertThat(System.getProperty("game.seed")).isEqualTo("20260618");
        } finally {
            restoreProperty("game.seed", previousSeed);
        }
    }

    @Test
    void invalidRuntimeDebugOptionsAreRejected() throws Exception {
        assertThatThrownBy(() -> Application.applyStartupModeOverride(parseRuntimeArgs("--mode", "solo")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("mode");
        assertThatThrownBy(() -> Application.applyDebugVisibilityOverride(
                parseRuntimeArgs("--debug-visibility", "everything")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("debug-visibility");
        assertThatThrownBy(() -> Application.applySeedOverride(parseRuntimeArgs("--seed", "abc")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("seed");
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

    private CommandLine parseLocalOpponentArgs(String... args) throws Exception {
        Options options = new Options();
        options.addOption(Option.builder().longOpt("local-opponent").hasArg(true).build());
        return new DefaultParser().parse(options, args);
    }

    private CommandLine parseRuntimeArgs(String... args) throws Exception {
        Options options = new Options();
        options.addOption(Option.builder().longOpt("mode").hasArg(true).build());
        options.addOption(Option.builder().longOpt("debug-visibility").hasArg(true).build());
        options.addOption(Option.builder().longOpt("seed").hasArg(true).build());
        return new DefaultParser().parse(options, args);
    }

    private void restoreGameMapPath(String previous) {
        restoreProperty("game.map.path", previous);
    }

    private void restoreProperty(String key, String previous) {
        if (previous == null) {
            System.clearProperty(key);
            return;
        }
        System.setProperty(key, previous);
    }
}
