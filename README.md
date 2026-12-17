# K2Client 0.9.6

Client mod for Minecraft Java 26.4 with Fabric Loader 0.20.1 and Fabric API 0.169.3+26.4. Replace the previous K2Client JAR in the mods folder. Use on servers that allow automation. Test in a disposable world first.

## Ender pearl travel

Press F7 and open Navigation, or type `#pearls on`, `#pearls off` or `#pearls status`. The setting defaults to on. Carry ordinary ender pearls in the hotbar, offhand or main inventory. The client prefers them in that order and checks temporary inventory swaps. A throw uses a real pearl and can cost health.

- For `#goto x y z`, mining approaches, exploration waypoints and distant drops, K2 considers throws at 10 or more horizontal blocks. Long trips can use intermediate landings.
- The player must be grounded, have at least seven hearts and be off pearl cooldown. K2 stops moving before aiming. It looks for loaded, dry, open 3×3 landing areas and checks the estimated arc for blocks, fluids and entities. Short distances, low health and unsuitable throws use ordinary route planning.
- Once thrown, K2 waits for an observed landing before moving or mining. An unexpected landing or a 200-tick timeout pauses the job for review. Turning pearls off prevents new throws. A pearl already in flight can still teleport you.
- The arc is approximate. Random spread, moving entities, delayed updates, server rules and modified physics can change the outcome. Avoid hazardous terrain. Landing damage is estimated using timing, displacement and health changes. An unrelated hit in the same window may look like landing damage.

## Controls

- `#help`, `#status`, `#pause`, `#resume`, `#stop` and F7 control the active job. Status shows pearls, restored blocks and rejoin attempts.
- `#find sand` searches loaded terrain. `#mine sand` runs until stopped. `#mine sand 64`, `#mine sand 1 stack` and `#mine sand 1 shulker` request 64, 64 and 1,728 new sand items respectively. Stack sizes follow the output item. Comma-separated IDs are supported for item jobs. Standard ore aliases assume ordinary drops. Custom loot tables and Silk Touch can change the result.
- `#goto x y z` targets the player's feet. F7 Navigation controls jumping, sprinting, tunneling, bridging and exploration. Walking routes are limited to loaded terrain and a bounded search budget.
- `#safehome name`, `#safehome off` and `#homecmd home {home}` configure an optional command after completion. `#rtp on`, `#rtp off` and `#healcmd <command>` configure recovery. Server commands must be available to the player.
- `#repair on`, `#repair off`, `#shopcmd <command>` and F7 Tools configure Mending with real XP bottles. If supplies run out, K2 can request the configured shop and wait for bottles. Shop menus require manual selection. On failure K2 pauses and requests the configured home if available.

## Mining and storage

K2 holds the normal attack input on the targeted block and waits for server reconciliation. Sand sweep skips the optional extra mining delay, favors exposed patches with more sand and less sandstone, and uses supported walking steps. Other blocks use the configured delay of 10–60 ticks. Pickup follows matching items within 16 blocks, sticking with one item until collected, gone or stalled. A sweep lasts at most 600 ticks.

### Shulker detection

Use `#shulkers` to show how many boxes the client sees and which slots contain empty boxes. This includes the main inventory, hotbar and offhand. Empty boxes count by quantity regardless of color or display name. During a shulker order the command also reports outstanding empty boxes and any missing packed boxes.

K2 checks live inventory before packing and again before completing the order. If the inventory is temporarily incomplete it stops input and waits up to 100 client ticks for updates. A replacement empty box can fill an unused reservation. A previously packed box needs the same color and amount of the target item, with no mixed contents. If it is missing, return that box and use `#resume`. An empty box cannot replace an already packed one. A server that hides box contents can prevent verification.

### Automatic shulker storage

