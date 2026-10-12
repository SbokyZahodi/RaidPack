# AI builder

Domain: `mods/08-project-y-builder`. The server owns selection capture,
registry/state validation, application, rollback and undo. WorldEdit is optional
and accessed through reflection. The Node bridge owns scene analysis and AI
planning, and has no world-writing or game-control capability.

## Snapshot and geometry

`BuilderSnapshot` captures selection and up to two cells of surroundings on
all axes, reducing the margin to keep at most 131072 cells. Selection remains
limited to 32768 cells. Lossless RLE is x-fastest, then z, then y; unknown chunks
use -1 and are never loaded. There is no cutoff by number of runs.
Immutable captured states and block entity NBT remain on the server for freshness
checks and rollback. No world reads occur in the planning worker.

State descriptions include server collision/outline samples and solid top faces.
These can depend on neighboring blocks; they are samples, not an exhaustive
simulation of dynamic shapes. Registry defaults, allowed property values,
facings and double-block partners accompany the curated ZCraft catalog and
existing palette. The flat ID list is limited to those IDs.

`BuilderModelGeometry` resolves static JSON blockstate variants and model
parents from installed asset resources, transforms model elements and reports
bounds in block units. This works without a client render thread. Multipart,
custom loaders and missing resources remain unknown. Weighted variants and
rotated/dense elements are labeled approximate; dynamic renderers, resource-pack
changes and runtime model data are not covered. Collision and visual bounds
remain distinct.

## Planning and revision

Both backends share `builder-plan.mjs` for the prompt and strict plan expansion.
`builder-scene.mjs` decodes the immutable scene, indexes protruding volumes,
finds integer-height horizontal walking components and supplies exact section
maps. It does not classify room purpose or simulate stairs/player movement.
The model may ask for one batch of up to six exact regions, with a cumulative
65536-cell budget. Requests are partitioned into disjoint parts up to 4096 cells;
unknown geometry stays unknown. Identical parts are deduplicated.

`builder-cycle.mjs` generates a plan, projects changes over the original
snapshot, audits it, and requests a complete replacement after critique.
After auditing, `builder-placement.mjs` fits individual new ZCraft props locally:
up to two horizontal blocks within their original walking component, known
facings, and one vertical block for floor/corner/scatter props. Tabletop props
retain their height. Full-scene audits must strictly reduce the untruncated error
count and introduce no new errors. Plans with more than 60 errors bypass fitting.
Cheap volume checks prune candidates; baseline navigation is reused. The search
checks a three-second deadline between candidates and stops after 256 candidates.
It never drops props, changes construction/fills/zones, moves replacements or
protected anchors, or fits unknown/approximate models. The final source plan,
preview and expanded placements agree. `local_repairs` records accepted moves;
`PROJECT_Y_BUILDER_PLACEMENT=strict` disables fitting for exact-coordinate work.

Fast mode accepts a valid first plan after the deterministic audit. Setting
`PROJECT_Y_BUILDER_REVIEW=thorough` adds composition critique even to a clean plan;
one correction addresses remaining hard failures. Usually one model call, at most three
with inspection and correction. Registry/state failures found by Java return
the compact source plan through its outer two-attempt retry loop. A five-minute
job budget starts at snapshot capture and spans both attempts; it is passed as
remaining `budget_ms` to Node and bounds the HTTP request after bridge startup.
Neither inspection nor correction resets the deadline. CLI calls are limited to
three minutes or the remaining budget, whichever is shorter. Deadline/cancel
signals terminate the active CLI tree and run temporary-file cleanup.

The model brief deduplicates identical default/facing/variant states and omits
repeated catalog IDs/property names; the full audit geometry remains unchanged.

Audits cover known model bounds/intersections, independent server collision intersections, support, existing boundary
openings, connections between entrances, declared functional-zone access and
protected block entities. Unknown/approximate models are reported without
claiming complete visual validation. Decoration cannot replace an existing
structural block at its anchor. Existing entrances are inferred from known
collision clearance into the captured surroundings.

Plans contain `blocks`, inclusive rectangular `fills`, explicit `clears`,
and optional `design.zones` with name, story and access coordinate. Later fills
win, individual blocks override fills; total expanded changes are bounded at
8192. The server expands lower door/plant halves and bed feet; full partner
coordinates cannot collide with explicit entries.

`builder-preview.mjs` renders PNG geometry sheets without external dependencies:
before/after top and after isometric, up to six cuts, prioritizing changed floors.
These are static volumes, not screenshots, textures, lighting or gameplay.
Codex attaches them with `--image`; OpenCode uses text section maps by default
and attaches images when `PROJECT_Y_BUILDER_IMAGES=1` is explicitly enabled
for an image-capable configured model. The model selection is preserved.

OpenCode receives the complete text brief through stdin, not a text `--file`:
attachment processing truncates long JSON lines at 2000 characters, losing
scene sections, model geometry and replacement plans. Only images use `--file`.
Offline bridge checks cover a UTF-8 prompt over one million characters,
both with and without image arguments. Zone format errors identify the field
(including nested access arrays) without weakening coordinate validation.

Final plan, sheet, metadata and audit are exported under
`config/project-y-builder/previews/<uuid>/`. Temporary draft sheets and backend
brief/output files are removed in finally blocks. Final exports are review
artifacts. No real model calls occur during self-tests.

## Commands and transactions

