# RankedMapFinder

Finds ranked Beat Saber maps worth playing for one player: maps to gain pp on,
maps the players ranked just above them beat them on, very technical maps,
challenges, old scores to improve and fan favourites. Everything starts from
the player's comfort level, so nothing is much slower than what they are used to.

Built for the friend in the Discord call who picks the next map while the
streamer plays: listen to a map's preview, queue it, and double-click it to put its
`!bsr` request on the clipboard, ready to paste in the stream chat. The Climb page
plans the fewest maps to pass the next players, and the Stats page shows rank,
accuracy and strengths in graphs.

<p align="center">
  <img src="docs/screenshots/maps-playing.png" width="820" alt="Maps: top picks with a song preview playing">
</p>

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/climb.png" width="420" alt="Climb"></td>
    <td align="center"><img src="docs/screenshots/stats.png" width="420" alt="Stats"></td>
  </tr>
  <tr>
    <td align="center">The fewest maps to pass the next rival, at the accuracy you usually get</td>
    <td align="center">Rank over the last 90 days, accuracy by stars and strengths by style</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/queue.png" width="420" alt="Queue"></td>
    <td align="center"><img src="docs/screenshots/stats-graphs.png" width="420" alt="Where the pp is"></td>
  </tr>
  <tr>
    <td align="center">A queue for the stream: copy the next request, save it as a playlist</td>
    <td align="center">Click a graph to see those maps: a style, or the star band with the most pp</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/overview.png" width="420" alt="Overview"></td>
    <td align="center"><img src="docs/screenshots/rivals.png" width="420" alt="Rivals"></td>
  </tr>
  <tr>
    <td align="center">Comfort zone, pp to gain, the next rival and the ranked pool by stars</td>
    <td align="center">The players ranked just above you, and the maps they beat you on</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/details.png" width="420" alt="Map details"></td>
    <td align="center"><img src="docs/screenshots/search.png" width="420" alt="Find a player by name"></td>
  </tr>
  <tr>
    <td align="center">Everything about a map: what each accuracy is worth, and the rivals ahead</td>
    <td align="center">Find the player by name: no need to track down a profile link</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/menu.png" width="420" alt="Right-click menu"></td>
    <td align="center"><img src="docs/screenshots/maps-light.png" width="420" alt="Light theme"></td>
  </tr>
  <tr>
    <td align="center">Right-click to copy the request, open the map or hide it</td>
    <td align="center">Light and dark themes with six accent colors</td>
  </tr>
</table>

## Features

**Overview**
- The player's accuracy, rank, country rank and pp, with a link to their profile.
- Comfort zone: the star range they usually play, and the accuracy they can be expected to get there.
- The most pp a single map can add, and how far it is to pass the next rival.
- Ranked maps by star rating, played versus not played, with the comfort zone shaded.
- The top picks right now: click one to copy its `!bsr`.

**Maps**

| List            | Shows                                                                      |
|-----------------|----------------------------------------------------------------------------|
| Top picks       | the best mix of pp to gain, rivals to beat, tech and well-liked maps       |
| Rival maps      | maps the players ranked just above you have better scores on               |
| Tech            | the highest BeatLeader tech ratings in your range                          |
| Challenge       | harder than what you usually play, up to a star past your hardest top play |
| Improve         | maps you played where your score is below what you usually get             |
| Fan favourites  | the best voted maps (BeatLeader votes) in your range                       |
| All             | every ranked map in your range                                             |

- Cover, difficulty, stars, tech rating, your accuracy, the expected accuracy, the pp to gain,
  how many rivals beat you there, and why the map is suggested.
- Search by song, artist, mapper or key; set the star range (*Your range* goes back to the
  default); pick a map style (acc, tech, midspeed, speed); show only unplayed maps.
- **Song previews:** click a cover or press Space to hear the map (from BeatSaver). The bar at the
  bottom shows what plays, with its volume, and can queue or copy that map. Esc stops it.
  Settings can play the preview of every map you select.
- **Surprise me** picks one of the best maps at random and plays its preview.
- **Q** adds the selected maps to the queue.
- **Double-click a map** (or Ctrl+C) to copy `!bsr <key>`. Select several to copy them all.
  Enter opens the details; Delete hides maps once they are played (*Show hidden* brings them back).
