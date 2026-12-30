# Third-party code in Nova

Every entry keeps its license text under third_party/. Free and open source only.

## a11ypilot (adapted)
- Source: https://github.com/azizahmed45/a11ypilot, commit 66bb271
- License: Apache-2.0, see third_party/a11ypilot/LICENSE and third_party/a11ypilot/NOTICE
- Used in: app/src/main/java/com/builder/htmlapp/engine/ScreenDsl.kt (compact screen text for the agent)
- Changes: rewritten behind a DslNode interface, secret-looking text masked before any model sees it. No MCP server. Every action still goes through the existing gates.

## llama.cpp (built, not copied)
- Source: https://github.com/ggml-org/llama.cpp, commit 616c931e4b6ea7dc8d3f59e2e056d056ffcbd8af
- License: MIT (the build script prints the head of its LICENSE). Cloned at the pin in CI, never committed.
- Used in: libnova_llama.so (app/src/main/cpp-llama, scripts/build-llama-android.sh), reached through JniLlamaEngine.
- Model: Qwen2.5-1.5B-Instruct Q4_K_M, Apache-2.0, pinned by size and sha256 in LlamaModel. Downloaded by the app, never in git.
- Architectures this pin already carries, checked in its own `src/llama-arch.cpp`: `jais` (line 101), `jais2` (102), `lfm3` (143), `k2-horizon` (186). The K2 Horizon / Jais 3 work needed no pin change; the newer commit the branch had pinned would have dropped 27 architectures this pin has.
