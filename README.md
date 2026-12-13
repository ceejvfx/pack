# Pack by CJVFX

An original, lightweight Android app that packs a game's files into
**one archive** — as small as reasonably possible, with every file's
integrity verified — so the pack can be shared or uploaded and the
game data never has to be re-downloaded. A matching **restore**
function puts a pack back into the correct folders, checking every
file again on the way in. The Restore tab also has a second mode —
**extract any ZIP** — which takes the files out of any ZIP file
(say, a game-data ZIP someone else shared) into a game's folder or
any folder, through the same root/Shizuku routes, so it works
where normal extractors cannot write.

It is the sister app of **Hatch by CJVFX** (which opens ZIP files on
phones with very little free space). Same design family, same
mascot (the CJVFX mini mascot), two separate small apps so each stays light
and you only install what you need.

- Package: `com.cjd.ziijhaypack`
- Version: 0.15
- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
- **APK size: 548,775 bytes (about 536 KB)** — plain Android
  framework APIs and one bundled font (Inter, open license — the
  closest open stand-in for Apple's SF Pro, which cannot legally
  be bundled in an Android app; see `LICENSE-Inter.txt`), plus
  exactly one approved third-party dependency: the Shizuku API
  (dev.rikka.shizuku 13.1.5, MIT), which powers the Shizuku
  access mode below. Nothing else is bundled — no ads, no
  analytics, no trackers.

## What's new in 0.15

- **Modern dialogs everywhere.** Every pop-up — the welcome/help
  guide, What's new, the crash card, the update announcement,
  the shared-file chooser, the Start over and Clear history
  confirmations, and Report a problem — is now Pack's own
  rounded card (24dp corners, stacked pill buttons, dimmed and
  blurred background) instead of the stock Android dialog.
  Long text scrolls inside the card with the buttons pinned
  below; Back or a tap outside closes it, and closing a card
  never stops a running pack or restore.

## What's new in 0.14

In-app **Report a problem** (Settings → About): write what happened, optionally attach a screenshot, and your own email app opens addressed to the developer with the app/version/device/Android details filled in — you review everything and only you press Send. No account, no server. Offline is fine: drafts auto-save and a queued copy stays on your phone until you clear it; Share works as a fallback.

## What's new in 0.13

- **Dialogs always fit**: Help, What's new, crash and update
  cards scroll their text inside the card (capped at about
  58% of the screen), so the title and buttons always stay
  on screen. Back or a tap outside closes them.

## What's new in 0.12

- **Back goes back inside the app.** The phone Back button (and
  the back gesture) now steps back through dialogs, folders,
  steps and tabs instead of leaving Pack; only the Pack tab
  exits, on a second press. Back never stops a running pack,
  restore, check or extract — it just puts the progress screen
  away, and a waiting conflict question stays in the job bar.

## What's new in 0.11

- **Less scrolling.** Smaller hero, tighter cards and rows,
  packing style / split folded behind More options, the extract
  file list folded behind Show files inside, and a sticky main
  button above the tab bar whenever the real one is below the
  fold.
- **Help in one place.** All guide/help text now lives inside the
  single Help button (Pack tab and Settings); main screens keep
  only tiny hints. First-run welcome unchanged (once,
  dismissible).

## What's new in 0.10

