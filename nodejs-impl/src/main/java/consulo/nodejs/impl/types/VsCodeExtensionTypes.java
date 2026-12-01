/*
 * Copyright 2013-2026 consulo.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package consulo.nodejs.impl.types;

import consulo.javascript.module.declarations.JavaScriptDeclarations;
import consulo.module.content.layer.ModifiableRootModel;
import consulo.module.content.layer.ModuleRootModel;
import consulo.nodejs.bundle.NodeJSTypes;
import consulo.nodejs.npm.NpmPackage;
import consulo.virtualFileSystem.LocalFileSystem;
import consulo.virtualFileSystem.VirtualFile;
import consulo.virtualFileSystem.util.VirtualFileUtil;
import jakarta.annotation.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A VS Code extension is a package with {@code engines.vscode} in its package.json - the lowest VS Code it runs on
 * ({@code ^1.80.0}); the declarations of its API are {@code @types/vscode} of that version, downloaded into
 * {@link NodeJSTypes#getCacheDirectory(String)} and added to the module as its declarations
 * ({@link JavaScriptDeclarations}).
 *
 * @since 2026-12-01
 */
public final class VsCodeExtensionTypes {
    public static final String PACKAGE_NAME = "@types/vscode";

    private static final String ENGINE = "vscode";

    // the first version of a range: ^1.80.0, >=1.80, ~1.80.2, 1.80.x
    private static final Pattern MINIMUM = Pattern.compile("(\\d+)(?:\\.(\\d+|[xX*]))?");

    private VsCodeExtensionTypes() {
    }

    /**
     * The engines.vscode of the package: {@code ^1.80.0} - none when the package is not a VS Code extension
     */
    public static @Nullable String getEngine(NpmPackage npmPackage) {
        String range = npmPackage.engines().get(ENGINE);
        return range == null || range.isBlank() ? null : range.trim();
    }

    /**
     * {@code 1.80.x} of {@code ^1.80.0} - for the user; the range itself when it has no version
     */
    public static String getLabel(String range) {
        List<Integer> minimum = minimum(range);
        return minimum == null ? range : minimum.get(0) + "." + minimum.get(1) + ".x";
    }

    /**
     * Adds the downloaded {@code @types/vscode} of the engine to the module - nothing when it is not downloaded yet
     *
     * @return whether the model was changed
     */
    public static boolean configure(ModifiableRootModel model, String range) {
        Path cached = findCached(range);
        return cached != null && configure(model, cached);
    }

    /**
     * Adds the downloaded directory of {@code @types/vscode} to the module
     *
     * @return whether the model was changed
     */
    public static boolean configure(ModifiableRootModel model, Path directory) {
        return JavaScriptDeclarations.set(model, PACKAGE_NAME, List.of(VirtualFileUtil.pathToUrl(directory.toString())));
    }

    /**
     * Whether the module has a downloaded {@code @types/vscode}
     */
    public static boolean isConfigured(ModuleRootModel model) {
        Path cache = NodeJSTypes.getCacheDirectory(PACKAGE_NAME);
        for (VirtualFile root : JavaScriptDeclarations.getRoots(model)) {
            if (root.getFileSystem() == LocalFileSystem.getInstance() && Path.of(root.getPath()).startsWith(cache)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The downloaded version for the engine, by {@link #chooseVersion}
     */
    public static @Nullable Path findCached(String range) {
        Path cache = NodeJSTypes.getCacheDirectory(PACKAGE_NAME);
        if (!Files.isDirectory(cache)) {
            return null;
        }
        List<String> versions;
        try (Stream<Path> children = Files.list(cache)) {
            versions = children
                .filter(directory -> Files.isRegularFile(directory.resolve("index.d.ts")))
                .map(directory -> directory.getFileName().toString())
                .toList();
        }
        catch (IOException e) {
            return null;
        }
        String version = chooseVersion(versions, range, null);
        return version == null ? null : cache.resolve(version);
    }

    /**
     * The version of {@code @types/vscode} of the registry for the engine
     */
    public static @Nullable String chooseVersion(Map<String, Object> metadata, String range) {
        Collection<String> versions = metadata.get("versions") instanceof Map<?, ?> map
            ? map.keySet().stream().map(String::valueOf).toList()
            : List.of();
        String latest = metadata.get("dist-tags") instanceof Map<?, ?> tags && tags.get("latest") instanceof String text ? text : null;
        return chooseVersion(versions, range, latest);
    }

    /**
     * The newest stable version of the lowest VS Code of the range (the API the extension can use), else the newest one
     * before it, else the latest one
     */
    static @Nullable String chooseVersion(Collection<String> versions, String range, @Nullable String latest) {
        List<Integer> minimum = minimum(range);
        if (minimum == null) {
            return latest;
        }
        String same = null;
        List<Integer> sameParts = null;
        String older = null;
        List<Integer> olderParts = null;
        for (String version : versions) {
            // a prerelease is not taken
            if (version.contains("-")) {
                continue;
            }
            List<Integer> parts = NodeJSTypes.versionParts(version);
            if (parts.size() < 2 || !parts.get(0).equals(minimum.get(0))) {
                continue;
            }
            if (parts.get(1).equals(minimum.get(1))) {
                if (sameParts == null || NodeJSTypes.compareVersions(parts, sameParts) > 0) {
                    same = version;
                    sameParts = parts;
                }
            }
            else if (parts.get(1) < minimum.get(1)) {
                if (olderParts == null || NodeJSTypes.compareVersions(parts, olderParts) > 0) {
                    older = version;
                    olderParts = parts;
                }
            }
        }
        if (same != null) {
            return same;
        }
        return older != null ? older : latest;
    }

    /**
     * The major and minor version of the lowest VS Code of the range: {@code [1, 80]} of {@code ^1.80.0}, none of
     * {@code *}
     */
    static @Nullable List<Integer> minimum(String range) {
        Matcher matcher = MINIMUM.matcher(range);
        if (!matcher.find()) {
            return null;
        }
        String minor = matcher.group(2);
        int minorVersion = minor == null || !Character.isDigit(minor.charAt(0)) ? 0 : Integer.parseInt(minor);
        return List.of(Integer.parseInt(matcher.group(1)), minorVersion);
    }
}