`/ai <description>` and `/ai preview <description>` both enqueue plans awaiting approval.
`BuilderQueue` owns a global FIFO and per-player job ledger: 8 unfinished jobs,
32 retained records. Only the active worker blocks the next planning job; READY
jobs do not. Snapshots are captured when dispatched. Cancelled workers cannot
publish late results; callback identity guards against prior-server-session races.
Active cancellation interrupts the Java HTTP call, whose disconnected response
aborts the Node CLI process tree; normal finally blocks remove temporary files.

**B** opens a Modern UI manager showing live server snapshots and individual
approve/cancel/undo actions. The dedicated `examplemod:builder` network channel
checks direction, operator permissions, ownership and job state. Client rows are
read-only representations. Commands accept job IDs: `/ai apply [id]`,
`/ai cancel <id>`, `/ai undo [id]`, `/ai revise [id] <changes>`;
`/ai discard` cancels the last ready plan and `/ai status` lists the ledger.
Revisions enqueue fresh-snapshot work; an unapplied source is cancelled only
after the new request is accepted. Every applied job retains its own guarded
before/after undo record. Plans/history are session-only.

Freshness checks cover captured states, original NBT, dimension and newly loaded
surroundings. Application protects containers/unknown data blocks, denied technical blocks
and fluids. It stages all changes before survival and neighbor updates, checks
resulting states/data, and restores the captured scene on synchronous failure.
Undo refuses to overwrite changes since the build, including container data,
and restores in the original dimension. These checks do not guarantee future
scheduled ticks or dynamic behavior of third-party mods.

Each server session owns a loopback Node process, ephemeral port and bearer
token. READY has a 20-second startup deadline. Shutdown terminates the bridge
and descendants; parent stdin EOF also stops Node. CLI calls have three-minute
individual deadlines; HTTP covers only the remaining five-minute job budget.
OpenCode retries transient transport/API errors, timeout, exhausted output,
missing text or malformed JSON once within the remaining job budget. Auth,
billing and configuration failures are terminal. Cancellation interrupts the
CLI tree and backoff; retry never changes the selected model or weakens audit.

OpenCode reads the model from its bridge-scoped `opencode.json` (bundled default:
`opencode-go/deepseek-v4.1-flash`); `PROJECT_Y_BUILDER_MODEL` takes precedence.
The bundled DeepSeek and GLM Go models use `reasoningEffort: medium`.
`PROJECT_Y_BUILDER_VARIANT` explicitly overrides model reasoning options.
The CLI emits completed reasoning parts with `--thinking`; until then the last
event can remain `step_start` even while the model reasons. Timeout diagnostics
describe this as processing rather than an idle session. Its scoped config denies tools.
For the bundled Go DeepSeek model, the bridge sets the child-only
`OPENCODE_EXPERIMENTAL_OUTPUT_TOKEN_MAX=65536` unless explicitly overridden.
The CLI's 32000-token default can be exhausted entirely by reasoning, leaving
no JSON text. Other models retain their default budgets. JSONL API errors and
`step_finish.reason=length` reject the response even with exit code zero or a
complete-looking JSON prefix. Timing logs include finish reason and token usage.
Offline checks cover these failures, including a final event without a newline.
The planning prompt carries compact state tuples: overrides over defaults,
visual/collision bounds and uncertainty/partner flags. All distinct orientations
and allowed/editable values remain available, without sending internal mesh
boxes. Bounds are conservative envelopes, not solid geometry. Full scene,
collision and visual meshes stay unchanged for local fitting/audit. Regression
checks cover compaction without mutation, recovery, permanent errors, retry caps,
cancellation and shared deadlines. `--smoke-test <context.json>` runs the full
non-game pipeline with real model calls and automatically removes its exports.
Codex defaults to `gpt-5.6-terra` / `medium`, configurable with
`CODEX_MODEL` / `CODEX_REASONING`. CLI overrides:
`OPENCODE_CLI_PATH` and `CODEX_CLI_PATH`.

Offline model/scene/bridge tests are wired into Gradle check. Build and automated
non-game tests belong to the agent; all testing inside Minecraft belongs to
the user under `PROJECT_RULES.md`.

## FramedBlocks integration

Optional reflection integration lives in `builder/compat/FramedBlocksCompat`.
It targets the installed 9.x API without a compile-time mod dependency. Eight
single-camo shape IDs are filtered through the runtime registry. Geometry catalogs
enumerate up to 256 combinations of editable orientation/type properties;
derived solid/glowing/skylight and waterlogged state are excluded from editing.
The scene palette distinguishes materials on existing frames. Static model data
is cached per server session; dense visual meshes are summarized only in the
model brief, while full boxes remain available to the bridge audit.

Plans carry a string `camo` on blocks/fills. The bridge validates shape/material
and editable properties; Java validates the material allowlist again and uses
BlockCamoContainer.Factory.fromItem with FramedBlockEntity.setCamo. Application
verifies orientation is unchanged, then checks actual post-camo states/materials
after neighbour updates. Ordinary supported FramedBlockEntity shapes can be
explicitly edited/cleared; all original NBT remains in freshness/rollback/undo
snapshots. Other entities retain full protection. Outline voxels give approximate
sloped previews; they do not reproduce the dynamic renderer or arbitrary curves.

Offline checks include FIFO/ownership/cancel/session/history invariants, full
orientation matching, material fill expansion/rejection, single-call fast mode,
explicit thorough review, collision checks with unknown visual meshes, abort
cleanup, and bytecode inspection of the installed FramedBlocks API and assets.
