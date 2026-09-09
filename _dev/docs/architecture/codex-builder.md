# Codex builder

The `/ai <description>` command is server-authoritative. It reads the active
WorldEdit selection through a reflection-only compatibility adapter, sends its
bounds and palette to the loopback-only `codex-bridge.mjs`, then validates the
returned relative block list before placing it. The bridge invokes the local
Codex CLI authenticated by the desktop account; it does not use an OpenAI API
key. `/ai undo` restores the last build of the current session.

The bridge is intentionally local: it is for a single-player world or a server
hosted on the same PC as Codex. WorldEdit remains an optional external mod.

Context includes exact RLE geometry (x fastest, then z, then y, including air),
derived floor/boundary/entrance data, player orientation, protected block
entities and a sparse two-block halo outside the selection. The modded catalog
is request-ranked and includes property values instead of dumping the registry.

The model returns a semantic design with entrances and functional zones plus
deterministic block primitives: fills, hollow boxes, lines, repeats, mirrors, clears and
individual detail blocks. The Node bridge expands those operations. The server
validates registry IDs and states, preserves existing entrances and block
entities, and checks projected two-block-high reachability from entrances to
all declared zones. Semantic failures are returned to the retry loop together
with the compact source plan.

Application is transactional. A selection fingerprint rejects stale plans.
Clears, structural blocks and dependent decoration are staged without premature
neighbor updates; failed placement or survival validation restores the original
states. Undo restores states in reverse order.

Each server session owns its Node process on an OS-assigned loopback port with
a bearer token. Startup waits for READY, with a twenty-second deadline. Server
stopping terminates the process and children; parent stdin EOF also shuts down
Node. Old bridges are never reused.

Non-game validation: `node mods/08-project-y-builder/src/main/resources/codex-bridge.mjs --self-test`.

`--smoke-test` requests a small real Codex plan and validates it without
Minecraft; it uses the signed-in account's quota. Codex has a ten-minute
deadline, with an eleven-minute HTTP deadline. Timeout messages include the
last JSONL processing stage. The configured model and reasoning effort are preserved.
