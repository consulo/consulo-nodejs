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

package consulo.nodejs.bundle;

import consulo.container.boot.ContainerPathManager;
import consulo.content.base.BinariesOrderRootType;
import consulo.content.base.SourcesOrderRootType;
import consulo.content.bundle.Sdk;
import consulo.content.bundle.SdkModificator;
import consulo.virtualFileSystem.LocalFileSystem;
import consulo.virtualFileSystem.VirtualFile;
import jakarta.annotation.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The declarations of the Node.js built-in modules and globals ({@code @types/node}), downloaded from the npm registry
 * into the system directory - one directory a version ({@code system/nodejs/types/node/22.10.1}) - and attached to a
 * Node.js bundle as its root, like the ECMAScript standard library.
 *
 * @since 2026-12-01
 */
public final class NodeJSTypes {
    public static final String PACKAGE_NAME = "@types/node";

    private NodeJSTypes() {
    }

    /**
     * The directory of the downloaded versions of {@code @types/node}
     */
    public static Path getCacheDirectory() {
        return getCacheDirectory(PACKAGE_NAME);
    }

    /**
     * The directory of the downloaded versions of a package of declarations: {@code system/nodejs/types/vscode} of
     * {@code @types/vscode}
     */
    public static Path getCacheDirectory(String packageName) {
        String name = packageName.startsWith("@types/") ? packageName.substring("@types/".length()) : packageName;
        return Path.of(ContainerPathManager.get().getSystemPath(), "nodejs", "types").resolve(name.replace('/', '_'));
    }

    /**
     * The major version of a Node.js version: {@code 22} of {@code 22.10.0} or {@code v22.10.0}
     */
    public static @Nullable Integer majorVersion(@Nullable String version) {
        if (version == null) {
            return null;
        }
        String text = version.trim();
        if (text.startsWith("v")) {
            text = text.substring(1);
        }
        int end = 0;
        while (end < text.length() && Character.isDigit(text.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return null;
        }
        try {
            return Integer.parseInt(text.substring(0, end));
        }
        catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * The newest downloaded version for the major version of the Node.js version - any newest one without a version
     */
    public static @Nullable Path findCached(@Nullable String nodeVersion) {
        Path cache = getCacheDirectory();
        if (!Files.isDirectory(cache)) {
            return null;
        }
        Integer major = majorVersion(nodeVersion);
        try (Stream<Path> children = Files.list(cache)) {
            return children
                .filter(Files::isDirectory)
                .filter(directory -> Files.isRegularFile(directory.resolve("index.d.ts")))
                .filter(directory -> major == null || major.equals(majorVersion(directory.getFileName().toString())))
                .max(Comparator.comparing(directory -> versionParts(directory.getFileName().toString()), NodeJSTypes::compareVersions))
                .orElse(null);
        }
        catch (IOException e) {
            return null;
        }
    }

    /**
     * Whether the root is a downloaded {@code @types/node}
     */
    public static boolean isTypesRoot(VirtualFile root) {
        Path path = root.getFileSystem() == LocalFileSystem.getInstance() ? Path.of(root.getPath()) : null;
        return path != null && path.startsWith(getCacheDirectory());
    }

    /**
     * Whether the bundle has a downloaded {@code @types/node}
     */
    public static boolean hasTypes(Sdk sdk) {
        return Arrays.stream(sdk.getRootProvider().getFiles(BinariesOrderRootType.ID)).anyMatch(NodeJSTypes::isTypesRoot);
    }

    /**
     * Makes the directory the {@code @types/node} of the bundle: the one of another version is removed, so are the
     * JavaScript stubs of the globals ({@code nodejs_global_stubs.js}) the declarations replace
     *
     * @return whether the roots were changed
     */
    public static boolean setupTypes(SdkModificator modificator, VirtualFile directory) {
        boolean changed = false;
        // the JavaScript stubs of the globals: the declarations replace them (process, setTimeout declared twice)
        VirtualFile stubsDirectory = NodeJSBundleType.getStubsDirectory();
        for (String rootType : new String[]{BinariesOrderRootType.ID, SourcesOrderRootType.ID}) {
            boolean present = false;
            for (VirtualFile root : modificator.getRoots(rootType)) {
                if (root.equals(directory)) {
                    present = true;
                }
                else if (isTypesRoot(root) || stubsDirectory != null && stubsDirectory.equals(root.getParent())) {
                    modificator.removeRoot(root, rootType);
                    changed = true;
                }
            }
            if (!present) {
                modificator.addRoot(directory, rootType);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * {@code 22.10.1} as {@code [22, 10, 1]}; a part which is not a number (a prerelease) is 0
     */
    public static List<Integer> versionParts(String version) {
        return Arrays.stream(version.split("[.-]", 4)).limit(3).map(part -> {
            try {
                return Integer.parseInt(part);
            }
            catch (NumberFormatException e) {
                return 0;
            }
        }).toList();
    }

    public static int compareVersions(List<Integer> left, List<Integer> right) {
        for (int i = 0; i < Math.max(left.size(), right.size()); i++) {
            int compare = Integer.compare(i < left.size() ? left.get(i) : 0, i < right.size() ? right.get(i) : 0);
            if (compare != 0) {
                return compare;
            }
        }
        return 0;
    }
}
