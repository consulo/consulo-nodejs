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

import consulo.annotation.access.RequiredReadAction;
import consulo.annotation.component.ExtensionImpl;
import consulo.logging.Logger;
import consulo.module.Module;
import consulo.module.content.layer.ModifiableRootModel;
import consulo.nodejs.npm.NpmConstants;
import consulo.nodejs.npm.NpmImporter;
import consulo.nodejs.npm.NpmPackage;
import consulo.virtualFileSystem.LocalFileSystem;
import consulo.virtualFileSystem.VirtualFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A VS Code extension ({@code engines.vscode} of its package.json) gets {@code @types/vscode} of its engine: the
 * import downloads it ({@link #resolve}, on the thread of the import) and adds it to the module ({@link #process}) -
 * unless the package has it installed in a node_modules.
 *
 * @since 2026-12-01
 */
@ExtensionImpl
public class VsCodeNpmImporter implements NpmImporter {
    private static final Logger LOG = Logger.getInstance(VsCodeNpmImporter.class);

    private static final String TYPES_INDEX = "@types/vscode/index.d.ts";

    @Override
    public boolean isApplicable(NpmPackage npmPackage) {
        return VsCodeExtensionTypes.getEngine(npmPackage) != null;
    }

    @Override
    public void resolve(NpmPackage npmPackage, Path packageDirectory) {
        String range = VsCodeExtensionTypes.getEngine(npmPackage);
        if (range == null || hasInstalledTypes(packageDirectory) || VsCodeExtensionTypes.findCached(range) != null) {
            return;
        }
        try {
            Path directory = NpmTypesDownloader.download(
                VsCodeExtensionTypes.PACKAGE_NAME,
                metadata -> VsCodeExtensionTypes.chooseVersion(metadata, range),
                null
            );
            // the root is seen by the file system before the module refers to it
            LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory);
        }
        catch (IOException e) {
            // offline, a proxy: the next import tries again
            LOG.warn("Cannot download " + VsCodeExtensionTypes.PACKAGE_NAME + " of " + range + ": " + e.getMessage());
        }
    }

    @Override
    @RequiredReadAction
    public void process(Module module, ModifiableRootModel model, NpmPackage npmPackage, VirtualFile packageRoot) {
        String range = VsCodeExtensionTypes.getEngine(npmPackage);
        if (range != null && !hasInstalledTypes(Path.of(packageRoot.getPath()))) {
            VsCodeExtensionTypes.configure(model, range);
        }
    }

    /**
     * {@code @types/vscode} installed in a node_modules of the package or of the directories above (a monorepo)
     */
    private static boolean hasInstalledTypes(Path packageDirectory) {
        for (Path directory = packageDirectory; directory != null; directory = directory.getParent()) {
            if (Files.isRegularFile(directory.resolve(NpmConstants.NODE_MODULES).resolve(TYPES_INDEX))) {
                return true;
            }
        }
        return false;
    }
}
