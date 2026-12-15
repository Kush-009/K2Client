# K2Client 0.6.1
Minecraft 26.4 Fabric experimental local automation. Supports integrated single-player, localhost and explicitly operator-approved hosted servers.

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
F7 > Tools: Auto Mending, XP shop request, repair target (default 80%), server shop command. Settings > durability reserve (default 12). #repair on/off and #shopcmd <command>. Monitor active tool before mining; use actual XP bottles from inventory via ordinary offhand swaps and item interactions. Keep tool equipped, restore original offhand where possible, resume on observed repair. Stop on missing progress or bottle limit. If no Mending or repair fails, request configured safe home and pause. With no bottles, issue server shop command once (default /shop), then wait for XP bottles. Shop GUIs require manual selection; a supported direct in-game currency purchase command may be configured explicitly for an approved server. No real-money purchases. Remote automation requires server operator approval. In-game verification required.

## Hosted private servers
On your own server, run the following vanilla commands as operator (or without the leading slash in the hosting console):

    /team add k2_automation
    /team join k2_automation YOUR_MINECRAFT_USERNAME

The client accepts the server's synchronized team membership as opt-in permission; no server mod is needed. Joining this team may replace an existing scoreboard team. Use only on servers where the operator permits automation. Shulker packing, strict pickup filtering and bulk reservation are still integrated single-player features.

## Search changes
The scanner now visits loaded 16-block sections in order of minimum distance to the player, stops early when a nearby reachable match is found, and reports section progress. Starting Find, Mine or Navigate from F7 closes the screen so input is no longer blocked. Search still cannot see blocks that are not transmitted by the server. Test using a visible sand block near the player in a disposable survival world; gameplay verification is pending.
