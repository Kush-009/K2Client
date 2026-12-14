# K2Client 0.4.0
Experimental Minecraft 26.4 Fabric mod for integrated single-player and localhost test servers only.

F7 opens Miner, Navigation, Recovery and Settings. Navigation has Tunnel, Bridge and Explore toggles, enabled by default. #mine hopper, #mine crafter, #mine quartz 64, #mine diamond_ore, #goto x y z, #pause, #resume, #stop, #status, #rtp on/off, #healcmd heal/off.

The search scans loaded chunks at every world Y level, including buried targets. Weighted A* prefers walking over excavation or bridging. Tunneling handles ordinary natural terrain using suitable hotbar tools, with stair-step descent and ascent where clearance permits. It will not mine protected blocks, fluids, or target blocks as route obstructions. Bridges use ordinary placement interactions with spare building blocks in the hotbar, and wait for confirmed solid support. Exploration selects loaded frontier destinations, walks there, and rescans newly loaded chunks, with a 24-area limit. If local RTP is enabled, it takes priority (up to 10 attempts); the server must provide the command. Quartz aliases use nether RTP.

Limitations: not a complete Baritone replacement. No straight-down digging, arbitrary excavation, fluid crossing, ladder or swimming navigation, guaranteed route to every target, remote chunk access, guaranteed item collection, saved waypoints, player following, farming or schematics. Search only sees data actually loaded by the client. The bridge is limited to adjacent full-block support at the same height. No public-server automation or bypass. In-game testing required.

Build: Java 25, Gradle 9.8.0, gradle build. CI runs custom assertion suites and uploads jars on success.
