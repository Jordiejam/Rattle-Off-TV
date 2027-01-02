# Rattle Off

"Name them all" quizzes on your TV, using your phones to type. Play alone against the clock, or race each other.

The TV app runs the game itself, so there are no accounts and nothing to install on phones. Everyone just needs to be on the same Wi-Fi.

## Play on a TV

For Android TV and Google TV, including Chromecast with Google TV.

1. Install **Downloader** from the TV's app store, and allow it to install unknown apps in the TV's settings.
2. In Downloader, open `github.com/Jordiejam/Rattle-Off-TV/releases/latest/download/rattle-off.apk`
3. Open Rattle Off and scan the QR code with your phone.

Rattle Off is in alpha, so expect changes and the odd bug. When there's a new version, an **Update** button appears on the TV's first screen. The first time, Android asks you to allow Rattle Off to install apps. Version 1 doesn't have the button, so update that one through Downloader.

Playing alone, the TV shows what's being typed and how each guess went, so a team can share one phone. In a race, guesses stay on the phones, unless it's First to it.

When a list is too long for one screen, left and right on the remote turn its pages, during a round and in the results. The TV also goes to each new answer by itself, but waits 10 seconds after you turn a page.

**On a laptop**, go to the address on the TV. The page spreads out to fill the window, with everyone's scores at the side. Whoever is in charge gets a list of quizzes to search: press `/`, type part of a name, then press Enter to pick the top one and Enter again to start. In a round, whatever you type goes in the answer box, Esc clears it, and up and down move between clues.

## Play on a computer

You need Java 17 or newer.

```
./gradlew :desktop:run
```

Open <http://localhost:8080/tv> as the TV, and <http://localhost:8080> as a phone. For more players in the same browser, add `?player=2`, `?player=3` and so on. Arrow keys, Enter and Escape work like the TV remote.

Pages in `web/` are served straight from disk, so edit one and refresh to see the change.

## Add quizzes

The app comes with packs of books, brands, countries, food and drink, films, football, geography, history, science, sport, words and "Name 5" quizzes. To add more, tap "Add or make quizzes" on your phone.

- **Quiz packs:** one file holding any number of quizzes. Save it on your phone, then choose it. You can choose several at once, or a zip of them. Adding a newer version replaces the old one, and keeps best scores for quizzes that haven't changed. If a pack has quizzes that are already in another, they move to the new one along with their best scores. Any that are built into the app are left out, and packs already on the TV lose theirs in the same way when an update builds them in.
- **Make your own:** it writes instructions for any AI chat, then checks what you paste back.

Both stay on that TV, including when the app updates.

## Players and the leaderboard

Give the same name each time and Rattle Off knows it's you. Once you've played, your name is there to tap when you next join. There are no passwords, so anyone can tap it, but not while you're playing.

The TV keeps every result, including when the app updates. "Leaderboard", on the TV's first screen and on phones, shows who has won the most races and at the chosen quiz, everyone's best score, how many tries they've had and what they got on their first. Only rounds with a timer where somebody scored count as tries. Playing alone counts towards best scores, but not wins. If a quiz changes, its best scores start again.

When picking a quiz, a tick marks those that someone who has joined has played before, going by the same rounds as tries.

Whoever is in charge of the game can remove people and teams from the leaderboard on their phone.

## Teams

To play together on one phone, tap "New team" when you join, name it, and choose who's in it. They can be people who have played before or new ones. Next time, the team is there to tap.

A team plays alone, so nothing can start while someone else has joined too, and nobody can join during its round. It has its own scores, first attempts and used "Name 5" answers, and never changes its members' best scores. Leaderboards mark which scores are a team's.

"My records", on your phone, lists every quiz you've scored in, with your own best and the best of each team you played it in.

## Tournaments

Once two people have joined, "Start a tournament" appears on the TV and the host's phone. Choose whether everyone picks one, two or three quizzes, and how points work:

- **By place:** each quiz gives 10 points for first, then 8, 6, 5, 4, 3, 2 and 1, so they all count the same.
- **By answers:** each quiz is out of 100, for the share of its answers you got. In hot potato and First to it, the best score gets 100 and the rest are measured against it.

Either way, scoring nothing gets nothing. Everyone vetoes a subcategory on their phone, then picks quizzes from what's left. The "Name 5" ones can be picked as hot potato, and the rest as First to it. They're played in a random order, always with a timer, and between equal totals whoever won more quizzes is ahead.

If someone leaves, they keep their points and their quizzes still get played, and they can come back under the same name. Anyone else can join partway. Closing the app on the TV ends the tournament.

## Settings

Once you've picked a quiz, you can turn its timer on or off on the TV or the host's phone. Rounds without a timer end when everyone has finished or given up, and their scores aren't kept.

