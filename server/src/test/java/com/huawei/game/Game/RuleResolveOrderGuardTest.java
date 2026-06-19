package com.huawei.game.Game;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class RuleResolveOrderGuardTest {
    private static final List<String> ALLOWED_FILES = Arrays.asList(
            "FairResolveOrderPolicy.java",
            "RoundActions.java"
    );

    @Test
    void ruleCodeMustNotIterateRawActionMapValuesForResolution() throws IOException {
        assertNoForbiddenRuleOrder(Pattern.compile("for \\(GameActions\\s+\\w+\\s*:\\s*\\w+\\.values\\(\\)\\)"));
        assertNoForbiddenRuleOrder(Pattern.compile("actionMap\\.values\\(\\)"));
    }

    @Test
    void ruleCodeMustNotSortTeamsByPlayerIdOutsideOrderPolicy() throws IOException {
        assertNoForbiddenRuleOrder(Pattern.compile("Comparator\\.comparingInt\\([^\\n]*LycheeTeamState::getPlayerId"));
    }

    private void assertNoForbiddenRuleOrder(Pattern forbiddenPattern) throws IOException {
        List<String> violations = new ArrayList<>();
        Path root = Paths.get("src/main/java/com/huawei/game/Game");
        try (Stream<Path> paths = Files.walk(root)) {
            paths.filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> !ALLOWED_FILES.contains(path.getFileName().toString()))
                    .forEach(path -> collectViolations(path, forbiddenPattern, violations));
        }

        assertThat(violations)
                .as("Rule resolution order must go through ResolveOrderPolicy. Violations: %s", violations)
                .isEmpty();
    }

    private void collectViolations(Path path, Pattern forbiddenPattern, List<String> violations) {
        try {
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                if (forbiddenPattern.matcher(lines.get(i)).find()) {
                    violations.add(path + ":" + (i + 1) + " -> " + lines.get(i).trim());
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to inspect " + path, e);
        }
    }
}
