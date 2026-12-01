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

package consulo.nodejs.impl.npm;

import consulo.http.HttpRequests;
import consulo.nodejs.npm.NpmPackageParser;
import jakarta.annotation.Nullable;

import java.io.IOException;
import java.util.Map;

/**
 * The npm registry over HTTP - without the npm of a Node.js bundle.
 *
 * @since 2026-12-01
 */
public final class NpmRegistry {
    public static final String URL = "https://registry.npmjs.org/";
    // the abbreviated metadata of a package: its versions and dist-tags, without the readme of each version
    private static final String ABBREVIATED_METADATA = "application/vnd.npm.install-v1+json";

    private NpmRegistry() {
    }

    /**
     * The metadata of a package ({@code @types/node}): its {@code dist-tags} and {@code versions}, each with its
     * {@code dist} ({@code tarball}, {@code integrity})
     */
    @SuppressWarnings("unchecked")
    public static @Nullable Map<String, Object> metadata(String packageName, boolean abbreviated) throws IOException {
        // a scoped name keeps its @ and has its / encoded
        String url = URL + packageName.replace("/", "%2F");
        String text = HttpRequests.request(url).accept(abbreviated ? ABBREVIATED_METADATA : "application/json").productNameAsUserAgent().readString(null);
        return NpmPackageParser.readJson(text) instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
    }
}
