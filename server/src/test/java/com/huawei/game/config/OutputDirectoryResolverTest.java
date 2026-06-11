package com.huawei.game.config;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.nio.file.Paths;

import static org.assertj.core.api.Assertions.assertThat;

class OutputDirectoryResolverTest {
    @Test
    void resolvesDefaultAgainstRepositoryRootWhenStartedFromRepositoryRoot() {
        Path repositoryRoot = repositoryRoot();

        Path resolved = OutputDirectoryResolver.resolve("match_outputs", repositoryRoot);

        assertThat(resolved).isEqualTo(repositoryRoot.resolve("match_outputs").normalize());
    }

    @Test
    void resolvesDefaultAgainstRepositoryRootWhenStartedFromServerModule() {
        Path repositoryRoot = repositoryRoot();
        Path serverDirectory = repositoryRoot.resolve("server");

        Path resolved = OutputDirectoryResolver.resolve("match_outputs", serverDirectory);

        assertThat(resolved).isEqualTo(repositoryRoot.resolve("match_outputs").normalize());
    }

    @Test
    void keepsAbsoluteDirectory() {
        Path repositoryRoot = repositoryRoot();
        Path absoluteDirectory = repositoryRoot.resolve("custom_outputs").normalize();

        Path resolved = OutputDirectoryResolver.resolve(absoluteDirectory.toString(), repositoryRoot.resolve("server"));

        assertThat(resolved).isEqualTo(absoluteDirectory);
    }

    @Test
    void preservesExplicitParentRelativeDirectoryAgainstLaunchDirectory() {
        Path repositoryRoot = repositoryRoot();
        Path serverDirectory = repositoryRoot.resolve("server");

        Path resolved = OutputDirectoryResolver.resolve("../match_outputs", serverDirectory);

        assertThat(resolved).isEqualTo(repositoryRoot.resolve("match_outputs").normalize());
    }

    private Path repositoryRoot() {
        Path current = Paths.get("").toAbsolutePath().normalize();
        if ("server".equalsIgnoreCase(current.getFileName().toString())) {
            return current.getParent();
        }
        return current;
    }
}
