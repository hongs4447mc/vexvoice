# VexVoice Commander 0.1.8

Server-side Fabric extension that lets players command **VexBot** teams by voice through
**Simple Voice Chat**. Offline speech recognition (Vosk). No separate app, nothing to install on clients.

Built for: Minecraft 1.21.11 · Fabric Loader ≥ 0.19.3 · Fabric API · VexBot ≥ 3.3.16 · Simple Voice Chat (any build whose bundled `voicechat_api` ≥ 2.6.20) · Java 21.

## Install
1. Put `VexVoice-Commander-0.1.8+mc1.21.11.jar` in the server's `mods/` folder next to VexBot, Simple Voice Chat and Fabric API.
2. Remove the older VexVoice jar.
3. Start the server. The first start downloads the Vosk speech model into `config/vexvoice/runtime`.
4. Assign leaders (below). Existing `config/vexvoice/vexvoice.properties` is kept; leader lists carry over.

## Leaders (operators run these; permission level 2)
```
/vexbot team Eastboyteam leaders Hongs4447          add a leader
/vexbot team Eastboyteam leaders list               list leaders
/vexbot team Eastboyteam leaders remove Alice       remove
/vexbot team Eastboyteam leaders set Hongs4447      replace all
/vexbot team Eastboyteam leaders clear              remove all (team becomes locked)
```
* A team can have many leaders; a player can lead many teams.
* Only leaders can voice-control a team. **Being OP grants nothing.** A team with no leaders is locked.
* Leaders are stored by name and linked to the player's **UUID the first time they speak**. After that a renamed
  account is still recognised, and a different account that takes over the old username is not.
* Stored in `config/vexvoice/vexvoice.properties` (`leaders.<team>`, `leaderid.<team>.<name>`), written atomically.

## Speaking
| You lead | You say | Result |
|---|---|---|
| exactly one team | "Follow me" / "Retreat" / "Stop" / "Go to the water elevator" | that team obeys, no team name needed |
| several teams | "Follow me" | VexVoice asks *"Which team do you want to command? A, B, or C?"* — answer with the team name |
| no team | anything | refused: "You are not a voice leader of any VexBot team." |
| any | "Eastboy team, follow me" / "Void, retreat" | explicit team, runs at once if you lead it |

* The pending question is **per player**, times out (default 20 s, `pendingTimeoutSeconds`), and says "cancel / never mind" to drop it.
  A new order replaces an unanswered one. Three unclear answers cancel it.
* Team names are matched forgivingly (case, spaces, underscores, punctuation, aliases, near-spellings), but matching
  can never grant access: naming a team you do not lead is refused, never redirected to one you do.
* Close/ambiguous names ask you to repeat instead of guessing.
* **Attack by name** (like a real player): "attack Steve", "kill Alice", "go after Notch", "Eastboy team, attack Bob".
  **Stop**: "stop attacking Steve", "don't attack Steve", "leave Steve alone", or just "stop attacking" / "cease fire" / "stand down" for everyone.
  Names are matched against the players online (and VexBot bots): case, underscores and number words are handled
  ("hongs four four four seven" = Hongs4447, "steve ninety nine" = Steve_99) and small mishearings are tolerated.
  A name that could be two players ("steve" with Steve_99 and Stevie online) attacks **nobody** and asks you to repeat it.
  Never targets the speaker, the team's own bots, or anyone in `protectedPlayers`. "stop attacking <name>" only releases
  bots that are actually on that player.
* Other voice orders unchanged: "all teams follow me", "save <place> here", "set base here", "go to <place>", "regroup".
* Players who lead no team are not transcribed (privacy + CPU). They get a one-time in-game explanation instead.
  Add a name to `allowedPlayers` (or set `requireOperator=false`) if you want spoken refusals for non-leaders too.

## Config (`config/vexvoice/vexvoice.properties`)
`requireOperator` (name kept for compatibility: when true only leaders/`allowedPlayers` are transcribed) · `allowedPlayers` ·
`wakeWord` · `retreatDistance` · `pendingTimeoutSeconds` (5–120) · `fuzzyTeamMatching` · `feedback` ·
`voiceAttack` (default true) · `protectedPlayers` (comma list, never targetable) · `attackCommand` / `stopAttackCommand` (optional, see below) · `aliases.<team>` · `location.*` · `base.*`. The old global `defaultTeam` is **no longer used** (ignored if present).

## Attack orders and VexBot's API
VexVoice calls VexBot through reflection (VexBot's jar is not needed to build). For attack orders it looks for
`vexbot.bot.BotManager.setAttackTarget(String bot, String target)` and a matching clear method
(`clearAttackTarget(String bot)` etc.), and checks the result with `getAttackTarget`. If VexBot's methods are named differently
the server log prints every attack/target method it found (`No attack-target setter found ... methods it does have: ...`).
As a no-recompile fallback set a server command template in `vexvoice.properties`, e.g.
`attackCommand=<your vexbot command> {bot} {target}` and `stopAttackCommand=<...> {bot}` (placeholders `{team}`, `{bot}`, `{target}`;
values are validated so a player name can never inject extra command text). When a template is set it is used instead of the API.

## Logs
`Receiving … microphone audio` → `Started offline speech recognition session` → `Recognized speech from X: …` →
`Voice command from X (uuid)` → `Team resolved …` / `Denied: …` → `Permission granted … executing` or errors.

## Build and test (no Gradle needed)
```
mkdir -p libs && cp <path>/voicechat-fabric-1_21_11-*.jar libs/voicechat.jar
scripts/build.sh                                   # -> dist/VexVoice-Commander-0.1.8+mc1.21.11.jar
OLD_JAR=<0.1.7 jar> scripts/run-tests.sh           # tests run from any directory
```
Source note: no source ZIP existed for 0.1.7, so this tree was **reconstructed from the 0.1.7 JAR with a decompiler**
(variables are still named `var1…` in untouched files) and then modified. See CHANGELOG.md.