- Right-click for BeatSaver, the leaderboard, the details, or to hide the map.
- Hover a map for its BPM, NJS, notes per second, ratings, votes and your score.

**Queue**
- The maps to play next on stream, with how long they take together, the pp they add together
  and how many rivals that passes.
- *Copy next* puts the first request on the clipboard and takes it off the queue.
- Reorder with Alt+Up/Down, remove with Delete, and *Save playlist…* writes a `.bplist` for the
  game (PlaylistManager / BeatSaber Playlists).

**Climb**
- Choose a rival to pass (or an amount of pp) and get the fewest maps that do it, playing each at
  the accuracy you usually get. When one map is enough, it is the easiest map that is enough.
- The climb as a graph, with the rivals passed on the way. *Queue all* or *Copy all !bsr*.

**Stats**
- Top play, how much of the pp the top 10 hold, scores set in the last 30 days, top 50 accuracy.
- Rank over the last 90 days.
- Accuracy by star rating: every score against the expected accuracy. Click a score for its map.
- Strengths by map style: how much above or below the expected accuracy each style is played.
  Click a style to see those maps.
- Where the pp is: the best gain per half star. Click a band to see those maps.
- Scores set per week over the last half year.

**Map details**
- *What each accuracy is worth*: the pp each accuracy would add, and the accuracy that passes the
  next rival on this map alone. Click the cover to hear it.

**Rivals**
- The players ranked just above you, globally and in your country, with how far ahead they are,
  their accuracy, how many maps they beat you on and the best one to match.
- Select a rival to see every map they beat you on; double-click one to copy its request.

**And more**
- Choose the player on ScoreSaber or BeatLeader by searching their name (or paste an id or profile
  link). Each ranking remembers its own player, and switching is one click in Settings.
- *Refresh* reloads only the scores, so after a few plays the list catches up in seconds.
- Opens instantly: the ranked list is saved and only fetched again after 6 hours (or with
  *Fetch the ranked list now* in Settings). Without internet the saved list is used.
- Activity log of everything that happened, including every copied request, plus notifications.

## Run

