# AI builder

The `/ai <description>` command is server-authoritative. It reads the active
WorldEdit selection through a reflection-only compatibility adapter, sends its
immutable snapshot to the loopback-only bridge, then validates and
automatically applies the plan. Only `/ai preview <description>` and revisions
store pending plans; `/ai apply` validates and places those. The default bridge
(`opencode-bridge.mjs`) invokes the local OpenCode CLI with DeepSeek 4.1 Flash,
using the desktop CLI credentials rather than a raw API key. `/ai undo`
restores the last build of the current session.

The bridge is intentionally local: it is for a single-player world or a server
hosted on the same PC as OpenCode. WorldEdit remains an optional external mod.

`BuilderSnapshot` captures lossless RLE (x fastest, then z, then y), including
air and `-1` for unknown chunks. There is no 4000-run cutoff. The selection
remains limited to 32768 cells; surroundings extend up to 8 horizontal and 6
vertical blocks. Radius decreases to keep the full snapshot under 131072 cells.
Collision-derived walkability is captured on the server thread. The worker and
Node only inspect immutable data and never load chunks.

`builder-scene.mjs` provides strict region reads (4096 cells per returned part) and
summaries of floor levels and same-height connected walking components,
including connections to surrounding spaces. These are not room-purpose or
stair-navigation classifiers. The full selection is supplied immediately.
Walkability uses lossless RLE rather than lists of every walkable coordinate.
The model can request one batch of up to six additional surrounding regions;
the total budget is 65536 cells, with identical parts deduplicated. It then
must submit a plan using the plan-only schema. The usual flow takes two model
calls (plan and visual review), or three with additional inspection.
Oversized region requests are automatically partitioned along their longest
axis into disjoint parts of at most 4096 cells, preserving the full requested
geometry. Bounds validation and the cumulative budget still apply.
The entire raw snapshot is not dumped into its prompt.

`BuilderVisualModels` runs only on the local client's render thread. It samples
baked vertex bounds for catalog directions and snapshot states (1536 states,
four seeds). States with a BER or unsupported renderer remain unknown. ModelData,
dynamic geometry and all random variants cannot be guaranteed by this sample.
Dedicated servers have no client model capture and use explicit unknown bounds.
Server registry/state validation remains authoritative.

The bridge renders geometric PNG contact sheets (before/after, top/isometric,
up to six floor cuts) with a dependency-free CPU rasterizer and PNG encoder.
It attaches these images to a separate model visual revision call, together
with exact regions around every proposed change. Revised edits outside inspected
regions are rejected. Final PNGs and the compact plan are exported to
`config/project-y-builder/previews/<request-uuid>/`. Temporary draft images are
removed in `finally`. The PNGs show bounding volumes, not textures, light,
animations or a Minecraft screenshot; unknown new models are orange placeholders.
`preview.json` describes orientation, floor cuts and omitted floors.

`/ai preview` reports the pending plan and export path; `/ai revise <changes>`
captures fresh context and supplies the previous compact plan and request.
`/ai discard` clears the pending plan without changing the world. Plans are
scoped to the server session and player, and cannot be applied from disk after
restart. Final exports remain as review artifacts.

The model returns a semantic design with entrances and functional zones plus
deterministic block primitives: fills, hollow boxes, lines, repeats, mirrors, clears and
individual detail blocks. The Node bridge expands those operations. The server
validates registry IDs and states, preserves existing entrances and block
entities, and checks projected two-block-high reachability from entrances to
all declared zones. Semantic failures are returned to the retry loop together
with the compact source plan.

Application is transactional. Selection and surroundings fingerprints reject stale plans.
Clears, structural blocks and dependent decoration are staged without premature
neighbor updates; failed placement or survival validation restores the original
states. Undo restores states in reverse order.

Each server session owns its Node process on an OS-assigned loopback port with
a bearer token. Startup waits for READY, with a twenty-second deadline. Server
stopping terminates the process and children; parent stdin EOF also shuts down
Node. Old bridges are never reused.

Non-game validation: `node mods/08-project-y-builder/src/main/resources/opencode-bridge.mjs --self-test`
(no quota used) and the Codex bridge self-test
`node mods/08-project-y-builder/src/main/resources/codex-bridge.mjs --self-test`.
Run them manually; the module's Java tests are wired into Gradle `check`.

`--smoke-test` requests a small real plan and validates it without Minecraft; it
spends model quota. The OpenCode bridge writes the brief to a temp file attached
with `--file` (the prompt exceeds the Windows command-line limit) and reads the
plan from the `text` parts of `opencode run --format json`. Each bridge attempt
has a ten-minute deadline, with an eleven-minute HTTP deadline. Timeout messages
include the last JSONL processing stage. The configured model is preserved.

## Backends

`PROJECT_Y_BUILDER_BACKEND` selects the bridge: `opencode` (default) or
`codex`. Both keep the same loopback HTTP protocol, prompt, validation,
retry-loop, timings and HTTP deadlines. `BuilderBridge` copies the selected
resource to `config/project-y-builder/` on startup and launches it with a fresh
bearer token.

### OpenCode (default)

- The plan is generated by `opencode run --format json` instead of `codex exec`.
- Default model: `opencode-go/deepseek-v4.1-flash`. Override with
  `PROJECT_Y_BUILDER_MODEL`; CLI path override is `OPENCODE_CLI_PATH`; an
  optional reasoning variant is `PROJECT_Y_BUILDER_VARIANT`. The repo-root
  `opencode.json` pins the same model for regular OpenCode sessions.
- The full brief travels via a temp file attached with `--file`, the run message
  is a short instruction, and the bridge-scoped
  `config/project-y-builder/opencode.json` (from `builder-opencode.json`) denies
  `bash`/`edit`/`task`/`webfetch`/`websearch` so the plan arrives as text only.
- The plan is read from the `text` parts of the JSON event stream, then goes
  through the same `validatePlan` expansion and server-side validation as any
  other backend.
- Resources: `opencode-bridge.mjs` (bridge) and `builder-opencode.json`
  (bridge-scoped config copied to `config/project-y-builder/opencode.json`).
- Non-game validation: `node .../opencode-bridge.mjs --self-test` (no quota).

### Codex (optional)

- The plan is generated by `codex exec` using the signed-in desktop Codex
  account; it does not use an OpenAI API key. Default model is `gpt-6-astra`
  with `medium` reasoning; override with `CODEX_MODEL` / `CODEX_REASONING`.
- `plan-schema.json` is passed through `--output-schema` when available.
- Resource: `codex-bridge.mjs`.

The image input and output schema flags of the Codex CLI are documented in the
[official Codex CLI reference](https://learn.chatgpt.com/docs/developer-commands?surface=cli).
