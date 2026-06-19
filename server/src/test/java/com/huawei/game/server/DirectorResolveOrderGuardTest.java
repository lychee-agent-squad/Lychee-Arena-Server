package com.huawei.game.server;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.assertj.core.api.Assertions.assertThat;

class DirectorResolveOrderGuardTest {
    @Test
    void directorMustNotBroadcastByRawConsumerMapIteration() throws IOException {
        Path director = Paths.get("src/main/java/com/huawei/game/server/Director.java");
        String source = new String(Files.readAllBytes(director), StandardCharsets.UTF_8);

        assertThat(source)
                .as("Message dispatch order can affect client thinking time and must go through ResolveOrderPolicy.")
                .doesNotContain("gameMessageConsumers.forEach");
    }
}
