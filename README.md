# RankedMapFinder

Finds ranked Beat Saber maps worth playing for one player: maps to gain pp on,
maps the players ranked just above them beat them on, very technical maps,
challenges, old scores to improve and fan favourites. Everything starts from
the player's comfort level, so nothing is much slower than what they are used to.

Built for the friend in the Discord call who picks the next map while the
streamer plays: double-click a map and its `!bsr` request is on the clipboard,
ready to paste in the stream chat.

Use it with a simple dark GUI, or headless from the command line.

<p align="center">
  <img src="docs/screenshots/top-picks.png" width="820" alt="RankedMapFinder showing top picks">
</p>

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/rival-maps.png" width="420" alt="Rival maps"></td>
    <td align="center"><img src="docs/screenshots/context-menu.png" width="420" alt="Right-click menu on a map"></td>
  </tr>
  <tr>
    <td align="center">Rival maps: what the players just above you beat you on</td>
    <td align="center">Right-click a map to copy its !bsr, open it or hide it</td>
  </tr>
</table>

<p align="center">
  <img src="docs/screenshots/player-search.png" width="520" alt="Finding a player by name">
  <br>Find the player by name: no need to track down their profile link
</p>

## Build a release

- **On your machine:** in IntelliJ IDEA, run the *Build release jar* configuration.
  It produces `target/RankedMapFinder.jar`: one self-contained jar with every
  dependency inside. That single file is all someone needs; they only need
  Java 21 or newer installed, and then double-click it.
- **On GitHub:** go to *Actions → Release → Run workflow* and enter a version
  (e.g. `1.0.0`). GitHub builds the jar and publishes it as a release named
  `RankedMapFinder-1.0.0.jar`, with short instructions for whoever downloads it.
  Pushing a tag such as `v1.0.0` does the same.

**Dark title bar:** FlatLaf uses a small native library for the dark Windows
title bar. The jar's manifest enables native access, so this works
automatically when the jar is double-clicked or run with `java -jar`.

**Developing in IntelliJ IDEA:** use the shared *RankedMapFinder* run
configuration. It passes `--enable-native-access=ALL-UNNAMED` for the same
reason. When started without it, the app skips the native part instead of
triggering Java's "restricted method" warning, so no warning is printed either
way.

## Run

### GUI

Double-click `RankedMapFinder.jar`, or run it without arguments
(`java -jar RankedMapFinder.jar`).

1. Type the player's name, pick the ranking to climb (ScoreSaber or
   BeatLeader) and press *Find maps*. A list of every player with that name
   opens, with their country, rank, pp and accuracy, so you can pick the right
   one (double-click or *Choose*). *Search…* opens the same list at any time.
   A profile link or player id works too, without the list. Everything is
   remembered for next time.
2. One progress bar walks through the three steps: the player's ranked scores,
   the ranked map list, and the players ranked just above them. The first load
   takes about half a minute; the ranked list is then kept for a few hours.
3. Browse the tabs. Hover a map for its details (BPM, NJS, notes per second,
   pass/acc/tech ratings, votes, your score). Click a column header to sort.
4. **Double-click a map** (or press Ctrl+C) to copy `!bsr <key>`. Right-click
   for BeatSaver, the leaderboard, the rivals' scores on it, or to hide it once
   it has been played.
5. After a few plays, press *Refresh*: only the scores are reloaded, so the
   list catches up in seconds.

### The tabs

| Tab             | Shows                                                                     |
|-----------------|---------------------------------------------------------------------------|
| Top picks       | the best mix of pp to gain, rivals to beat, tech and well-liked maps      |
| Rival maps      | maps the players ranked just above you have better scores on              |
| Tech            | the highest BeatLeader tech ratings in your range                         |
| Challenge       | harder than what you usually play, up to a star past your hardest top play|
| Improve         | maps you played where your score is below what you usually get            |
| Fan favourites  | the best voted maps (BeatLeader votes) in your range                      |
| All             | every ranked map in your range                                            |

The columns:

