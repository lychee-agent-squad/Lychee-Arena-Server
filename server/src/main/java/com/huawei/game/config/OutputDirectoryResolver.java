package com.huawei.game.config;

import org.apache.commons.lang3.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class OutputDirectoryResolver {
    public static final String DEFAULT_OUTPUT_DIRECTORY = "match_outputs";

    private OutputDirectoryResolver() {
    }

    public static Path resolve(String directory) {
        return resolve(directory, Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize());
    }

    static Path resolve(String directory, Path userDirectory) {
        String value = StringUtils.defaultIfBlank(directory, DEFAULT_OUTPUT_DIRECTORY);
        Path configuredPath = Paths.get(value);
        if (configuredPath.isAbsolute()) {
            return configuredPath.normalize();
        }
        if (startsWithParentDirectory(configuredPath)) {
            return userDirectory.resolve(configuredPath).normalize();
        }
        return findRepositoryRoot(userDirectory).resolve(configuredPath).normalize();
    }

    private static boolean startsWithParentDirectory(Path path) {
        return path.getNameCount() > 0 && "..".equals(path.getName(0).toString());
    }

    private static Path findRepositoryRoot(Path userDirectory) {
        Path current = userDirectory;
        while (current != null) {
            if (isRepositoryRoot(current)) {
                return current;
            }
            if (isServerModuleDirectory(current)) {
                Path parent = current.getParent();
                return parent == null ? current : parent;
            }
            current = current.getParent();
        }
        return userDirectory;
    }

    private static boolean isRepositoryRoot(Path directory) {
        return Files.isRegularFile(directory.resolve("server").resolve("pom.xml"))
                && Files.isDirectory(directory.resolve("server").resolve("src"));
    }

    private static boolean isServerModuleDirectory(Path directory) {
        Path fileName = directory.getFileName();
        return fileName != null
                && "server".equalsIgnoreCase(fileName.toString())
                && Files.isRegularFile(directory.resolve("pom.xml"))
                && Files.isDirectory(directory.resolve("src"));
    }
}
