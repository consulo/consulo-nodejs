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
import consulo.application.WriteAction;
import consulo.application.progress.ProgressIndicator;
import consulo.application.progress.Task;
import consulo.application.util.CachedValueProvider;
import consulo.content.bundle.Sdk;
import consulo.content.bundle.SdkModificator;
import consulo.fileEditor.EditorNotificationBuilder;
import consulo.fileEditor.EditorNotificationProvider;
import consulo.fileEditor.EditorNotifications;
import consulo.fileEditor.FileEditor;
import consulo.javascript.language.JavaScriptLanguage;
import consulo.language.psi.PsiElement;
import consulo.language.psi.PsiFile;
import consulo.language.psi.PsiManager;
import consulo.language.psi.util.LanguageCachedValueUtil;
import consulo.language.psi.util.PsiTreeUtil;
import consulo.language.util.ModuleUtilCore;
import consulo.localize.LocalizeValue;
import consulo.module.Module;
import consulo.nodejs.bundle.NodeJSTypes;
import consulo.nodejs.localize.NodeJSLocalize;
import consulo.nodejs.module.extension.NodeJSModuleExtension;
import consulo.nodejs.npm.NpmConstants;
import consulo.project.Project;
import consulo.ui.annotation.RequiredUIAccess;
import consulo.ui.ex.awt.Messages;
import consulo.util.lang.StringUtil;
import consulo.virtualFileSystem.LocalFileSystem;
import consulo.virtualFileSystem.VirtualFile;
import jakarta.inject.Inject;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * A JavaScript or TypeScript file of a Node.js module requires a built-in module ({@code require('fs')},
 * {@code import fs from 'node:fs'}) and neither the bundle of the module nor a node_modules around the file has
 * {@code @types/node}: downloads it for the major version of the bundle and attaches it to the bundle.
 *
 * @since 2026-12-01
 */
@ExtensionImpl
public class NodeTypesNotificationProvider implements EditorNotificationProvider {
    private static final String TYPES_INDEX = "@types/node/index.d.ts";

    private final Project myProject;
    private final PsiManager myPsiManager;
    // the names of the bundles being downloaded for - one download a bundle
    private final Set<String> myDownloading = ConcurrentHashMap.newKeySet();

    @Inject
    public NodeTypesNotificationProvider(Project project, PsiManager psiManager) {
        myProject = project;
        myPsiManager = psiManager;
    }

    @Override
    public String getId() {
        return "nodejs-types";
    }

    @Override
    @RequiredReadAction
    public @Nullable EditorNotificationBuilder buildNotification(VirtualFile file, FileEditor fileEditor, Supplier<EditorNotificationBuilder> builderFactory) {
        Module module = ModuleUtilCore.findModuleForFile(file, myProject);
        NodeJSModuleExtension extension = module == null ? null : ModuleUtilCore.getExtension(module, NodeJSModuleExtension.class);
        Sdk sdk = extension == null ? null : extension.getSdk();
        // without a bundle there is nothing to attach the declarations to
        if (sdk == null || myDownloading.contains(sdk.getName()) || NodeJSTypes.hasTypes(sdk) || hasInstalledTypes(file)) {
            return null;
        }
        PsiFile psiFile = myPsiManager.findFile(file);
        if (psiFile == null || !psiFile.getLanguage().isKindOf(JavaScriptLanguage.INSTANCE) || !requiresCoreModule(psiFile)) {
            return null;
        }

        Integer major = NodeJSTypes.majorVersion(sdk.getVersionString());
        LocalizeValue actionText = major != null
            ? NodeJSLocalize.nodejsTypesDownloadAction(major + ".x")
            : NodeJSLocalize.nodejsTypesDownloadLatestAction();
        EditorNotificationBuilder builder = builderFactory.get();
        builder.withText(NodeJSLocalize.nodejsTypesMissingNotification());
        builder.withAction(actionText, event -> download(sdk));
        return builder;
    }