- **You / Expected**: your accuracy on the map, and the accuracy you can be
  expected to get there (a line through your top plays' accuracy against stars).
- **+pp**: how much your *total* pp grows with the expected score. Scores are
  weighted (each next one counts 0.965×), so a play only adds a lot when it
  lands high in your list.
- **Rivals**: how many of the players ranked above you beat your score there.
  The reason says what matching the best of them is worth and how many rivals
  that would pass.

**Star range:** by default from your comfort floor (a quarter of your top 50
plays are below it) to one star past your hardest top play. Change it with the
two star boxes; a refresh keeps your choice.

### Command line

Pass arguments and it runs headless, without a window:

```
java -jar RankedMapFinder.jar -p "YourName" -c rivals -n 10
```

| Option                     | Meaning                                                           |
|----------------------------|-------------------------------------------------------------------|
| `-p`, `--player <name\|id\|link>` | player name, or ScoreSaber/BeatLeader id or profile link (required). A name is searched: one match (or one exact match) is used, otherwise the matches are listed with their ids |
| `-b`, `--beatleader`       | use the BeatLeader ranking (default: ScoreSaber)                  |
| `-c`, `--category <name>`  | `top-picks` (default), `rivals`, `tech`, `challenge`, `improve`, `fan-favourites` or `all` |
| `-n`, `--count <n>`        | how many maps to list (default 25)                                |
| `-r`, `--rivals <g>,<c>`   | players above you to compare with, globally and in your country (default `5,5`) |
| `--min-stars <stars>`      | lowest stars to suggest (default: your comfort floor)             |
| `--max-stars <stars>`      | highest stars to suggest (default: hardest top play + 1)          |
| `-u`, `--unplayed`         | only maps the player has not played                               |
| `-h`, `--help`             | show help                                                         |

Exit code: `0` success, `1` an error occurred, `2` invalid arguments.

## How the pp is calculated

- **ScoreSaber:** stars × 42.117 × the accuracy curve. This matches the site exactly.
- **BeatLeader:** pass, acc and tech pp from the map's three ratings, as in the
  open source BeatLeader server. The live site can differ a few percent, so the
  result is scaled by how the formula compares with the player's own scores.
- For a map already played, the expected score is scaled from the real pp of
  that score, so a score that is already as good as expected never shows a gain.
- Matching a rival is worth exactly the pp the rival got.

When ScoreSaber is the ranking, BeatLeader's tech ratings, NJS, notes per
second, map style and votes are added to the same difficulty where it is ranked
on both, so the Tech and Fan favourites tabs work for ScoreSaber too.

## Speed

All requests are polite: at most 5 per second per site, several at the same
time. Every request has a hard deadline and is retried if it stalls, and when
ScoreSaber or BeatLeader asks to slow down, the app pauses that site for as long
as it asks (showing a countdown) and continues at a lower rate.

## Using the classes in other projects

These classes are self-contained and can be copied on their own (along with
what they depend on):

| Class           | Does                                                            | Depends on                     |
|-----------------|-----------------------------------------------------------------|--------------------------------|
| `ApiClient`     | polite, rate-limited JSON GETs, many at once                    | Jackson                        |
| `RankedMapList` | every ranked difficulty of ScoreSaber or BeatLeader             | `ApiClient`, `RankedMap`, `Json` |
| `PlayerApi`     | player search, profiles, ranked scores, players ranked above someone | `ApiClient`, `RankedMap`, `Json` |
| `PpCalculator`  | ScoreSaber/BeatLeader pp and the weighted total gain of a score | `RankedMap`                    |
| `SkillProfile`  | star range and expected accuracy from a player's scores         | `PpCalculator`, `PlayerApi`    |
| `LinkOpener`    | open a web page in the default browser                          | nothing                        |

On top of these, `MapFinder` loads everything for one player and `Category`
picks, sorts and explains the maps of each tab. The front ends are `Main`
(entry point and command line) and the Swing GUI (`MainWindow`, `PlayerSearchDialog` and `Ui`, using
the dark FlatLaf theme).

All long-running methods follow the same rules, which makes them easy to put
behind a GUI:

- they take an optional progress listener (`null` for none) that reports
  `done / total` counts, ready for a progress bar;
- callbacks run on the calling thread, so run the work on a background thread
  and hop to the UI thread inside the callback (`SwingUtilities.invokeLater`,
  `Platform.runLater`, ...);
- an exception thrown by a listener never breaks the work;
- interrupting the thread cancels the work with an `InterruptedException`.
