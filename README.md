# Gym

A training app for two partners who work out together. You build training plans, start a workout,
and both log weights and reps, your own or each other's. Everything syncs live between the two phones.
You can also train on your own ("Just me") while staying paired.

- **Stack:** Kotlin 2.4 Multiplatform + Compose Multiplatform 1.12, Android Gradle Plugin 9.
  - `composeApp`: the shared library with all the UI and logic (`src/commonMain`), so the iPhone
    version reuses it. The view model's self-contained parts (gyms, rest timer, your own
    exercises) live in `com.gym.app.state`.
  - `androidApp`: the thin Android app with MainActivity, Google sign-in, the photo picker, the rest
    alarm and notifications, the manifest, resources, `google-services.json` and the release settings.
  - `composeApp/src/iosMain`: the iPhone versions of the platform bits (`IosAppPlatform`: photo picker
    and camera, the "Rest over" notification, share sheet, settings, keep-awake, haptics) and
    `MainViewController`, which the Xcode app shows.
  - `iosApp`: the thin iPhone app (SwiftUI) and its share extension (Share → Gym). It starts Firebase, does Google sign-in with the
    GoogleSignIn SDK (`GoogleSignInBridge.swift`) and wraps the shared UI. Firebase and GoogleSignIn
    come from Swift Package Manager; an Xcode build phase builds the Kotlin `ComposeApp` framework.
