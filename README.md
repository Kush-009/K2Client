# K2Client 0.6.6
Minecraft 26.4 Fabric experimental local automation. Supports single-player and multiplayer, including remotely hosted servers. Use automation only where permitted.

## Commands
- #help lists commands. #mine sand 1 or #mine sand 1 item = 1 new item. #mine sand 1 stack = 64. #mine sand 1 shulker = 1728 packed sand (one empty shulker required in inventory). #mine sand with no quantity runs until stopped. Stack sizes use the output item's actual stack limit.
- #safehome name (or number), #safehome off, #homecmd home {home}. On successful quantity completion, request the configured command. A compatible local plugin or command is required. No teleport is guaranteed.
- #find <block[,block]>, #goto x y z, #pause, #resume, #stop, #status, #rtp on/off, #healcmd <command>.
- F7 Miner quantity unit selector; Storage tab for safe home, command template, drop collection, target-only filter and bulk reservation.
 
## Inventory and drops
The job measures net new matching items, not merely broken blocks. Standard ore drop aliases use normal non-Silk-Touch outputs; unusual loot tables, Silk Touch, smelting and crafting are not automatically resolved. Netherite ingots are crafted, not a mineable block. Mine ancient debris instead.
After mining, try to walk to nearby matching dropped items (bounded search/time; normal pickup). For mass jobs (unlimited or at least 64 of a supported bulk block), distribute existing matching stacks one item per empty slot, with no item creation. The integrated server can filter other dropped items for the local mining player and pack matching items into selected empty shulkers already in the inventory, using an inventory transaction rather than physically placing boxes. Packing, strict pickup filtering, and reservation require integrated single-player, not localhost multiplayer. Existing unrelated items remain. Packing uses existing empty boxes and pauses if moved or contaminated. No automatic crafting. No guarantee every scattered item is reachable.

Navigation: weighted A*, tunnels through supported terrain, stair steps, supported bridging and bounded exploration. RTP uses the server's own command. All features are experimental; test in disposable worlds.

Build: Java 25, Gradle 9.8.0, gradle build. GitHub Actions uploads JAR on success.

## Tool maintenance
F7 > Tools: Auto Mending, XP shop request, repair target (default 80%), server shop command. Settings > durability reserve (default 12). #repair on/off and #shopcmd <command>. Monitor active tool before mining; use actual XP bottles from inventory via ordinary offhand swaps and item interactions. Keep tool equipped, restore original offhand where possible, resume on observed repair. Stop on missing progress or bottle limit. If no Mending or repair fails, request configured safe home and pause. With no bottles, issue server shop command once (default /shop), then wait for XP bottles. Shop GUIs require manual selection; a supported direct in-game currency purchase command may be configured explicitly for an approved server. No real-money purchases. Use automation only where permitted. In-game verification required.

## Multiplayer
No localhost or scoreboard-team check is required. Use on servers where automation is permitted. Shulker packing, strict pickup filtering and bulk reservation remain integrated single-player features.

## Search changes
The scanner now visits loaded 16-block sections in order of minimum distance to the player, stops early when a nearby reachable match is found, and reports section progress. Starting Find, Mine or Navigate from F7 closes the screen so input is no longer blocked. Search still cannot see blocks that are not transmitted by the server. Test using a visible sand block near the player in a disposable survival world; gameplay verification is pending.

## Bulk patch mining
For sand, gravel, dirt and supported bulk materials, map nearby loaded sections in a 64-block horizontal radius, cache up to 4096 matching positions, prioritize visible reachable faces, update nearby positions after a break, and collect scattered drops after batches of up to eight blocks. The cache persists between collection passes. Unreachable targets are skipped during the current scan. Sand/gravel columns are mined from the top when possible and the player's immediate support is avoided. No new server-side setup. Runtime testing remains required.

## Mining pace
F7 > Miner > Mining delay: 10–60 ticks, default 20 (one second at 20 TPS). After a locally observed break, pause movement and wait before mining or tunneling again. If the block returns during that interval or the game refuses to start mining, pause the task rather than retrying or attempting to bypass server rules. Falling blocks can also trigger a conservative pause. This is not an authoritative server acknowledgment. Use automation only with server permission; if manual mining is denied, check claim protection, game mode and operator rules. Bulk cache remains enabled.

## Instant-break tools
The mining controller now observes block changes immediately after vanilla startDestroyBlock/continueDestroyBlock and holds the current target until the configured mining delay has elapsed. This avoids duplicate continuation and cancellation for instant-break tools and defers target counting and pickup scheduling. The local block state is not an authoritative server acknowledgment; if a block is restored or the area unloads, pause and check server permissions. Normal cooldown and bulk caching remain unchanged. Use only where automation is permitted.

## Server-confirmed mining
The mining controller observes vanilla prediction sequence numbers and waits until the server acknowledges the relevant sequence and vanilla reconciliation has completed. It also retains the configured mining cooldown. Restored blocks, missing acknowledgement, or an unloaded target cause a pause rather than automatic retries. Acknowledgement alone does not mean a break was accepted; the reconciled block must also differ from the original. The new mixin is read-only and does not alter server packets or mining speed rules. Test in-game on a permitted server.
