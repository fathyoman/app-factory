# Third-party code in Nova

Every entry keeps its license text under third_party/. Free and open source only.

## a11ypilot (adapted)
- Source: https://github.com/azizahmed45/a11ypilot, commit 66bb271
- License: Apache-2.0, see third_party/a11ypilot/LICENSE and third_party/a11ypilot/NOTICE
- Used in: app/src/main/java/com/builder/htmlapp/engine/ScreenDsl.kt (compact screen text for the agent)
- Changes: rewritten behind a DslNode interface, secret-looking text masked before any model sees it. No MCP server. Every action still goes through the existing gates.

## llama.cpp (built, not copied)
- Source: https://github.com/ggml-org/llama.cpp, commit 4625240437c6821ee5c2da99e12d4817c6a8f07f (includes K2 Horizon / Jais 3 support from #29535)
- License: MIT (the build script prints the head of its LICENSE). Cloned at the pin in CI, never committed.
- Used in: libnova_llama.so (app/src/main/cpp-llama, scripts/build-llama-android.sh), reached through JniLlamaEngine.
- Model files remain downloaded on demand and are not stored in git. K2 Horizon Jinja templates are applied through llama-common for Jais 3.
