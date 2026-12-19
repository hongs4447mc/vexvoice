# Changelog

## 0.1.8
* **Attack / stop attacking by player name.** "attack Steve", "kill Alice", "go after Notch", "Eastboy team attack Bob";
  "stop attacking Steve", "don't attack Steve", "leave Steve alone", "stop attacking", "cease fire", "stand down".
  Works with the existing per-player team resolution (one led team = no team name needed; several = asks which).
* New `TargetCommands` class (parser + spoken-name matcher, no Minecraft types, unit-tested): number words become digits
  ("hongs four four four seven" -> Hongs4447), case/underscores ignored, small mishearings and sound-alikes tolerated.
  Exact names win; any approximate match is used only if it is the single plausible player, otherwise nothing is attacked and the
  leader is asked to repeat the name.
* Safety: never targets the speaker or the team's own bots; `protectedPlayers` config list; `voiceAttack=false` switches it off;
  "stop attacking <name>" only clears bots currently on that player.
* VexBot hooks found by reflection with a diagnostic dump of VexBot's attack/target methods when none match; optional
  `attackCommand` / `stopAttackCommand` server-command templates as a fallback. The target is read back with `getAttackTarget`
  and VexVoice says so if VexBot did not confirm it.
* New tests: `TargetTests` (parsing, name matching, resolver integration, end-to-end against test doubles of VexBot).

## 0.1.6
* **Per-player team resolution.** "Follow me" / "Retreat" / "Stop" / goto / set-base no longer need a team name:
  one led team → used automatically; several → asks which (per-player pending order with timeout);
  none → refused with an explanation. New class `TeamResolver` (no Minecraft types, unit-tested).
* Removed the global `defaultTeam` fallback (it ignored who was speaking).
* Leader entries are bound to player UUIDs on first speech (rename-safe, blocks username takeover).
* Config saved atomically (temp file + move). New `pendingTimeoutSeconds`.
* "save <place> here" now requires being a leader of some team.
* Non-leaders get a one-time in-game explanation; denial log text corrected (it still said "operator").
* More logging: speaker + UUID, team resolved, permission granted/denied, command executed.
* Pending state is dropped when a player disconnects.
* Extra spoken synonyms for follow/retreat/stop; `voicechat_api` minimum lowered from 2.6.27 to 2.6.20
  (the Simple Voice Chat 2.6.22 JAR bundles API 2.6.20, which 0.1.7 would have rejected).
* Source reconstructed from the 0.1.7 JAR (decompiler); two decompiler failures hand-fixed
  (`VoiceLeaderCommands.proxyObjectMethod`, one generic type).
