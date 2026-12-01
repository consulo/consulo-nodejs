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

import java.util.Set;

/**
 * The built-in modules of Node.js - declared by {@code @types/node}, not packages of node_modules. After the
 * {@code nodeCoreModuleList} of the type acquisition of TypeScript ({@code src/jsTyping/jsTyping.ts}).
 *
 * @since 2026-12-01
 */
public final class NodeCoreModules {
    private static final String NODE_PREFIX = "node:";

    private static final Set<String> MODULES = Set.of(
        "assert", "assert/strict", "async_hooks", "buffer", "child_process", "cluster", "console", "constants", "crypto",
        "dgram", "diagnostics_channel", "dns", "dns/promises", "domain", "events", "fs", "fs/promises", "http", "http2",
        "https", "inspector", "inspector/promises", "module", "net", "os", "path", "path/posix", "path/win32", "perf_hooks",
        "process", "punycode", "querystring", "readline", "readline/promises", "repl", "stream", "stream/consumers",
        "stream/promises", "stream/web", "string_decoder", "sys", "timers", "timers/promises", "tls", "trace_events", "tty",
        "url", "util", "util/types", "v8", "vm", "wasi", "worker_threads", "zlib"
    );

    private NodeCoreModules() {
    }

    /**
     * Whether a module specifier is a built-in module: {@code fs}, {@code fs/promises}, {@code node:test}
     */
    public static boolean isCoreModule(String specifier) {
        // node: - any built-in, also the ones only with the prefix (node:test, node:sqlite)
        return specifier.startsWith(NODE_PREFIX) && specifier.length() > NODE_PREFIX.length() || MODULES.contains(specifier);
    }
}
