# K2Client 0.2.0 — experimental Fabric mod

Minecraft Java 26.4. Automation is limited to integrated single-player worlds and localhost test servers; no public-server support or anti-cheat bypass.

## Commands
- `#find hopper,crafter`: scan loaded chunks within 32 blocks horizontally and report nearest match.
- `#mine quartz`: search and mine visible, reachable matching blocks using the held tool, then repeat. For distant targets, attempt a simple level-ground approach; stops if obstructed or unsafe. This is not full Baritone pathfinding.
- `#mine hopper,crafter`: multiple targets. `quatz` resolves to nether quartz ore.
- `#pause`, `#resume`, `#stop`, `#status`, `#help`.
- `#rtp on/off`: optional local server plugin commands; disabled by default. Ten attempts, 30-second cooldown. First target supplies dimension hint.
- `#healcmd heal` or `#healcmd off`: optional local server recovery command. Lava, health loss or low health pause mining; recovery requires real healing.

Use an appropriate held tool. No auto tool selection, inventory management, full obstacle navigation or guaranteed drop collection yet. No mining through walls. Minecraft API integration is unverified until CI and in-game tests pass.

## Build
Java 25 and Gradle 9.8.0: `gradle build`. GitHub Actions runs tests and uploads the built JAR if successful. No Gradle wrapper included. Install Fabric API with the mod.
