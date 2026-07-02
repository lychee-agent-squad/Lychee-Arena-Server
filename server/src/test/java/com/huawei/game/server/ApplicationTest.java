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
    void defaultRoundMaxTimeoutIsFiveHundredMilliseconds() {
        assertThat(Application.DEFAULT_ROUND_MAX_TIMEOUT).isEqualTo("500");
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
    void debugVisibilityOptionConfiguresVisibilityLevel() throws Exception {
        String previousVisibility = System.getProperty("game.debugVisibility");
        try {
            Application.applyDebugVisibilityOverride(parseRuntimeArgs("--debug-visibility", "full"));

            assertThat(System.getProperty("game.debugVisibility")).isEqualTo("full");
        } finally {
            restoreProperty("game.debugVisibility", previousVisibility);
        }
    }

    @Test
    void debugReplayOptionConfiguresOutputFlag() throws Exception {
        String previousDebugReplay = System.getProperty("game.output.debugReplayEnabled");
        try {
            Application.applyDebugReplayOverride(parseRuntimeArgs("--debug-replay", "true"));
            assertThat(System.getProperty("game.output.debugReplayEnabled")).isEqualTo("true");

            Application.applyDebugReplayOverride(parseRuntimeArgs("--debug-replay", "false"));
            assertThat(System.getProperty("game.output.debugReplayEnabled")).isEqualTo("false");
        } finally {
            restoreProperty("game.output.debugReplayEnabled", previousDebugReplay);
        }
    }

    @Test
    void helpOptionIsAvailableAndLegacyDebugOptionsAreRemoved() {
        Options options = Application.buildOptions();

        assertThat(options.hasOption("?")).isTrue();
        assertThat(options.hasLongOption("help")).isTrue();
        assertThat(options.hasLongOption("local-opponent")).isTrue();
        assertThat(options.hasLongOption("debug-replay")).isTrue();
        assertThat(options.hasOption("o")).isFalse();
        assertThat(options.hasOption("v")).isFalse();
        assertThat(options.hasLongOption("debug-view")).isFalse();
    }

    @Test
    void legacyDebugViewOptionIsRejected() {
        assertThatThrownBy(() -> new DefaultParser().parse(Application.buildOptions(),
                new String[]{"--mode=client-debug", "--debug-view=self"}))
                .hasMessageContaining("debug-view");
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
    void campPolicyOptionConfiguresCampAssignmentPolicy() throws Exception {
        String previousPolicy = System.getProperty("game.campPolicy");
        try {
            Application.applyCampPolicyOverride(parseRuntimeArgs("--camp-policy", "swap-by-seed"));

            assertThat(System.getProperty("game.campPolicy")).isEqualTo("swap-by-seed");
        } finally {
            restoreProperty("game.campPolicy", previousPolicy);
        }
    }

    @Test
    void explicitCampPlayerOptionsConfigureMirrorAuditAssignment() throws Exception {
        String previousRed = System.getProperty("game.player.redPlayerId");
        String previousBlue = System.getProperty("game.player.bluePlayerId");
        try {
            Application.applyCampPlayerOverride(parseRuntimeArgs("--red-player-id", "2002",
                    "--blue-player-id", "1001"));

            assertThat(System.getProperty("game.player.redPlayerId")).isEqualTo("2002");
            assertThat(System.getProperty("game.player.bluePlayerId")).isEqualTo("1001");
        } finally {
            restoreProperty("game.player.redPlayerId", previousRed);
            restoreProperty("game.player.bluePlayerId", previousBlue);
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
        assertThatThrownBy(() -> Application.applyDebugVisibilityOverride(
                parseRuntimeArgs("--debug-visibility", "self")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("debug-visibility");
        assertThatThrownBy(() -> Application.applyDebugVisibilityOverride(
                parseRuntimeArgs("--debug-visibility", "global")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("debug-visibility");
        assertThatThrownBy(() -> Application.applySeedOverride(parseRuntimeArgs("--seed", "abc")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("seed");
        assertThatThrownBy(() -> Application.applyDebugReplayOverride(parseRuntimeArgs("--debug-replay", "maybe")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("debug-replay");
        assertThatThrownBy(() -> Application.applyCampPolicyOverride(parseRuntimeArgs("--camp-policy", "red-first")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("camp-policy");
        assertThatThrownBy(() -> Application.applyCampPlayerOverride(parseRuntimeArgs("--red-player-id", "2002")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("red-player-id");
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
        options.addOption(Option.builder().longOpt("debug-replay").hasArg(true).build());
        options.addOption(Option.builder().longOpt("seed").hasArg(true).build());
        options.addOption(Option.builder().longOpt("camp-policy").hasArg(true).build());
        options.addOption(Option.builder().longOpt("red-player-id").hasArg(true).build());
        options.addOption(Option.builder().longOpt("blue-player-id").hasArg(true).build());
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