In company, **giving up is a vote**. Press "Give up" on your phone and the TV and the other phones show that you want to, but you can carry on answering. The round ends once everyone who hasn't finished agrees. Press it again to take your vote back. Alone, it ends the round straight away, and in hot potato it drops you out.

The first ten "Name 5" categories, such as animals or food and drink, deal a new prompt every round: "Name 5 mammals beginning with B". Easy asks for one thing and hard for two at once. "Play again" goes straight on to the next. With "Unlimited" on, they roll on by themselves: when everyone has finished or time runs out, you see how it went for a moment, and then the next one starts. "Skip" on the TV or the host's phone moves on early. To stop, press "Finish" on the host's phone, or Back twice on the TV. Skipped prompts, and the one you stop on, aren't scored. If an answer doesn't count, it says why, or that it isn't on the list. Each level has its own best scores. In a tournament they're always easy.

In the rest of the "Name 5" quizzes, under "Pick one yourself", you name any 5, 10 or 20 of a long list. Their timer starts off, and each size has its own best scores. "Obscure" turns down the best-known answers. When you play alone, answers you've used in earlier rounds alone don't count. On your phone, you can turn that off with "No repeats", or reset it to make the quiz's whole list available again.

**Hot potato** is another way to play the "Name 5" lists. Take turns to name one that nobody has said yet, and a right answer passes the potato on. You get 15 seconds a turn for the first five times round, 10 for the next five, then 5. Run out and you lose one of your two lives and 2 points. Answers score 2, or 1 if they're well known, and nobody goes below 0. It ends when one player is left, and the most points wins. You can only type when you have the potato, and phones list everything said so far. Alone, you play until you're out, and the TV keeps your best score. Wrong or repeated answers only cost time. In company it counts towards wins.

**First to it** is the usual way to race at quizzes that want every answer. Once someone gets an answer it's gone for everyone else, and every screen shows it in their colour. A name that fits several answers takes all that are left. The round ends when they've all gone, time runs out or everyone has given up, and the most answers wins. Once nobody could even draw level with the leader, they've won and can't take any more. The others play on for what's left, but if there's only one of them the round ends. It counts towards wins, but not best scores.

In the "Name 5" quizzes it means nobody can use an answer that someone else has already named. Everything named goes up on the TV, but everyone still has to name 5 of their own, and the first to do it wins. The categories pick prompts with enough answers to go round.

Turn it off to have everyone fill in a board of their own, which counts towards both. The setting appears when two or more people have joined, and it's back on for the next quiz you pick.

If a quiz shows clues beside its blanks, you can turn them off for a harder round, which has its own best scores. Fill-in-the-blanks quizzes always show theirs. That means any quiz with `__` in a `hint`.

In some quizzes, such as matching quotes to who said them, you **pick a clue** first and your answer only counts for that one. Your phone starts on the first clue. Tap another to switch to it, or Skip to come back to it later. Press enter to send an answer, and try as often as you like.

## Themes

Pick one with the "Themes" button on the TV, where light and dark mode are too. Phones match the theme, but follow their own light or dark setting.

Use the TV sound settings under Themes or in the host phone’s lobby to mute effects or adjust their volume. The TV remembers both settings. Phones stay silent. When playing on a computer, click or press a key on the TV page to enable audio.

Each theme has a matching folder in `web/sounds/`. Use the same MP3 filenames as `standard`. The TV varies the pitch of the tick and correct answer to match the clock and scoring streaks.

To add one:

1. In `web/theme.js`, add it to `THEMES`, and draw its icon in `ICONS`.
2. Copy one of the `web/theme-*.css` files, and link that from the three pages. Every theme sets the same colours, for both light and dark.
3. Add its sounds, in a folder of the same name in `web/sounds/`.
4. For the TV app's icon, add an `icon_` and a `banner_` drawable in `android/`. Then add a launcher for it in `Launcher.kt` and `AndroidManifest.xml`.
5. Add the icon to `ICONS` in `LoadingScreen.kt`, for the loading screen.

### Make a pack

Put quiz files in a folder named after the pack, then:

```
./gradlew :desktop:run --args="pack 'path/to/My pack' path/for/the/result"
```

It checks every quiz first and says what to fix. Each quiz file looks like this:

```json
{
  "title": "The Beatles",
  "category": "Music",
  "subcategory": "Bands",
  "difficulty": "easy",
  "seconds": 60,
  "answerLabel": "Beatle",
  "hintLabel": "Instrument",
  "source": "Where the facts came from",
  "slots": [
    { "answer": "Ringo Starr", "accept": ["Ringo"], "hint": "Drums" }
  ]
}
```

Only `title` and `slots` are required. For the quiz itself:

