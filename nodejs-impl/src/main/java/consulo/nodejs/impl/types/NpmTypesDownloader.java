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

import consulo.application.progress.ProgressIndicator;
import consulo.http.HttpRequests;
import consulo.localize.LocalizeValue;
import consulo.nodejs.bundle.NodeJSTypes;
import consulo.nodejs.impl.npm.NpmRegistry;
import consulo.util.io.FileUtil;
import jakarta.annotation.Nullable;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Downloads a package of declarations ({@code @types/node}, {@code @types/vscode}) from the npm registry into
 * {@link NodeJSTypes#getCacheDirectory(String)} - the registry over HTTP, not the npm of a bundle: the metadata, the
 * tarball of the version, its integrity, its declarations.
 *
 * @since 2026-12-01
 */
public final class NpmTypesDownloader {
    // the declarations for the older TypeScript versions (typesVersions of package.json): ts5.6/, ts5.1/
    private static final Pattern OLD_TYPESCRIPT_DIRECTORY = Pattern.compile("ts\\d.*");

    private NpmTypesDownloader() {
    }

    /**
     * Downloads the newest {@code @types/node} of the major version of the Node.js version (the newest one without
     * a version, or when the major version has none) - nothing when it was downloaded before
     *
     * @return the directory of the declarations
     */
    public static Path downloadNode(@Nullable String nodeVersion, @Nullable ProgressIndicator indicator) throws IOException {
        Integer major = NodeJSTypes.majorVersion(nodeVersion);
        return download(NodeJSTypes.PACKAGE_NAME, metadata -> chooseVersion(metadata, major), indicator);
    }

    /**
     * Downloads the version of the package the chooser takes of its metadata - nothing when it was downloaded before
     *
     * @return the directory of the declarations
     */
    public static Path download(String packageName, Function<Map<String, Object>, String> chooser, @Nullable ProgressIndicator indicator)
        throws IOException {
        Map<String, Object> metadata = NpmRegistry.metadata(packageName, true);
        if (metadata == null) {
            throw new IOException("No metadata of " + packageName);
        }
        String version = chooser.apply(metadata);
        if (version == null) {
            throw new IOException("No version of " + packageName);
        }

        Path cache = NodeJSTypes.getCacheDirectory(packageName);
        Path target = cache.resolve(version);
        if (Files.isRegularFile(target.resolve("index.d.ts"))) {
            return target;
        }

        Map<?, ?> dist = metadata.get("versions") instanceof Map<?, ?> versions
            && versions.get(version) instanceof Map<?, ?> versionMetadata
            && versionMetadata.get("dist") instanceof Map<?, ?> map ? map : null;
        String tarball = dist != null && dist.get("tarball") instanceof String text ? text : null;
        if (tarball == null) {
            throw new IOException("No tarball of " + packageName + "@" + version);
        }
        String integrity = dist.get("integrity") instanceof String text ? text : null;
        String shasum = dist.get("shasum") instanceof String text ? text : null;

        if (indicator != null) {
            indicator.setText(LocalizeValue.of(packageName + "@" + version));
        }
        Files.createDirectories(cache);
        Path archive = Files.createTempFile(cache, "types-", ".tgz");
        Path unpacked = Files.createTempDirectory(cache, version + "-");
        try {
            MessageDigest digest = digest(integrity);
            HttpRequests.request(tarball).productNameAsUserAgent().connect(request -> request.saveToFile(archive, digest, indicator));
            checkIntegrity(digest.digest(), integrity, shasum);

            unpack(archive, unpacked);
            if (!Files.isRegularFile(unpacked.resolve("index.d.ts"))) {
                throw new IOException("No index.d.ts in " + tarball);
            }
            try {
                Files.move(unpacked, target, StandardCopyOption.ATOMIC_MOVE);
            }
            catch (IOException e) {
                // downloaded at the same time by another project
                if (!Files.isRegularFile(target.resolve("index.d.ts"))) {
                    throw e;
                }
            }
            return target;
        }
        finally {
            Files.deleteIfExists(archive);
            if (Files.exists(unpacked)) {
                FileUtil.delete(unpacked);
            }
        }
    }

    /**
     * The newest stable version of the major version - the latest one without a major version or a version of it
     */
    public static @Nullable String chooseVersion(Map<String, Object> metadata, @Nullable Integer major) {
        String best = null;
        List<Integer> bestParts = null;
        if (major != null && metadata.get("versions") instanceof Map<?, ?> versions) {
            for (Object key : versions.keySet()) {
                String version = String.valueOf(key);
                // a prerelease is not taken
                if (version.contains("-") || !major.equals(NodeJSTypes.majorVersion(version))) {
                    continue;
                }
                List<Integer> parts = NodeJSTypes.versionParts(version);
                if (bestParts == null || NodeJSTypes.compareVersions(parts, bestParts) > 0) {
                    best = version;
                    bestParts = parts;
                }
            }
        }
        if (best == null && metadata.get("dist-tags") instanceof Map<?, ?> tags && tags.get("latest") instanceof String latest) {
            best = latest;
        }
        return best;
    }

    private static MessageDigest digest(@Nullable String integrity) throws IOException {
        try {
            // integrity is the Subresource Integrity of the tarball (sha512-<base64>), shasum the older SHA-1
            return MessageDigest.getInstance(integrity != null && integrity.startsWith("sha512-") ? "SHA-512" : "SHA-1");
        }
        catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    private static void checkIntegrity(byte[] hash, @Nullable String integrity, @Nullable String shasum) throws IOException {
        if (integrity != null && integrity.startsWith("sha512-")) {
            if (!Base64.getEncoder().encodeToString(hash).equals(integrity.substring("sha512-".length()))) {
                throw new IOException("The integrity of the tarball doesn't match: " + integrity);
            }
        }
        else if (shasum != null) {
            if (!HexFormat.of().formatHex(hash).equalsIgnoreCase(shasum)) {
                throw new IOException("The shasum of the tarball doesn't match: " + shasum);
            }
        }
        else {
            throw new IOException("No integrity of the tarball");
        }
    }

    /**
     * The declarations of the package of the tarball, with its package.json and license - without the
     * declarations for the older TypeScript versions
     */
    private static void unpack(Path archive, Path directory) throws IOException {
        try (InputStream input = Files.newInputStream(archive);
             TarArchiveInputStream tar = new TarArchiveInputStream(new GzipCompressorInputStream(input))) {
            TarArchiveEntry entry;
            while ((entry = tar.getNextEntry()) != null) {
                String name = entry.getName();
                // the files are in one directory - package/ of npm pack, node/ of the @types of DefinitelyTyped: npm
                // strips the first part of the path, whatever it is
                int root = name.indexOf('/');
                if (!entry.isFile() || root <= 0) {
                    continue;
                }
                String relative = name.substring(root + 1);
                int slash = relative.indexOf('/');
                if (slash > 0 && OLD_TYPESCRIPT_DIRECTORY.matcher(relative.substring(0, slash)).matches()) {
                    continue;
                }
                if (!relative.endsWith(".d.ts") && !relative.equals("package.json") && !relative.equals("LICENSE")) {
                    continue;
                }
                Path file = directory.resolve(relative).normalize();
                // an entry out of the directory (../) is not written
                if (!file.startsWith(directory)) {
                    continue;
                }
                Files.createDirectories(file.getParent());
                Files.copy(tar, file, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }
}