- **Easier to start.** A short welcome guide on first open
  (once, dismissible) explains packing, restoring, and which
  way in to pick — Shizuku, Root, or a folder you allow — in
  plain words. Read it any time from the Pack tab ("How Pack
  works") or Settings, under **Help**, which also covers
  restore safety, keeping a copy in your own Drive by
  sharing, and working offline.
- **Pack a game in one tap.** The Pack tab leads with a
  "Pack a game" button, and Pack remembers your way in: when
  it is ready, one tap goes straight to the game list instead
  of asking again.
- **Empty screens offer a next step.** No history yet, no
  games found, a search with no match, and empty folders all
  show what to tap next (pack a game, clear the search, pack
  any folder, choose a pack file) instead of stopping.
- **One name everywhere.** The folder-picker way in is now
  called **Folder you allow** on every screen, and History
  shows Today / Yesterday. Nothing about packing, restoring,
  checking, conflict handling, themes or the Quick Settings
  tile changed.

## What's new in 0.9

- **Dark mode, accent colors, feel.** Light / Dark / Automatic
  appearance, five accent colors (Blue, Violet, Teal, Orange,
  Rose) that work in both, vibration feedback on taps and when a
  job finishes, and an animations toggle. All in Settings.
- **Share to Pack.** Share a pack or ZIP to Pack by CJVFX from
  Files, Drive or a chat app, then restore it, check it, or
  extract it. Opening a ZIP with Pack works the same way.
- **Quick Settings tile.** Add the Pack tile and one tap opens
  the Restore tab, ready to restore or check.
- **Back up a pack to your Drive.** From Settings, save a copy
  through your own Google Drive (or any app you pick) or share a
  pack onward. Pack has no cloud of its own, no account, and
  never uploads anything by itself — the app you pick does any
  uploading, when you are online.
- **What's new + crash report.** A one-time what's-new card per
  version (reopen it in Settings), and if the app ever crashes
  the report is saved on the phone so you can copy it from
  Settings. Nothing is sent anywhere by itself.
- **Works offline — online just makes it better.** Packing,
  restoring and checking never need internet; only update checks
  and uploads in your own apps do. No widgets.

## What's new in 0.8

- **Audit and safety fixes.** A pack made from a game's obb AND
  data folders now restores into both folders (root, Shizuku,
  folder grants, or All Files Access) instead of asking for one
  folder. A crafted pack can no longer use a fake package name
  or repeated/unsafe paths to write outside the game folder, and
  a split-pack index with fake part names is refused.
- A restore or extract now names any file the archive is missing
  instead of calling a short archive a success. Packing refuses
  unreadable folders, linked-folder loops, and unsafe or
  duplicate file names instead of silently leaving files out.
- Packs are written under a staging name and moved onto their
  real name only after the check passes, so a failed or stopped
  pack never destroys an earlier pack with the same name.
  Safety backups get a unique name (never overwriting an earlier
  backup), land in the promised **Pack by CJVFX Backups** folder,
  and no longer block a first restore into a game folder that
  does not exist yet. Deleting a failed file never empties a
  folder. Update downloads must be HTTPS and no larger than the
  catalogue promised. The About card shows the real version.

## What's new in 0.5

- **The family mini mascot moves in.** Bo the box is retired as
  the app's face: the little anime host of the CJVFX family now
  carries a parcel in her arms — held like something precious.
  While a pack is read, files drop into the open parcel; while
  it is squeezed, the parcel bounces gently, she strains a
  little, and the blue sealing tape draws itself across the lid;
  when the job is done she jumps, proud, over the sealed parcel
  (now with a round checked stamp). Her legs kick gently and
  her expressions follow the job.
- **UI polish:** the pack and file progress bars animate to
  their values (the framework's animated setProgress), on top of
  the springy press feedback and page slide transitions the app
  already had.

## Why this app exists

Modern Android (11+) blocks normal apps from opening
`Android/data` and `Android/obb`, which is exactly where games keep
their gigabytes of downloaded data. Re-downloading all of that
after a phone reset, a phone change, or a game reinstall is slow
and eats mobile data. Pack by CJVFX works within Android's rules to
back those folders up into a single checked file.

## How packing works

1. **Read** — the chosen folder is walked. Every file is measured,
   hashed (SHA-256 + CRC32), and test-squeezed in memory to see if
   compressing it is even worth it.
2. **Write** — one ZIP archive is written. A file is DEFLATE-
   compressed at the maximum level (9) **only when that actually
   makes it smaller**; otherwise it is STORED as-is. The first
   entry in the archive is a manifest (see below).
3. **Check** — the finished pack is re-opened and every file's
   SHA-256 is verified against the manifest. Only then does the app
   call the pack ready. If the check fails, the pack is deleted and
   the app says so plainly.

### The manifest

`ziijhaypack-manifest.json`, the first entry inside every pack:
the app name and format version, when the pack was made, what kind
of source it was (`obb`, `data`, a plain `folder`, or `both` —
a game that had files in obb *and* data, packed into the one
archive; every path in a `both` pack starts with `obb/<package>/`
or `data/<package>/` so each file knows which half it belongs
to), the game package / folder name (which decides where the
files go back), the **pack's own name** (the name the user gave
it on the confirm card — shown first in pack lists, with the
file name small underneath), the **game version the files were
packed from** (the installed app's version name and code at
pack time; game packs only — see *The version guard* below),
and for **every file**: its path, size, SHA-256, CRC32, and
whether it was stored or deflated. Packs made before the name
and version existed simply do not carry them; everything above
reads them with plain defaults.

### A note on compression honesty

Most game data (OBB files, asset bundles, videos) is **already
compressed** before it reaches your phone. No app can squeeze it
much further, and trying only wastes time and battery. Pack by CJVFX
tests each file and stores the ones that would not shrink — and it
tells you the truth afterwards: when a pack ends up almost the same
size as the original, the result screen says most of the game's
files were already compressed, instead of pretending a big saving.
Real savings show up when a game keeps loose, uncompressed files.

## How restoring works

1. Pick a pack file. The app reads its manifest and shows what is
   inside and where the files belong (`Android/obb/<package>`,
   `Android/data/<package>`, or a folder you choose).
2. Files are written back one by one. Each file's SHA-256 is
   checked **while it is written**; a file that does not match is
   deleted again and reported by name — a damaged pack can never
   leave broken files inside a game.
3. Progress is saved per verified file. If a restore is stopped
   halfway, "Continue where I left off" skips the files that are
   already back and checked, and only writes what is missing.

### The version guard

Game files from one version of a game often do not fit another
— an OBB built for version 2.4 can break version 2.5. So at
pack time the manifest records the game's installed version,
and the restore confirm card compares it against the game that
is installed **now**:

- **Different version** — the card says so in plain words
  ("This pack was made for \<game\> version X. Your game is
  version Y. The files may not match.") and the start button
  becomes **Restore anyway**: restoring takes that one explicit
  tap, never a buried checkbox.
- **Game not installed** — the card says so plainly
  ("\<game\> is not installed on this phone") and still allows
  the restore; putting files back for a game you are about to
  reinstall is a normal thing to do.
- Folder packs and packs made before versions were recorded
  show no warning at all.

### The safety backup

Restoring overwrites whatever is in the game's folder now —
which might be the only copy of a newer save. So the confirm
card carries **"Back up the current files first"**, on by
default. When it is on and the destination folders hold files,
the restore job first packs the **current** destination
contents into a safety pack with the same engine (checked
before anything proceeds), stored in a **Pack by CJVFX Backups**
folder inside the pack folder, named with the game and the
date ("\<Game\> backup 2026-12-05 17-30.ziijhaypack.zip"). Its
location is printed on the result screen. Only then does the
restore itself start. **If the backup cannot be made or does
not check out, the restore never starts** — the app says so,
and the current files are untouched. When the destination is
empty there is nothing to protect: the backup is skipped and
the result says "Nothing to back up — the folder is empty".
The safety pack is an ordinary pack, so it can itself be
restored like any other.

### When a file is already there

Restoring into a folder the game already uses means some files
may already be there — older copies, or files the game itself
re-downloaded. The confirm card asks **"When a file is already
there:"** and offers three plain choices:

- **Replace all** (the default) — the pack's copy takes the
  place of the copy that is there, and is SHA-256-checked like
  every other file. Someone restoring a pack usually wants the
  pack's files in place, so this is the starting choice.
- **Skip all** — the copy that is there stays exactly as it is.
  Skipped files are counted and named in the result ("Skipped
  3 files — they were already there"), and they are **not**
  counted as checked: nothing was written, so nothing could be
  verified. A skipped file never fails a restore.
- **Ask me** — the job pauses on each file that is already
  there and asks, on the progress screen and through the
  notification when the app is in the background, with four
  answers: **Replace**, **Skip**, **Replace all** and
  **Skip all**. The two "all" answers settle every remaining
  conflict in the job, so nobody is asked hundreds of times.
  Every answer is saved in the job state, so a job that is
  stopped and resumed never asks about the same file twice.

Replace writes through whichever way the files are being put
in — a plain folder, a folder grant, root, or Shizuku — and
the new copy is verified as usual. The Extract-a-ZIP mode
below has the same choice on its card, with the same rules
(its check is the ZIP's CRC32 instead of the manifest's
SHA-256).

## Three ways to unpack

The Restore tab opens with a plain choice:

- **Restore a Pack by CJVFX pack** — the flow above: the pack's own
  manifest drives everything, files are SHA-256-checked against
  it, and the files land exactly where the game expects them.
- **Check a pack** — verify only. The pack is opened and every
  file's SHA-256 is compared against the manifest, and **nothing
  is written anywhere**. The result says plainly either "all
  good" (with the file count and total size) or names the files
  that are missing or do not match their fingerprints. It runs
  as an ordinary job — progress screen, floating job bar, pause
  — and leaves a "Checked" entry in History. Good before
  sharing a pack, or right after receiving one. (The check
  itself is the engine's `Packer.verify`, hardened so a damaged
  entry is reported by name instead of failing the whole read:
  a file whose own CRC check fails inside the ZIP reader is
  listed as "does not match its check", and the check stops
  there with "The rest of the pack could not be checked" rather
  than calling the remaining files missing.)
- **Extract a ZIP to a folder** — for any other ZIP, from anyone.
  The app reads the ZIP's table of contents (its central
  directory, or one streaming pass when the file cannot be read
  at random positions) and shows **what is inside**, grouped by
  folder with a summary header, folders collapsed, and a search
  box — the same grouped list Hatch by CJVFX uses. Then the user
  picks where the files go:
  - **a game's folder** — picked from the game choices list
    (below), reached through the active way in, so extraction
    into `Android/obb` / `Android/data` works on newer Android
    through root or Shizuku, exactly like restoring; or
  - **any folder** — the in-app browser or the system folder
    picker, for normal locations.

  Extraction streams entry by entry (multi-GB safe, nothing is
  loaded whole into memory) and checks **each file's CRC32** —
  the check every ZIP carries — as the file finishes. A file
  that fails its check stops the run: its half-written copy is
  deleted, the app says plainly which file failed, and the files
  already taken out are left in place. Before anything starts,
  the app checks there is room: this mode takes files out at
  their full size (it does **not** shrink or consume the ZIP —
  the ZIP file itself is never changed), and it says in plain
  words how much room the files need and how much is free.
  Extraction runs in the same foreground service with the same
  floating job bar, pause and resume (progress is saved per
  checked file, like a restore), and it leaves a History entry.
  If the picked ZIP turns out to be a Pack by CJVFX pack, the app
  says so and suggests Restore — but still lets the user extract
  it as plain files. The extract card carries the same "When a
  file is already there" choice as a restore (Replace all /
  Skip all / Ask me — see *When a file is already there*
  above), and skipped files are reported the same honest way:
  counted, named, and never called checked.

## Picking a game: the choices list

Nobody should have to hunt through raw folders to find a game.
Wherever a game is picked — packing, or choosing the folder a
ZIP is extracted into — the app shows a **choices list** built
by intersecting:

- the apps actually installed on the phone (from the package
  manager: the app's own name and icon, the icon loaded in the
  background with a drawn letter tile standing in), with
- the folders that really exist under `Android/obb` and
  `Android/data`, listed through the active way in (root/Shizuku
  listing, direct paths, or the folder grants as fallback).

Each row shows the icon, the app name, the package name small
underneath, **OBB** / **Data** badges for the folders that exist,
and the folders' total size — counted in the background and
filled in as each game is measured, never blocking the list.
Rows sort biggest first, and a search field filters by app name.
Only apps the user installed appear — system apps (including
updated system apps) are filtered out, folder or no folder. In
extract mode, a game with both folders shows two destination
rows under it — "Into its OBB folder" / "Into its Data folder".
Apps with no data or obb folders never appear; when nothing is
found the list says so plainly ("No games with data files were
found") and the any-folder route is still offered.

The list is also cached: returning to it shows the last list and
its counted sizes at once, and a background re-check only swaps
anything in if a game really appeared, vanished, or moved — the
list never rebuilds itself in front of the user on return.

This list is why the app asks for the `QUERY_ALL_PACKAGES`
permission: on Android 11+, an app cannot even *see* most
installed apps without it, and the list would be nearly empty.
Like All Files Access, that permission needs a policy
declaration on Google Play; it is unproblematic for direct APK
distribution, which is how this prototype is shared.

## Choosing what goes into a pack: OBB, Data, or both

A game with files in **both** places no longer packs both by
default without asking. Tapping such a game first shows a simple
choice — **OBB only**, **Data only**, or **Both folders**
(preselected) — each with its total size, and the pack then
contains only what was picked (manifest kind `obb`, `data`, or
`both`; restore already routes each kind back to its own
folder). A game with only one of the folders skips the choice,
and the confirm card says so plainly ("This game only has an
OBB folder."). The chosen scope is printed on the confirm card
("Packing: OBB only") and again on the result screen ("Packed:
OBB only — 2.3 GB"), so a finished pack never leaves the user
guessing what is inside it.

## Names, packing styles, split packs, and batches

The pack confirm card carries three more choices, all plain:

- **Name for this pack** — an editable field, pre-filled with
  "\<Game name\> — \<version\>" (the folder's name for folder
  packs). The name is written into the manifest and becomes the
  pack's file name (made file-safe). Pack lists — the restore
  and check pickers' confirm cards, and History — show the
  friendly name first, with the actual file name small
  underneath.
- **Packing style: Smallest / Fast** — Smallest is the original
  behaviour (test-squeeze everything, keep what helps). **Fast**
  stores every file as-is with no squeezing and no test-squeeze,
  labelled plainly on the card: "Fast — no squeezing, the pack
  will be bigger". The choice is recorded in the History entry
  ("· Fast").
- **Split for sharing** — cut the finished pack into parts of
  **500 MB, 1 GB or 2 GB** (or No split, the default). The pack
  stream itself is unchanged; it is cut at exact byte
  boundaries into `<name>.zippack.001`, `.002`, …, and a tiny
  plain-text index `<name>.parts.txt` lists every part with its
  size and SHA-256. The manifest is the pack's first entry, so
  it always lives in the first part. Splitting needs a plain
  folder destination (the parts are several files); with a
  picked folder destination the pack is written whole, and the
  card says so before you start. The parts are written first
  and the pack checked as usual; the index file is written only
  after the check passes, and a pack that fails its check takes
  its parts with it.

**Restoring or checking a split pack:** pick any part (or the
index file). Through the in-app folder browser the parts are
found next to it directly. Through the system picker, the app
lists the picked part's folder and matches the siblings up —
using the index when it is there, and hashing the parts itself
when it is not; when the siblings cannot be found that way,
the app says so and points at the folder browser. Either way,
**every part is checked against the index before the job
starts** — present, right size, right SHA-256. A missing or
damaged part stops everything with the part named; there is no
partial restore. Only then are the parts read as one
continuous stream, exactly like a single pack file.

**Pack several games** (the Pack tab's third choice) packs a
queue of games in one go. The game list gains tick boxes; one
scope choice (OBB only / Data only / Both folders) applies to
every game — a game that only has one of the folders simply
packs that one — and one name pattern is used for all of them,
with each game's own name appended per pack, all going to the
usual pack destination. The service then packs them **one
after another**, each verified like any pack, with the job bar
and notification showing "Game 2 of 5 — \<name\>". A game that
fails is written into the end summary and the queue moves on;
the result screen lists every game with its outcome, and each
game gets its own History entry. Stopping mid-batch keeps the
current game as the saved job and the rest of the queue intact,
so Continue picks the batch up where it stopped; the Pack
tab's resume card says how many games are still waiting.

## Getting access to game folders

When the user taps "A game's files", an **access screen** offers
three ways in, each with its live status, and remembers the choice
(it can be changed later in Settings → Game folder access):

- **Root.** For rooted phones (Magisk and similar). The app starts
  a tiny helper process through `su`, running this app's own code
  as root (`RootHelperMain`, started with app_process). The first
  tap runs a real root check (`su -c id`) — which is what makes
  the root app's Allow prompt appear. The helper speaks a small
  streaming protocol (`PrivProtocol` / `PrivServer` /
  `PrivClient`): folder listings and file contents travel in
  chunks over the process pipes, so multi-GB files stream without
  temp copies.
- **Shizuku.** No root needed. Shizuku is a free helper app the
  *user* installs (it is never bundled); while it runs, its shell
  process (the same identity `adb shell` has) is allowed into
  Android/data and Android/obb. Pack by CJVFX binds a tiny user
  service there (`PrivShizukuService`, one AIDL call:
  `IPrivPipe.connect()`), which opens two pipes and runs the very
  same `PrivServer` protocol as the root helper — only the
  transport differs. The app handles Shizuku being absent,
  installed-but-stopped, and not-yet-allowed as three different
  statuses, uses `Shizuku.requestPermission` for the Allow step,
  and drops the cached backend when Shizuku's binder dies.
- **Folder grant (fallback).** Android lets the *user* hand an app
  one folder at a time through the system folder picker; the app
  opens it right at `Android/obb` (then `Android/data`) and
  remembers the grants. On older Android this works well. **On
  newer Android the picker simply refuses the data and obb
  folders** — confirmed on a real phone — which is why the two
  modes above exist; the access screen says so plainly.

All three routes (plus plain paths under All Files Access) feed
one backend shape (`PrivBackend`: list / read-stream /
write-stream / exists / size / mkdirs / delete), so packing and
restoring work the same however the folder was reached
(`PrivPackSource` / `PrivPackSink`).

**Tutorials are built in** (the user asked for them): one-screen,
numbered-step guides in simple English with drawn icons only —
"How to set up Shizuku" (install, Developer options, start via
Wireless debugging with the pairing code, come back and tap
Allow; with an "Open Shizuku" button that launches the app or its
Play Store page) and "How root access works" (tap Root, tap Allow
on the Magisk prompt). Both live on the access screen and in
Settings.

**Limits, plainly:** a grant the user revokes in system settings
simply stops working (the app asks again); Shizuku must be
started again after every phone restart (that is how Shizuku
works, and the guide says so); root mode depends on the phone's
root app granting `su`.

## Background work, pause, resume

Packing, restoring and extracting run in a **foreground service** with a
progress notification (current file, percent, Pause / Resume /
Stop). Inside the app, a floating frosted **job bar** sits above
the tab bar during a job — tap it for the full progress screen.
Jobs survive the app being closed: pack analysis is saved (and
re-used only if the source folder's files, sizes and timestamps
are unchanged), and restore progress is saved per verified file.
The Settings tab carries a battery card that leads to the system
screen for running without battery limits, since some phones kill
background apps mid-job.

**Coming back to the app must never freeze it** (a phone test
caught an earlier build lagging on return). The rule now: the
resume paths — onStart, onResume, tab switches — do no blocking
work at all. The saved job is parsed from its JSON exactly once
into a memory cache (`PackJobState.peek()` is all the screens
read; the one disk read happens on a background thread at
start), the History list is likewise read from disk once and
kept in memory, and the access screen shows the last known
root/Shizuku status instantly while the live check re-runs in
the background. Job state itself was always in memory
(`PackState`); the service and the screens share it, so syncing
costs nothing. Bo's animation loop pauses when the activity
stops, and result screens cap their file rows at 200 with a
"…and N more files" summary (building one row per file, and
serializing a huge manifest to text, were the other half of the
freeze — the details text is now built off the UI thread).

## Update checks

Pack by CJVFX can tell its user when a newer Pack by CJVFX exists.
Once a day at most — the time of the last check is remembered —
and **only while the phone is online**, the app reads the shared
CJVFX catalogue (the same JSON the CJ Hub reads, served
from the public `ceejvfx/ceejvfx-apps` GitHub repository) on a
background thread and compares the catalogue's Pack by CJVFX entry
against the version installed here. Offline, the check is not
even attempted; a failed read (the repository may not exist
yet, or the catalogue may be malformed) is swallowed silently —
no error ever reaches the user, and the day's stamp is only set
when a read was actually attempted.

When the catalogue offers a higher version code, the find is
announced twice over. First, a **popup** appears inside the
app: its title is the app name and the new version, its body is
the entry's what's-new text, and it offers **Update now** and
**Later**. The popup appears at most **once per version** (the
showing is remembered); "Later" simply dismisses it — nothing
is lost, because the second announcement stays behind: a card
at the top of the Pack tab, **"Update found — Pack by CJVFX
v\<version\>"**, the same what's-new text, and two choices. A
found-but-not-yet-announced update also gets its popup the
next time the app opens. If a pack, restore or extract job is
running, the popup never interrupts it: it waits, and appears
when the job finishes or on the next open instead.

The card's two choices:

- **Download and install** — the APK is downloaded into the
  app's cache with progress shown on the card, then handed to
  the system installer (through the app's own tiny
  `ApkProvider`, the same approach the Hub uses); the user
  still confirms on the installer's own screen. If the
  catalogue entry carries no download link, the button instead
  opens the CJ Hub app — or says "Get the update from
  CJ Hub" when the Hub is not installed.
  When the catalogue entry also carries the update APK's
  SHA-256 fingerprint (the optional `sha256` field), the
  downloaded file is checked against it before anything is
  installed: a file that does not match is deleted on the
  spot, never handed to the installer, and the card says
  plainly "The downloaded file did not pass its safety check,
  so it was not installed. Please try again." An entry
  without the fingerprint downloads exactly as before.
- **Skip for now** — that version never prompts again; it is
  remembered, and only a *higher* version brings the card back.
  A found update the user neither installs nor skips simply
  stays on the card (it is kept in preferences, so showing it
  again costs no network).

The popup's **Update now** is the card's download flow with the
progress shown inside the popup instead: the APK downloads, the
SHA-256 fingerprint is checked when the catalogue carries one
(a mismatch deletes the file, never installs it, and the popup
shows the same plain safety-check wording), and the file is
handed to the system installer. A failed download is reported
in the popup and both buttons come back, so the user can try
again or leave it for later.

There is also a manual check: Settings → About carries a
**Check for updates** button that runs a check immediately,
the once-a-day limit aside, and answers plainly — the popup
when an update is found (or a short note when the popup
already had its showing, or a job is running), **"You have
the latest version."** when there is nothing newer, and a
plain could-not-check message when the phone is offline or
the catalogue cannot be read. The automatic check stays as
quiet as ever; only the manual one reports a failure.

Two permissions exist only for this: `INTERNET` (the catalogue
read and the APK download — nothing else in the app uses the
network) and `REQUEST_INSTALL_PACKAGES` (handing the downloaded
file to the installer). The whole feature is one small class,
`UpdateChecker`, plus the `ApkProvider`; it never touches the
pack engine or the background service, and the screens read
only its stored preference values, so the return-to-app freeze
rules above are unaffected.

## Design

Apple/iPhone feel, shared with Hatch by CJVFX: Inter type, iOS blue
accent (#007AFF light / #0A84FF dark), grouped background #F2F2F7
with white cards in light mode, true-black background with
#1C1C1E cards in dark mode, big rounded corners, grouped rows with
hairline separators, an iOS-style segmented control for appearance
(Light / Dark / Automatic, in Settings), custom iOS-style switches,
and floating frosted-glass pill bars (the tab bar — Pack / Restore
/ History / Settings — and the job bar). The frosted look uses
translucent surfaces with hairline edges; live backdrop blur is
not available to in-app bars without third-party libraries, which
the lightweight rule forbids (system dialogs do use the window
blur on Android 12+). One primary action per screen, sentence-case
labels, simple English, no emojis anywhere — icons are drawn
vectors, and the CJVFX mini mascot is drawn in code around her
bundled artwork: files dropping into her parcel while reading,
the sealing tape drawing across while compressing, a proud jump
when done. The About card
in Settings credits the developer: "Made by Carl Justine
Dagohoy" (CJVFX).

Motion is part of the design, all of it framework animators and
transform/alpha only: buttons, rows, cards and tab items press
down to 0.97 scale and spring back; tab pages slide and fade in
the direction of travel while the selected tab's highlight pops
in; the progress screen rises and fades in (and sinks back out
when closed), the tab bar and job bar fade and slide in and out
the same way; flow sections (grant step, game list, folder
browser, both confirm cards, resume cards) reveal with a soft
fade and rise; the result screen's details expand and collapse
with a measured height animation; progress bars animate to their
new values. Durations stay between 150 and 300 ms with an
iOS-like ease-out curve, and everything switches off when the
system animator scale is off. Scrolling is kept smooth by doing
no work per scroll frame — rows are simple pre-built views — and
by pausing Bo's animation loop while the user is scrolling, since
a constantly redrawing mascot steals frames on weak phones.
Hardware acceleration is on.

## How to build

Toolchain used here (all under `~/workspace/toolchain/`):
OpenJDK 17, Gradle 8.2, Android SDK platform 34 + build-tools 34.0.0.

Normal build (any regular machine):

```
gradle assembleDebug
```

Note for this sandbox VM: the Gradle daemon talks to its client
over a loopback socket, and this VM intercepts outbound TCP
connections from Java processes, so Gradle cannot run here. The
APK in this repo was produced with the same official tools AGP
drives, run directly: the `aidl` tool (for `IPrivPipe`) →
`aapt2 compile` + `aapt2 link` (with the manifest `package`
attribute and version flags AGP normally injects) → `javac`
against `android.jar` plus the Shizuku AARs' classes (fetched
from Maven with curl into `build/manual/shizuku/`) → `d8`
(app classes + the Shizuku jars) → `zipalign` → `apksigner`
with this app's own key (below). The Gradle project itself is
complete and standard — including the Shizuku dependencies and
the signing config — and builds normally on a regular machine.
Build intermediates from the manual build live in `build/manual/`,
and the whole manual pipeline is saved as `build/manual/build.sh`
(reads the keystore password from `signing/keystore-info.txt`).

## Signing — this app's own key

Carl requires Pack by CJVFX and Hatch by CJVFX to be fully separate:
different packages **and different signatures**, so they install
side by side and update independently. Pack by CJVFX is signed with
its own dedicated keystore, `signing/ziijhaypack.keystore`
(certificate SHA-256 `E4:3E:18:88:…:91:AE:D6`, DN
`CN=Pack by CJVFX, OU=CJVFX, O=CJVFX, C=PH`); credentials and
the full fingerprint are recorded in `signing/keystore-info.txt`,
and `app/build.gradle` points both build types at it.

**Keep that key.** Every future Pack by CJVFX update must be signed
with it, or Android refuses to install the update over an existing
copy. (One consequence of switching keys: a phone that installed
an earlier, debug-key-signed prototype build must uninstall it
once before this build will install — signatures differ by
design.) Hatch by CJVFX keeps its own, different key; never sign
one app with the other's key.

The manifest declares `<uses-sdk android:minSdkVersion="26"
android:targetSdkVersion="34" />` and the manual link passes the
matching `--min-sdk-version 26 --target-sdk-version 34` flags.
This matters: an APK built without them gets no `uses-sdk` at
all, its target SDK falls back to 1, and Android 14+ refuses to
install it ("app isn't compatible with your phone"). Always
check `aapt2 dump badging` on a fresh build — it must show
`sdkVersion:'26'` and `targetSdkVersion:'34'`.

## Desktop proof

The core (everything except the Android UI/storage classes) is
plain Java and is proven on a desktop JVM, in four proofs
(`desktop-test/run-tests.sh`, output in `desktop-test.log`,
latest run: **all four PASS**):

1. **Engine** (`TestMain`): a fake game folder with a
   random-bytes OBB, a highly compressible text file and a partly
   compressible blob is packed, verified, and restored elsewhere;
   every restored file must be SHA-256 identical, the manifest
   must be present and correct, and the random file must have
   been STORED (49% saved on the test data). The same proof
   restores onto a destination that already holds a *differing*
   file: with the Replace-all policy the file must end up
   SHA-256 identical to the pack's copy; with Skip-all the file
   in place must be byte-for-byte untouched, the restore must
   still report success, and the result must record the skip by
   name; with Ask-me the listener must be asked about exactly
   the files in place, and each answer must rule that file only.
2. **Privileged access** (`PrivTestMain`): a real helper
   subprocess (`RootHelperMain` — the exact class root mode
   starts on a phone) is driven through `RootBackend` /
   `PrivClient` / `PrivProtocol` / `PrivServer` with a fake `su`
   that answers `id` as root. A fake game under Android/obb is
   listed, packed (`PrivPackSource`), verified, and restored
   (`PrivPackSink`) through that backend — every restored file
   SHA-256 identical, including a file with a space in its name —
   plus backend basics and a streamed 5 MB write/read round trip.
3. **Extract + combined packs** (`ExtractTestMain`): a foreign
   ZIP built with a plain `ZipOutputStream` (not by this app) is
   catalogued via the central directory *and* via a streaming
   pass — both must agree on every name, size and CRC32 — then
   extracted to a plain folder with every file SHA-256
   identical, and extracted again through the privileged backend
   (`RootBackend` + `PrivPackSink`, the fake-`su` harness) with
   identical results. Extracting onto files that are already out
   is covered too: the Skip-all policy must rewrite nothing and
   record all five files as skipped, and the Replace-all policy
   must repair a deliberately tampered file back to the ZIP's
   copy. A copy of the ZIP with one byte damaged
   inside a stored file must stop the extraction at that file:
   the earlier file stays in place and identical, the bad file
   is not left behind, and the later file is never written. The
   same proof packs a game that lives in obb *and* data into one
   `both` archive and restores it through the split sink — every
   file back in its own half, SHA-256 identical — and then packs
   the OBB half alone (kind `obb`, the scope choice's "OBB
   only") and restores it on its own: only the 2 obb files in
   the manifest, verified, restored identical, and no data half
   created.
4. **The seven features** (`FeatureTestMain`): the manifest
   name/version round trip (including an old pack without them
   reading with plain defaults); verify-only catching a pack
   with one byte flipped inside a stored file — the tampered
   file named, and no files created by checking; the
   backup-before-restore composition (pack the destination as
   it stands, check it, then restore over it) leaving a backup
   that itself restores the old files byte-for-byte; a split
   pack written through `SplitPack` restoring byte-identical
   from the joined parts, with the parts pre-check naming a
   missing part and a damaged part; a three-game batch queue
   where the middle game fails (a file with the manifest's own
   name) and the games around it still pack, each with its own
   summary line; and the Fast style storing every file —
   including one the normal style squeezes — while still
   passing its check. 33 checks.

## Roadmap (planned, not in this prototype)

- **True 7z / LZMA2 encoding** — research item. LZMA2 can beat
  DEFLATE on the files that do compress, but Android's framework
  has no LZMA2 encoder, so this needs a carefully reviewed,
  dependency-free encoder or a different trade-off; it is not
  promised until it can be done without bloating the app.
- A "find big game folders" helper like Hatch by CJVFX's ZIP finder.