    /**
     * {@code @types/node} installed in a node_modules of the directories of the file
     */
    private static boolean hasInstalledTypes(VirtualFile file) {
        for (VirtualFile directory = file.getParent(); directory != null; directory = directory.getParent()) {
            VirtualFile nodeModules = directory.findChild(NpmConstants.NODE_MODULES);
            if (nodeModules != null && nodeModules.findFileByRelativePath(TYPES_INDEX) != null) {
                return true;
            }
        }
        return false;
    }

    @RequiredReadAction
    private static boolean requiresCoreModule(PsiFile file) {
        return LanguageCachedValueUtil.getCachedValue(file, () -> CachedValueProvider.Result.create(findCoreModuleSpecifier(file), file));
    }

    /**
     * A string of the file naming a built-in module where a module is named: {@code require('fs')},
     * {@code import('fs')}, {@code from 'fs'}, {@code import 'fs'} - by the leaves of the tree, the same for
     * JavaScript and TypeScript
     */
    @RequiredReadAction
    private static boolean findCoreModuleSpecifier(PsiFile file) {
        for (PsiElement leaf = PsiTreeUtil.firstChild(file); leaf != null; leaf = PsiTreeUtil.nextLeaf(leaf)) {
            if (leaf.getTextLength() < 3 || leaf.getFirstChild() != null) {
                continue;
            }
            String text = leaf.getText();
            char quote = text.charAt(0);
            if ((quote != '\'' && quote != '"') || text.charAt(text.length() - 1) != quote) {
                continue;
            }
            if (NodeCoreModules.isCoreModule(text.substring(1, text.length() - 1)) && isModuleSpecifier(leaf)) {
                return true;
            }
        }
        return false;
    }

    @RequiredReadAction
    private static boolean isModuleSpecifier(PsiElement string) {
        PsiElement previous = PsiTreeUtil.prevVisibleLeaf(string);
        if (previous == null) {
            return false;
        }
        String text = previous.getText();
        if ("from".equals(text) || "import".equals(text)) {
            return true;
        }
        if (!"(".equals(text)) {
            return false;
        }
        PsiElement callee = PsiTreeUtil.prevVisibleLeaf(previous);
        return callee != null && ("require".equals(callee.getText()) || "import".equals(callee.getText()));
    }

    @RequiredUIAccess
    private void download(Sdk sdk) {
        if (!myDownloading.add(sdk.getName())) {
            return;
        }
        Project project = myProject;
        EditorNotifications.getInstance(project).updateAllNotifications();
        new Task.Backgroundable(project, NodeJSLocalize.nodejsTypesDownloadProgress(), true) {
            private @Nullable VirtualFile myDirectory;

            @Override
            public void run(ProgressIndicator indicator) {
                try {
                    Path directory = NpmTypesDownloader.downloadNode(sdk.getVersionString(), indicator);
                    myDirectory = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory);
                }
                catch (IOException e) {
                    throw new RuntimeException(e.getMessage(), e);
                }
            }

            @Override
            @RequiredUIAccess
            public void onSuccess() {
                VirtualFile directory = myDirectory;
                if (directory != null) {
                    WriteAction.run(() -> {
                        SdkModificator modificator = sdk.getSdkModificator();
                        if (NodeJSTypes.setupTypes(modificator, directory)) {
                            modificator.commitChanges();
                        }
                    });
                }
            }

            @Override
            @RequiredUIAccess
            public void onThrowable(Throwable throwable) {
                String message = StringUtil.notNullize(throwable.getMessage(), throwable.getClass().getName());
                Messages.showErrorDialog(
                    project,
                    NodeJSLocalize.nodejsTypesDownloadFailed(message).get(),
                    NodeJSLocalize.nodejsTypesDownloadFailedTitle().get()
                );
            }

            @Override
            @RequiredUIAccess
            public void onFinished() {
                myDownloading.remove(sdk.getName());
                EditorNotifications.getInstance(project).updateAllNotifications();
            }
        }.queue();
    }
}