- **Sync:** Firebase Firestore through the [GitLive Firebase Kotlin SDK](https://github.com/GitLiveApp/firebase-kotlin-sdk).
  It updates live and works offline. Changes made with no signal upload when you're back online.
- **Watch data:** read-only Health Connect on Android (e.g. a Fitbit through the Health app) and Apple
  Health on iPhone, for cardio minutes, calories and heart rate.
- **Accounts:** Sign in with Google (Android's Credential Manager, or the GoogleSignIn SDK on iPhone) and Firebase Auth. Your pair
  and history follow your Google account to a new phone. The two of you pair up with a
  6-character code.

## How it works

1. You both sign in with Google.
2. Partner A taps **Start a new pair**, and the app shows a code.
3. Partner B enters that code (or taps **Share** to send it) and taps **Join my partner**.
4. Either of you creates plans, such as "Push day" with exercises and target sets × reps.
5. **Start** (the ▶ button on a plan; tap the plan itself to edit it, ⋮ to duplicate) asks who's training. **Both of us** creates the sets for both of you; **Just me**
   creates only yours, and your partner can join later (Join on their home screen, or add them from the
   workout menu). Weights are pre-filled from last time. Each exercise card has a column per person,
   and either phone can edit either column. A partner's finished Just me workouts stay out of your
   history.
6. **Finish** saves it to History and remembers each person's working weights. Next time, each
   column shows a **"Last: 80×10 · 85×8"** line for that exercise, gym and machine.
7. The **⋮** menu on a workout can rename or discard it. The **⋮** on an exercise moves it up or
   down, or removes it. Removing a set or exercise, or discarding a running workout, happens
   straight away with an **Undo** in the snackbar. Once every set of an exercise is ticked, it
   shrinks to one line (tap it to open it again) and the next exercise scrolls into view. The screen
   stays on during a workout. The keyboard's **Next** key steps through kg, then reps, then the next set
   in your own column. Ticking a set with no weight or reps asks first: **Use 8 kg like set 1** fills
   it from the nearest set and ticks it, or **Add it myself**, or **Tick anyway** (weight isn't asked
   for bodyweight exercises). The top bar shows the time so far and how many exercises are done.
8. **Settings** (home **⋮**) is where you change your name, see your partner or pair code, leave
   the pair, manage gyms, set the rest timer and sign out. Signing out also wipes the workout data
   stored on the phone. **Export my data** saves everything the pair has (plans, workouts with every
   set, remembered weights, notes, progress, gyms, your own exercises and recipes, but not exercise
   photos) as one JSON file, `gym-backup-<date>.json`, through the share sheet (Files, Drive, email).
   A Mac also backs everything up by itself every Sunday, see
   [`tools/gym-backup/README.md`](tools/gym-backup/README.md).
9. **Machine notes:** tap **Add note** under a name in a workout to save settings such as "seat 4,
   back pad 2". Notes are kept per person, exercise, gym and machine brand, and show every time.
10. **Rest timer:** ticking a set off starts a countdown bar at the bottom (−15s, +15s, Skip). The
    phone buzzes when it reaches zero. The length is set in Settings and can be switched off. With the
    app in the background or the phone locked, a countdown notification shows and the phone still
    buzzes on time. Allow notifications when asked, the first time a rest starts.
11. **Your days (Quick start):** once you have history, **Quick start** lists your usual days
    ("Back & Biceps · 13 days ago"), in the order Suggest a plan would pick them, plus **Empty
    workout**. Days whose muscles are resting (at least half of what you'd repeat was trained in the last 4 days) go last,
    faded, saying why ("Legs trained yesterday"); the rest are ordered by how little their main
    muscles were trained over 8 weeks, counted as in Suggest, with "least trained" on the top one,
    then by how long ago they were done. Picking
    a day asks where you're training first, then who, and starts with what you did the last time
    you did that day at that gym (or anywhere, if never there): same exercises, grips, types and
    machine brands, with that gym's weights. Warm-up and cool-down aren't copied, since they depend
    on what's free that day; your watch's sessions fill them in. Workouts count as the same day by
    name, whatever the order or spelling of "and" ("Back and biceps" = "Back & Biceps"). **⋮ →
    Repeat this workout** on any past workout (open it from History) starts that one again.
12. **Summary and progress:** a finished workout opens read-only with a summary for each person
    (sets done, volume, and 🏆 new bests: a top set heavier than ever before on that setup). **Edit**
    unlocks it for corrections; charts, bests and remembered weights are recalculated. A quick workout
    still called "Workout" is named after its main muscle groups when finished ("Back & Biceps").
    The **Progress** tab on Home lists every exercise variant grouped by muscle, with each person's
    latest top set and how it changed ("↑ 2.5 kg", "→ same", "new"), a search box, and a This month
    summary (new bests, what went up, new exercises). Tap one for a chart of both people over time
    and the session history. The chart can show the top set, an estimated 1-rep max (Epley) or
    volume, over 3 months, 1 year or everything, per gym or **All gyms**; tap a point for that
    session's details.
13. **Plans:** each exercise's **⋮** has Swap, Move up, Move down and Remove. The copy icon on a plan
    card duplicates the plan.
14. **Default sets × reps** (Settings → New exercises, shared by the pair) is what every exercise starts
    with when you add it to a plan or workout.
15. **Your own exercises** can have a photo: **Take** (camera) or **Choose** (gallery) when you create
    one, or later from its details. Tap its picture in a workout or the picker. Photos are shrunk to
    about 800 px and stored in Firestore, so they sync without Firebase Storage. The details screen
    also lets you **Edit** your own exercise (a new name carries its plans, history, weights, notes
    and charts over) or **Delete** it.
16. **History** opens with the last 8 weeks at a glance (a square per day you trained, each week's
    Monday date and count, this week highlighted), a search box (workout, exercise or gym name) and a gym filter. Search covers the
    workouts loaded so far; **Show older workouts** at the bottom loads more.
17. **Where's my partner:** during a workout, a line under the gym shows what your partner is on,
    e.g. "Graciela · Leg press, set 3 · just now", from the set they last changed. Tap it to jump there.
18. **Appearance** (Settings, per phone): follow the phone, or always light or dark, and optionally
    Android 12+ wallpaper colours instead of Gym's teal (you) and violet (your partner).
    **Language** (same place): the phone's language, English or Español. Spanish covers sign-in,
    pairing, Home, Quick start, starting a workout and Settings so far; other screens and exercise
    names are still English. Translations live in `Spanish.kt`, keyed by the English text (`t("…")`).
19. **Warm-up and Cool-down** (in a plan, and editable during a workout): two optional lists of moves, done as a circuit with a
    number of rounds (e.g. 4 mat exercises × 3 rounds). They're picked from a warm-up and
    mobility catalogue (cardio, dynamic moves, stretches and foam rolling, all with photos and
    how-to steps) or your own exercises. A workout shows the warm-up above the exercises and
    the cool-down after them; tap a move for its how-to. Cardio moves take minutes, which can be
    filled from a watch session (see Watch data). Nothing else is logged for them. Past workouts
    keep the lists they had, and Repeat copies them. The catalogue is generated by
    `tools/make_mobility.py` from the same free-exercise-db as the main one.
20. **Saved** (fourth tab on Home): shared links, as **Recipes** or **Warm-ups**. In your browser,
    Instagram or any app, tap **Share → Gym** (or paste a link), then pick recipe or warm-up, and for a warm-up
    the muscles it's for. Gym fills in the page's picture, title and site from its link preview. Add a
    note, tags and a ★; search and filter by tag, muscle or favourites; tap a card to open the page.
    A workout shows **Saved warm-ups (n)** for the muscles it trains. Synced live between you.
21. **Screen readers:** every weight, reps and tick box says whose set it is, e.g. "Chris, set 2,
    weight in kilos".
22. **Suggest a plan** (Suggest tile on Home): counts finished sets per muscle over the last 8 weeks
    (Just me, or Both of us, where each muscle counts whoever of you trained it least) and builds a plan. **Auto** focuses on the least-trained muscles; or pick
    up to two main groups (Chest, Back, Legs, Glutes, Shoulders, Arms, Core), which get 4 exercises
    each over all their parts (quads, hamstrings, lats, rear delts…) plus 2 for the partner muscle
    (chest or shoulders + triceps, back + biceps, legs ↔ glutes), which can be left out. Muscles
    trained in the last 4 days rest, with a warning ("You trained Chest 1 day ago"). Exercises
    you already do come first; **Other exercises** rotates them; **Save plan** adds it to Plans.
    **See muscle balance** opens the same numbers as a chart. A group whose main part lags far
    behind (hamstrings under half of quads) counts as only as trained as that part, and its plan
    starts there. Each set counts in full for the exercise's main muscle and as **half a set** for
    the muscles it also works: rows for biceps and rear delts, presses for triceps and front delts,
    squats for glutes, hip thrusts and kickbacks for hamstrings. For your own exercises, **Edit**
    shows the guess under **Also works**, where you can change it.
27. **Muscle balance** (top of the Progress tab): sets per muscle as bars, least trained first, for
    Just me or Both of us over 4 weeks, 8 weeks or 3 months, counted the same way as Suggest. For both
    of you each bar is in the colour of whoever trained that muscle least (grey when it's even);
    resting muscles are faded. Tap a muscle for its parts and its sets per week for each of you.
23. **Grips and handles:** an exercise can have a grip (Narrow, Wide, V-handle, Rope, or any typed
    one), set from its setup line or the plan editor. Weights, last time and charts are kept per
    grip. **Add another grip** in an exercise's menu adds it again with a different grip.
24. **Next weight:** when every set at last time's top weight hit the target reps, the card offers
    the next step up (1 kg for light dumbbells, 2.5 kg up to 50 kg, then 5 kg) in one tap.
25. **Watch data:** watch sessions from Health Connect (Android) or Apple Health (iPhone) are matched
    to warm-up and cool-down cardio moves by kind and time, filling their minutes, calories and heart
    rate. Cardio with no matching move is offered as a move to add. A walk that starts and ends
    during the workout counts as a treadmill walk (Fitbit saves those as plain walks). A finished workout can take
    calories and heart rate too. Calories are summed per app so two apps don't count twice.
26. **Exercise photos:** tap a Start or Finish photo (or your own exercise's photo) to see it full
    screen; pinch or double-tap to zoom.
28. **EMOM timer:** an exercise's menu → EMOM timer sets rounds, reps and an interval (0:30–5:00);
    the exercise's target becomes rounds × reps. Start gives a 10-second lead-in. It's silent (no
    sound or vibration, for a public gym with the phone propped up in view; the screen stays on): the
    bar at the bottom flashes "Go!" as each round starts and shows "Round 3 / 10" with the time left,
    plus +1 / +5 to add rounds without breaking the rhythm. Your sets are topped up to the rounds and
    reps; the rest timer stays off while it runs. Ticking a set at a new weight moves your later
    unticked sets to it (unless you planned a ramp set by set). The interval is kept on the exercise,
    so Repeat keeps it, and plans can set it too (setup → EMOM), which shows a Start button on the
    card. On this phone only.

## Fast build for your phones

The debug build is slow. For everyday use, install the optimised release build. It's code-shrunk
(about 4 MB instead of 29 MB), signed with the debug key so it installs over the debug app, and
Google sign-in keeps working:

```bash
./gradlew :androidApp:assembleRelease
adb install -r androidApp/build/outputs/apk/release/androidApp-release.apk
```

A Play Store upload would need its own signing key; that's still to be set up.

## Tests

```bash
./gradlew :composeApp:testAndroidHostTest
```

There are 164 unit tests. They cover the weight memory, personal bests, progress records, machine
notes, repeating a workout (pre-fill, re-fill on gym, brand, type or grip changes, what's remembered
at finish, and "Last time"), grips, linked machines and free weights across gyms, the missing
weight/reps prompt, plan suggestions (focus, partner muscles, resting), muscle balance, the Progress overview,
automatic workout names, number parsing, ids and invite codes, the exercise catalogue (no
duplicates, every photo has instructions, photo links pinned), renaming your own exercises, the
chart values, History calendar, search and partner position, reading link previews, holds (top set,
bests and labels by time) and the data export.

### Testing the security rules

`tools/rules_test.py` checks `firestore.rules` against Google's local Firestore emulator, so a change
to the rules can't quietly open your data to others. It plays you, your partner, a stranger, someone
joining with a code, an anonymous sign-in and nobody signed in, and checks who can read or change
what: profiles, invite codes, joining and leaving a pair, and everything inside it. It also sends
the same batched writes the app does (creating a pair with its gym and code, leaving and retiring the
code) and checks a stranger can't add themselves and write in one batch, and that someone who left
can't come back without a new code. Python's standard
library is all it needs.

```bash
python3 tools/rules_test.py
```

It needs the emulator `.jar` in `tools/firestore-emulator/` (not in git, about 140 MB) and Java 25 or
newer. Android Studio's bundled Java is found automatically; otherwise set `JAVA25=/path/to/java`. To
get the `.jar` again:

```bash
curl -o tools/firestore-emulator/cloud-firestore-emulator-v1.23.0.jar https://storage.googleapis.com/firebase-preview-drop/emulator/cloud-firestore-emulator-v1.23.0.jar
```

A push that changes `firestore.rules` or its tests runs them first (`tools/git-hooks/pre-push`, a few
seconds) and is stopped if one fails or they can't run. Turn that on once per clone:

```bash
git config core.hooksPath tools/git-hooks
```

After changing `firestore.rules`, commit and push, and only then paste the rules into the Firebase
console and publish them: publishing there isn't checked by anything. When the app and the rules
change together, as when joining began to need the saved code (`joinCode`), update both phones first:
the new app works with the old rules, but an old app can't join or leave a pair under the new ones.

### One side and holds

Any exercise can be set to **One side** (one arm or leg at a time) or **Hold** (a timed hold, such as a
plank): in a plan, use the Type chips; during a workout, use the setup line under the exercise name.
One-side sets are logged and compared like any other (weight × reps). For a hold, the reps are the
seconds held, and a best is the longest hold. Each type's weights are remembered separately from the
normal version, so a one-leg leg press never pre-fills from a regular leg press.

One side is stored under the field name `isometric` (and `~iso` in setup keys), the flag's first name,
which was only ever used to mean one side; keeping it means older data and app versions still match.

### Gyms and machine brands

- **Setting up gyms:** use **⋮ → Gyms** on the home screen. "Our gym" (Technogym and gym80) is created
  automatically. You can add other gyms with their machine brands and choose which one is home.
- **Starting a workout:** when you have more than one gym, the app asks where you're training. The gym
  chip at the top of a workout changes it afterwards.
- **Per exercise:** tap the small **Machine / gym** line under an exercise name to record the brand
  used, such as gym80, or to mark that one exercise as done at a different gym. Plans can store a
  preferred brand for machine and cable exercises.
- **Last weights** are remembered per *exercise + gym + brand* (and grip and type), so a gym80 leg
  press never pre-fills from a Technogym one or from another gym. Changing gym or brand mid-workout
  swaps the pre-filled weights on sets you haven't ticked off or typed over.
- **Free weights** (dumbbell, barbell, kettlebell and bodyweight) count as one setup at every gym:
  the pre-filled weight, last time, progress and bests come from the latest session anywhere.
- **The same machine at several gyms:** link identical machines so they share progress, bests and
  pre-filled weights (the most recently used one wins). Link from the exercise's Progress screen
  (**Same machine at another gym?**, which also offers gyms where you haven't done it yet) or during a
  workout from the setup line (**Same machine as**, e.g. "Evo Oerlikon · last 15 kg"); the setup line
  then says "same as Evo Oerlikon". Links are stored on the pair, so both of you share them.

## Firebase setup (one time)

1. Go to <https://console.firebase.google.com> and choose **Add project**. Name it anything, e.g. `gym`.
   Analytics is optional.
2. Under **Build → Authentication → Get started → Sign-in method**, enable **Google** and pick a
   support email.
3. Under **Build → Firestore Database → Create database**, pick a region near you and start in
   **production mode**.
4. Under **Firestore → Rules**, paste the contents of [`firestore.rules`](firestore.rules) and click **Publish**.
5. Under **Project settings → Your apps → Add app → Android**, enter the package name `com.gym.app`
   and your **debug SHA-1** (command below). Google sign-in fails with no clear error without it.
6. Download `google-services.json` and put it at `androidApp/google-services.json`. Do this *after*
   enabling Google sign-in, so the file includes the OAuth client the app needs.
7. Rebuild. Without that file the app builds but shows a "Firebase isn't set up" screen.

To get the debug SHA-1, which is unique to this computer:

```bash
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android | grep SHA1
```

When you publish to the Play Store, also add the SHA-1 from Play Console → App integrity.

For testing on the emulator, use a system image with Google Play and add a Google account under
Settings → Passwords & accounts.

## Build & run

Open the `Gym` folder in Android Studio and run `androidApp`, or from a terminal:

```bash
./gradlew :androidApp:installDebug
```

### iPhone

The iPhone app needs `iosApp/iosApp/GoogleService-Info.plist`: in the Firebase console, add an iOS app
with bundle ID `com.t0ph0id.gym` and download the file (it's not in git). Without it the app shows
setup instructions. The build copies it in and registers Google sign-in's return URL from it.

Open `iosApp/iosApp.xcodeproj` in Xcode, pick your team under Signing & Capabilities, choose the
iPhone or a simulator, and press Run. From a terminal (simulator, signed to run locally):

```bash
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -destination 'platform=iOS Simulator,name=iPhone 17' -derivedDataPath iosApp/build/dd CODE_SIGN_IDENTITY=- CODE_SIGN_STYLE=Manual DEVELOPMENT_TEAM= build
```

Don't build it with `CODE_SIGNING_ALLOWED=NO`: an unsigned app can't use the keychain, where Firebase
keeps the signed-in account, so sign-in fails or the app hangs on a blank screen.

With a free Apple ID the app on the phone expires after 7 days; plug the phone in and Run again.

**Installing on someone else's iPhone by cable (free Apple ID):**

1. On the Mac: `git pull`, check `iosApp/iosApp/GoogleService-Info.plist` is there, and do one
   simulator build first, so a broken build isn't found with the phone plugged in.
2. On the iPhone: Settings → Privacy & Security → **Developer Mode** on. It restarts the phone and
   asks to confirm after the restart. (The switch only shows up once the phone has been plugged
   into a Mac with Xcode open, so do step 3 first if it's missing.)
3. Plug it in with a cable, unlock it, and tap **Trust** on "Trust this computer?".
4. In Xcode: open `iosApp/iosApp.xcodeproj`, target iosApp → Signing & Capabilities → Team: your
   Personal Team, then the same for the ShareExtension target (sign in under Xcode → Settings → Accounts if it isn't listed). Leave the bundle ID
   as it is: Firebase knows that one.
5. Pick her iPhone at the top as the run destination and press Run. The first build for a device
   takes a few minutes.
6. The first launch fails with "Untrusted Developer": on the iPhone, Settings → General → VPN &
   Device Management → your Apple ID → **Trust**. Open the app again.
7. In the app: sign in with her Google account. Apple Health is asked for the first time she taps
   "Use my Apple Health sessions" on a warm-up or cool-down, or Update on a finished workout's summary; allow it there
   (iPhone Settings → Health → Data Access can change it later). Language: Settings → Language
   (it follows the phone by default).
8. Re-install every 7 days, or the app stops opening; her data is safe in Firebase either way. If
   that gets tiresome, the paid Apple Developer Program (about CHF 99 a year) allows TestFlight.

**Share → Gym** on iPhone is the `iosApp/ShareExtension` target. It leaves the link in an App Group
(`group.com.t0ph0id.gym`) and opens Gym, which asks whether it's a recipe or a warm-up. iOS has no
official way for a share extension to open its app; if that ever stops working, it says the link is
saved and Gym picks it up the next time it's opened. The first time, Gym may be under **More** at the
end of the share sheet's row of apps.

To test live sync on one machine, run two emulators, or one emulator and your phone.
Pair them, start a workout, and type on one screen.

## Exercise catalogue

The built-in exercises are in `Catalog.kt`, which has 133 exercises, including 22 kettlebell and 13
Smith machine moves. The picker can filter by equipment.
Photos and how-to steps come from [free-exercise-db](https://github.com/yuhonas/free-exercise-db),
which is public domain. Photos load from the jsDelivr CDN, pinned to one dataset commit, and Coil caches
them on the phone. The how-to text is built into the app by `tools/make_instructions.py`. Re-run that
script after adding exercises with a new image id:

```bash
python3 tools/make_instructions.py path/to/exercises.json composeApp/src/commonMain/kotlin/com/gym/app/Catalog.kt composeApp/src/commonMain/kotlin/com/gym/app/ExerciseInstructions.kt
```

Exercises you create in the app are stored per pair in Firestore, with an optional photo you take or
choose. Their muscle part (quads, lats, rear delts…) is worked out from the name.

## Asking Claude about your training

`tools/gym-mcp` is a read-only MCP server that lets Claude look at your workouts, one exercise's
history and the training balance per muscle group. It signs in with a read-only service-account key
kept outside the repo. Set-up is in [`tools/gym-mcp/README.md`](tools/gym-mcp/README.md).

## Data layout

See the comment at the top of `composeApp/src/commonMain/kotlin/com/gym/app/Models.kt`.
Each set is its own document, so both of you can edit at the same time without overwriting each other.

## Later

- iPhone: a live countdown on the lock screen during rests.
- The final app name, which also means picking a real `applicationId` before publishing. Changing it
  needs a new Android app entry in Firebase.