F7 → Storage → Auto-pack shulkers is on by default. A normal single-output job such as `#mine sand` or `#mine sand 40 stack` can now put loose items into a shulker as the inventory fills. K2 prefers a partially filled box of the same plain item and otherwise uses an empty one. It skips mixed and full boxes. When all slots hold unrelated items, free a slot for the first pickup. Turn Auto-pack off to keep normal jobs from using boxes.

For `#mine sand 1 shulker`, provide one empty shulker per requested box before starting. These jobs still require packing even if automatic storage for ordinary jobs is off. Existing loose sand can be moved into storage to make room. It does not increase the new-item count. Check `#status` for the number stored during the job.

Use survival mode on open, level ground where box placement, breaking and automation are permitted. Keep the box in the hotbar, main inventory or offhand. K2 selects a hotbar box directly or temporarily swaps an inventory box into the hotbar and restores the selection. It waits for placement, transfer and pickup updates before continuing. If a step times out, inspect the indicated slot, container or box location before resuming. A placed box may require manual retrieval. Strict pickup filtering and bulk slot reservation are single-player features.

## Lag recovery

Enable or disable automatic rejoin under F7 Recovery or with `#rejoin on` and `#rejoin off`. K2 watches up to 64 recently confirmed target breaks for another 60 ticks. A return of the same block type excludes the surrounding area. Falling sand and server protections may also cause returns. Ordinary route changes do not count. The fourth detected restoration can trigger one rejoin for this reason per mining job. Four more pause the job. Successful breaks and duplicate resume requests do not erase the total.

A missing acknowledgement for 240 ticks can also trigger a rejoin. K2 waits 200 ticks after its own disconnect and checks the same server and player before resuming. There is a 1,200-tick cooldown and a maximum of three reconnects per job. Unavailable rejoin, user cancellation, kicks, refusals and failed connections do not loop.

## Build and testing

Use Java 25 and Gradle 9.8.0. Run `gradle build` to compile, run the assertion tests and package the JAR. The test suite checks planning and recovery logic. It cannot verify a particular server's teleport handling or inventory synchronization.

## Optional AI mining planner
The F7 AI tab enables the planner and selects among ten configured gateway model names. The gateway endpoint is https://bansos.gratis/v1/chat/completions (assumed OpenAI-compatible; not yet live-tested). Enter your key locally in config/k2client-ai.key (plain text, never share/commit) or set K2_AI_API_KEY in the Minecraft launch environment. Only aggregate mining statistics are transmitted; no chat, coordinates, usernames or server address. Use only on servers where automation is permitted.
The planner runs asynchronously and selects one of three bounded strategies: closest reachable target, higher reachable target, or earlier drop collection. It cannot change vanilla mining speed, packet handling, cooldowns, acknowledgment checks, commands or permissions. Instant-break counts are included in the planning summary, but block-breaking remains deterministic. Existing tool maintenance and recovery are local and unchanged. No AI key or live API connection is required for ordinary mining.
Maximum one request per minute, 256 output tokens requested, 8192 tokens conservatively reserved per request, plus any reported excess. Continuous use at that reservation is about 82.58M tokens in seven days; conservative 100M-token cap across the current and previous seven UTC calendar days. The ledger k2client-ai-usage.json is written before each request and persists across restarts. Failed calls are not refunded. This is a client-side reservation limit, not a guarantee of gateway billing or shared-account consumption. On rate/quota errors, authorization failures, invalid responses, budget exhaustion or unavailable ledger, local mining remains available. On other provider errors, a later scheduled call may try gpt-6.2-sol; no immediate retry. No real API credentials are bundled. Do not delete the ledger to reset the budget. Commands: #ai on, #ai off, #ai status. Gameplay and provider integration require testing.

## API key entry
F7 > AI > API key: paste your own gateway key into the masked field and press Save key. Remove key deletes the locally stored key. The field does not display an existing key. Keys are stored locally in config/k2client-ai.key (plaintext, not encrypted); the environment variable is a fallback if no file key exists. Never share or commit the key file. Saving a key does not reset the usage ledger or provider backoff. AI remains optional.