Needs Java 21 or newer ([get Java](https://adoptium.net/temurin/releases/?version=21)).

Double-click `RankedMapFinder.jar`, or run `java -jar RankedMapFinder.jar`.

If double-clicking shows a message that a newer Java is needed, Windows opens jar files with an
old Java. Install [Java 21](https://adoptium.net/temurin/releases/?version=21) with its
*Associate .jar* option, or right-click the jar, choose *Open with* and pick `javaw.exe` in your
Java 21's `bin` folder.

1. Press **Choose player**, pick ScoreSaber or BeatLeader and type the player's name. Pick the
   right one from the list (country, rank, pp and accuracy are shown).
2. The player's scores, the ranked list and the rivals load (about half a minute the first time).
3. Open **Maps**, pick a list, and double-click a map to copy its request.

Everything the app keeps (settings, saved ranked lists, cover thumbnails) lives in one folder:
`%APPDATA%\RankedMapFinder` on Windows, `~/Library/Application Support/RankedMapFinder` on macOS
and `~/.local/share/RankedMapFinder` on Linux. Settings → *App data* opens it. Delete the folder
to reset the app.

## How the pp is calculated

- **Expected accuracy:** the median accuracy of the player's scores within 0.75 stars of the map.
  Where they have few scores there, a line through the accuracy of their top plays against their
  stars takes over (never above the best accuracy among those plays).
- **ScoreSaber:** stars × 42.117 × the accuracy curve. This matches the site exactly.
- **BeatLeader:** pass, acc and tech pp from the map's three ratings, as in the open source
  BeatLeader server. The live site can differ a few percent, so the result is scaled by how the
  formula compares with the player's own scores.
- **+pp** is how much the *total* pp grows. Scores are weighted (each next one counts 0.965×),
  so a play only adds a lot when it lands high in the list. For a map already played, the
  expected score is scaled from the real pp of that score, so a score that is already as good as
  expected never shows a gain. Matching a rival is worth exactly the pp the rival got.
- **Star range:** by default from the comfort floor (a quarter of the top 50 plays are below it)
  to one star past the hardest top play.

When ScoreSaber is the ranking, BeatLeader's tech ratings, NJS, notes per second, map style and
votes are added to the same difficulty where it is ranked on both, so the Tech and Fan favourites
lists work for ScoreSaber too.

## Speed and politeness

At most 5 requests per second per site, several at the same time. Every request has a hard
deadline and is retried if it stalls, and when ScoreSaber or BeatLeader asks to slow down, the
app pauses that site for as long as it asks (showing a countdown) and continues more slowly.

## Build a release

- **On your machine:** in IntelliJ IDEA, run the *Build release jar* configuration, or run
  `mvn clean package`. It runs the tests and produces `target/RankedMapFinder.jar`: one
  self-contained jar with every dependency inside.
- **On GitHub:** go to *Actions → Release → Run workflow* and enter a version (e.g. `2.1.0`).
  GitHub builds and tests the jar with that version built in (the app shows it in the sidebar)
  and publishes it as `RankedMapFinder-2.1.0.jar`. Pushing a tag such as `v2.1.0` does the same.
  Every push and pull request is built and tested by the *Build* workflow.
- **Version:** builds on your machine use `<revision>` in `pom.xml`; keep it at the version of the
  next release.

**Old Java:** the jar starts with a tiny launcher compiled for Java 8, so on an older Java it
shows a clear message asking for Java 21 instead of failing silently.

**Dark title bar:** FlatLaf uses a small native library for the dark Windows title bar. On
Java 21 to 23 it just works. Java 24 and newer warn about such libraries unless native access is
enabled: the jar's manifest enables it, so it works when the jar is double-clicked or run with
`java -jar`, and the shared *RankedMapFinder* IntelliJ run configuration passes
`--enable-native-access=ALL-UNNAMED`. Started any other way on Java 24 or newer, the app skips the
native library (and the dark title bar) instead of printing Java's "restricted method" warning.

## Using the classes in other projects

The engine is a set of small classes in `io.github.marhotiewer`, independent of the GUI:

| Class             | Does                                                                 | Depends on                       |
|-------------------|----------------------------------------------------------------------|----------------------------------|
| `ApiClient`       | polite, rate-limited JSON GETs, many at once                         | Jackson                          |
| `RankedMapList`   | every ranked difficulty of ScoreSaber or BeatLeader                  | `ApiClient`, `RankedMap`, `Json` |
| `RankedMap`       | one ranked difficulty: stars, ratings, BPM, NJS, votes, cover        | `Platform`                       |
| `RankedListCache` | save and load a ranked list as JSON                                  | Jackson, `AppPaths`              |
| `PlayerApi`       | player search, profiles, ranked scores, rank history, rivals          | `ApiClient`, `RankedMap`, `Json` |
| `PpCalculator`    | ScoreSaber/BeatLeader pp and the weighted total gain of a score      | `RankedMap`                      |
| `SkillProfile`    | star range and expected accuracy from a player's scores              | `PpCalculator`, `PlayerApi`      |
| `MapFinder`       | loads everything for one player and scores every map                 | all of the above                 |
| `Category`        | picks, sorts and explains the maps of each list                      | `MapFinder`                      |
| `ClimbPlanner`    | the fewest maps that gain a given amount of pp                       | `MapFinder`, `PpCalculator`      |
| `Insights`        | strengths by map style, scores per week, pp by star band             | `MapFinder`                      |
| `PlaylistExport`  | write maps as a `.bplist` playlist                                   | Jackson                          |
| `SongPreview`     | download, decode and play a BeatSaver song preview                   | JLayer (LGPL), Java Sound        |
| `LinkOpener`      | open a web page in the default browser                               | nothing                          |
| `FolderOpener`    | open a folder in Explorer, Finder or the file manager                | nothing                          |

The app is built on top of them: `Main` starts the Swing app in `io.github.marhotiewer.gui`
(FlatLaf with the Inter font).

All long-running methods follow the same rules, which makes them easy to put behind a GUI:

- they take an optional progress listener (`null` for none) that reports `done / total` counts;
- callbacks run on the calling thread, so run the work on a background thread and hop to the
  UI thread inside the callback (in Swing: `SwingUtilities.invokeLater`);
- an exception thrown by a listener never breaks the work;
- interrupting the thread cancels the work with an `InterruptedException`.
