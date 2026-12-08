# Darkener (Fabric, Minecraft 1.21.1)

The Darkener datapack packaged as a mod, plus `/darkener` commands. Works with any dark-world setup that swaps inventories.

## Commands
| Command | Who | What |
|---|---|---|
| `/darkener become [player]` | anyone (self) / op (others) | Tag as a Darkener and open the item picker |
| `/darkener revert [player]` | anyone (self) / op (others) | Remove the Darkener tag (restores them to Survival) |
| `/darkener menu [player]` | anyone (self) / op (others) | Reopen the lightworld-object picker |
| `/darkener recover` | op | Recover every transformed Darkener |
| `/darkener range <blocks>` | op | Hand-off range (default 16) |

The picker is a clickable chat menu (letters, paging, Random, Reset to head); `/trigger dk_pick set 30003` also reopens it.

## Build
Needs JDK 21. In this folder run `gradle build` (Gradle 8.10+), or `gradle wrapper` first then `./gradlew build`.
The jar is `build/libs/darkener-1.0.0.jar`; put it in `mods/` (server and/or singleplayer). Clients do not need it on a server.
Requires Fabric Loader 0.16.5+ and Fabric API. Also loads under NeoForge via Connector (untested).

Gameplay behaviour is documented in `DATAPACK-NOTES.txt`.
