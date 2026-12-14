# K2Client 0.3.0
Experimental Fabric 26.4 client for single-player and localhost only.

Press F7 to open the settings screen. Four tabs, local status, editable targets and quantity, navigation, recovery, and saved settings. Default key can be rebound through Minecraft controls. Escape closes the screen; automation releases movement while screens are open.

Commands: #find hopper,crafter; #mine quartz 64; #goto x y z; #pause; #resume; #stop; #status; #rtp on/off; #healcmd heal/off.

New: bounded A* on loaded full-block ground, one-block ascents and descents, jump/sprint controls, stuck replanning, hotbar tool choice and durability reserve, hotbar food recovery, inventory-full stop, mining count, compact route HUD, scan radius/budget controls. RTP and heal require a compatible local plugin. The HUD draws a small top-down path, not an in-world overlay. Mining count is target disappearance, not verified item collection.

Limitations: no tunneling, bridging, swimming, ladder navigation, far/unloaded route generation, farming, player following, schematics, saved waypoints, or automatic chunk exploration. Those are not implemented. UI uses custom panels with vanilla interactive widgets, not Feather assets. Compile and in-world tests required. No anti-cheat bypass or public-server automation.

Build: Java 25, Gradle 9.8.0, gradle build. CI uploads JAR if successful.