| Field | What it does |
|---|---|
| `title` | Its name, which has to be different from the rest of the pack |
| `category`, `subcategory` | Where it's listed. Once a category has a subcategory, its quizzes without one go under "General" |
| `difficulty` | `easy`, `medium` or `hard`. It's `medium` if left out |
| `seconds` | The time limit, from 10 to 3,600. It's 300 if left out |
| `answerLabel`, `hintLabel` | What to call the answers and the hints |
| `source` | Where the facts came from, shown at the end |
| `slots` | The answers, up to 300 |
| `targets` | For a quiz like the "Name 5" ones: how many to name, such as `[5, 10, 20]`. `seconds` is then the time for the smallest, and there can be up to 2,000 answers |
| `draw` | To play a long list a few at a time, how many to pick at random each round. None come up again until the rest have. `seconds` is the time for those, and there can be up to 2,000 answers. About 30 fit on the TV at once, or 20 with pictures |
| `pickClue` | `true` if it would be too easy to get answers by typing every name you can think of. Players then pick a clue to answer, and an answer shared by several slots has to be given for each |
| `map` | Makes it a map quiz |

And for each answer in `slots`:

| Field | What it does |
|---|---|
| `answer` | The answer |
| `accept` | Other names for it. A surname that several people share fills them all. Anything else that fits two answers doesn't count, unless players pick a clue, when it counts for the one picked, or every clue is a picture, when it fills them all |
| `hint` | A clue to show beside the blank |
| `picture` | A clue that comes with the app, such as `flags/fr.webp` |
| `whole` | If `picture` is a close-up, the uncropped one to zoom out to when the round ends: its `picture`, and where the close-up sat in it as `x`, `y` and `size` fractions. Its `credit`, such as `Jane Smith, CC BY 2.0`, shows small in the corner once it has zoomed out |
| `known` | `true` if it's too well known for obscure mode. With `targets`, marking some offers that mode. Which ones is up to you |
| `x`, `y` | Where it is on the map |
| `shape` | An area of the map to colour in, as an SVG path. If that's a plain box, written like `M0,0H100V50H0Z`, its name shrinks or turns sideways to fit inside |

Some things don't go together. `targets` can't be used with `draw` or a `map`. With a `map` and a `draw`, only the places drawn light up, so put every place in `land` too. `pickClue` works with `draw`, but not with `targets` or a `map`. Pictures don't work with `targets` or a `map`. With `pickClue`, or `draw` without a `map`, every answer needs a `hint` or `picture`.

Changing the difficulty, or moving a quiz to another category, keeps its best scores.

### Draw a map

A `map` has a `width` and `height`, which every position uses. The rest is optional:

- **`land`:** areas that aren't part of the quiz, as an SVG path.
- **`paths`:** lines, each with a `color`, `width` and `points`. The colour can be `text` or `water` to suit both light and dark mode.
- **`insets`:** zoomed-in copies of part of the map. Each has the part to copy in `from`, somewhere empty to draw it in `box`, and its own `land`.
- **`art`:** a picture that keeps its own colours in every theme, such as a game board. It's a list of `{"color": "#cfe6d3", "path": "…"}`, each an SVG path, from back to front. Names are printed on it in black, so make it pale.
- **`ink`:** a light colour for the names, if the art is dark.

`tools/make-country-maps.mjs` draws the country maps, including the light-up world map, and `tools/make-flags.mjs` makes the flags quiz. `tools/make-logos.mjs` makes the zoomed-in logos quiz, and `tools/make-photos.mjs` the zoomed-in photos quiz.

## How it fits together

| Folder | What's in it |
|---|---|
| `core/` | The rules, answer matching and server, with tests |
| `web/` | The TV, phone and quiz-making pages |
| `quizzes/` | The built-in packs, one folder each. File names must be unique across them, and changing one loses its best scores |
| `lists/` | Everything the "Name 5" categories know about, with tags. `lists.json` says which prompts are made from them |
| `pictures/` | Pictures for quizzes to use as clues, with their licences |
| `desktop/`, `android/` | Small launchers around `core` |
| `tests/` | Tests of the pages and sounds |

## Run the tests

You need Node 22.12 or newer as well as Java.

```
./gradlew test :desktop:installDist
cd tests
npm install
npx playwright install chromium
npm test
```

The first line tests the rules and server. The last plays through the real pages in a browser, and checks the sounds.

## Release a new version

1. Raise the number in `version.txt`. While it's in alpha, the middle number goes up for new features and the last one for fixes.
2. Once that's on `main`, GitHub tests it, builds the APK and leaves a draft under [Releases](https://github.com/Jordiejam/Rattle-Off-TV/releases). Further changes to `main` refresh the draft.
3. Install the draft's APK on a TV to try it, then edit the draft and press **Publish release**. TVs start offering it as an update.

Delete any older draft you decide not to publish. Don't create releases or tags by hand, because they won't have the app attached. Don't rename `build.yml` either: its run number is the build number, which has to keep going up.

Android only installs an update signed with the same key as before. Keep one in the repository's secrets as `SIGNING_KEY` (the keystore file in base64, with the alias `rattle-off`) and `SIGNING_PASSWORD`.
