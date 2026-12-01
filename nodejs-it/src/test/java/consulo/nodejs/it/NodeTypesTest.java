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

package consulo.nodejs.it;

import consulo.nodejs.bundle.NodeJSTypes;
import consulo.nodejs.impl.types.NodeCoreModules;
import consulo.nodejs.impl.types.NpmTypesDownloader;
import consulo.nodejs.impl.types.VsCodeExtensionTypes;
import consulo.nodejs.npm.NpmPackage;
import consulo.nodejs.npm.NpmPackageParser;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The built-in modules and the version of {@code @types/node} chosen for a bundle - without the registry.
 *
 * @since 2026-12-01
 */
public class NodeTypesTest {
    @Test
    public void coreModules() {
        assertThat(NodeCoreModules.isCoreModule("fs")).isTrue();
        assertThat(NodeCoreModules.isCoreModule("fs/promises")).isTrue();
        assertThat(NodeCoreModules.isCoreModule("child_process")).isTrue();
        assertThat(NodeCoreModules.isCoreModule("node:fs")).isTrue();
        // only with the prefix
        assertThat(NodeCoreModules.isCoreModule("node:test")).isTrue();

        assertThat(NodeCoreModules.isCoreModule("node:")).isFalse();
        assertThat(NodeCoreModules.isCoreModule("vscode")).isFalse();
        assertThat(NodeCoreModules.isCoreModule("fs-extra")).isFalse();
        assertThat(NodeCoreModules.isCoreModule("./fs")).isFalse();
    }

    @Test
    public void majorVersion() {
        assertThat(NodeJSTypes.majorVersion("22.11.0")).isEqualTo(22);
        assertThat(NodeJSTypes.majorVersion("v20.0.0")).isEqualTo(20);
        assertThat(NodeJSTypes.majorVersion("unknown")).isNull();
        assertThat(NodeJSTypes.majorVersion(null)).isNull();
    }

    @Test
    public void newestOfTheMajorVersion() {
        Map<String, Object> metadata = metadata("24.0.1", "20.17.0", "22.9.0", "22.10.1", "22.10.0", "22.11.0-beta.1", "24.0.1");

        // 22.10.1 after 22.9.0 - by the numbers, not the text; the prerelease is not taken
        assertThat(NpmTypesDownloader.chooseVersion(metadata, 22)).isEqualTo("22.10.1");
        assertThat(NpmTypesDownloader.chooseVersion(metadata, 20)).isEqualTo("20.17.0");
        // no version of the major version: the latest
        assertThat(NpmTypesDownloader.chooseVersion(metadata, 23)).isEqualTo("24.0.1");
        assertThat(NpmTypesDownloader.chooseVersion(metadata, null)).isEqualTo("24.0.1");
    }

    @Test
    public void vscodeEngine() {
        NpmPackage extension = NpmPackageParser.parse("{\"name\": \"ext\", \"engines\": {\"vscode\": \"^1.80.0\", \"node\": \">=18\"}}");
        assertThat(extension).isNotNull();
        assertThat(VsCodeExtensionTypes.getEngine(extension)).isEqualTo("^1.80.0");
        assertThat(VsCodeExtensionTypes.getLabel("^1.80.0")).isEqualTo("1.80.x");
        assertThat(VsCodeExtensionTypes.getLabel(">=1.95")).isEqualTo("1.95.x");

        NpmPackage library = NpmPackageParser.parse("{\"name\": \"lib\", \"engines\": {\"node\": \">=18\"}}");
        assertThat(library).isNotNull();
        assertThat(VsCodeExtensionTypes.getEngine(library)).isNull();
    }

    @Test
    public void vscodeVersionOfTheEngine() {
        Map<String, Object> metadata = metadata("1.106.0", "1.79.0", "1.80.0", "1.80.1", "1.81.0", "1.106.0", "1.107.0-insider");

        // the API of the lowest VS Code of the range - not the newer ones
        assertThat(VsCodeExtensionTypes.chooseVersion(metadata, "^1.80.0")).isEqualTo("1.80.1");
        // no declarations of 1.82: the newest before it
        assertThat(VsCodeExtensionTypes.chooseVersion(metadata, "^1.82.0")).isEqualTo("1.81.0");
        // no version in the range: the latest
        assertThat(VsCodeExtensionTypes.chooseVersion(metadata, "*")).isEqualTo("1.106.0");
    }

    private static Map<String, Object> metadata(String latest, String... versions) {
        Map<String, Object> versionMap = new LinkedHashMap<>();
        for (String version : versions) {
            versionMap.put(version, Map.of());
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("dist-tags", Map.of("latest", latest));
        metadata.put("versions", versionMap);
        return metadata;
    }
}
