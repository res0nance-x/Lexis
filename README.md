# Lexis

A fast, completely offline, ad-free Android dictionary and Scrabble companion built with Jetpack Compose and Material 3.

Everything is bundled inside the app—no internet connection, no account, no ads, and no separate database downloads required.

## Features

- **3-state word & Scrabble feedback** right in the search bar:
  - **Green** — Valid Scrabble word (with standard tile score badge)
  - **Neutral** — Valid dictionary word, not playable in Scrabble
  - **Red** — Not a recognized word
- **Expandable summary cards:** Shows a compact preview at the top (headword, IPA, pronunciation via Android `TextToSpeech`, bookmark button, Scrabble status pill, case variants, top 2 senses, and inline base-word gloss for referral-only entries) so long entries like *set* don't bury the word list. Tap **Full entry** to expand all parts of speech, numbered senses with usage tags (`obsolete`, `archaic`, `slang`, `rare`, etc.), resolved base definitions, etymology, inflected forms, synonyms, antonyms, homophones, and rhymes.
- **Unlimited on-demand browsing:** Prefix browsing uses `O(log N)` binary search ranges directly over the sorted dictionary and Scrabble word list—no result cap and no upfront list copy, with exact total counts.
- **Flexible search modes:**
  - **Prefix** (default) — live browsing as you type
  - **Wildcard** (auto-detected) — use `*` for any letters or `?` for a single letter (e.g., `q*z`, `?at`)
  - **Contains** — substring search with automatic infinite-scroll pagination (`150` per page)
  - **Fuzzy** — typo-tolerant Damerau-Levenshtein matching, plus automatic *Did you mean?* fallback
  - **Sounds like** — two-layer phonetic search combining real IPA skeletons with Double Metaphone
- **Discovery & exploration:** Toggle **Scrabble only** at any time, jump across tappable synonyms/forms/base words with in-app Back history, pick a **Random** word, and save **Bookmarks** and **Recent** lookups locally.
- **Privacy-first:** Requires no internet or storage permissions (only `<queries>` for Android `TTS_SERVICE`).

## Bundled Dictionary Data

All dictionary files live in `app/src/main/assets/` and are intentionally committed to the repository so the project builds directly after cloning (each file is well under GitHub's 100 MB per-file limit).

| File | Size | Contents |
| --- | --- | --- |
| `dict.core` | 47.17 MB | 1,395,296 headwords · 1,497,821 entries · 1,793,689 senses · IPA for 101,432 headwords (7.3%) |
| `dict.extras` | 30.51 MB | Etymology, forms, synonyms, antonyms, rhymes, homophones, related forms (92.7% of headwords) |
| `dict.search` | 4.80 MB | Front-coded Deflate search & IPA skeleton index |
| `words.txt` | 2.69 MB | 279,496-word uppercase Scrabble reference list |

`dict.core` and `dict.extras` are stored uncompressed inside the APK and read directly via `AssetFileDescriptor` + `FileChannel` positional reads—so they are never copied to internal app storage on first launch.

## Building

- **Requirements:** Android Studio (or JDK 11+ with Android SDK 37), Android 10+ (`minSdk = 29`)
- **Build debug APK:**
  ```bash
  ./gradlew assembleDebug
  ```
- **Run unit tests** (verified against the real bundled assets):
  ```bash
  ./gradlew testDebugUnitTest
  ```
- **Install to a connected device:**
  ```bash
  ./gradlew installDebug
  ```

## Project Structure

```text
app/src/main/
├── assets/                   # Bundled offline dictionary & Scrabble word list
├── java/r3/lexis/
│   ├── MainActivity.kt       # Edge-to-edge host, TextToSpeech, back stack handling
│   ├── data/
│   │   ├── DictionaryRepository.kt  # Async asset loading, virtual prefix & paged search
│   │   └── UserPrefsStore.kt        # Local bookmarks & recent lookups
│   ├── dictionary/           # Zero-dependency binary dictionary & search reader
│   │   ├── BlockStore.kt
│   │   ├── Dictionary.kt
│   │   ├── Model.kt
│   │   ├── Phonetics.kt
│   │   ├── ScrabbleWordList.kt
│   │   └── SearchStore.kt
│   └── ui/
│       ├── LexisScreen.kt
│       ├── LexisViewModel.kt
│       ├── components/WordDefinitionCard.kt
│       └── theme/
```

## Attribution & Data Sources

- **Dictionary entries & lexical data:** Derived from English [Wiktionary](https://en.wiktionary.org/) via [Kaikki.org](https://kaikki.org/) and [wiktextract](https://github.com/tatuylonen/wiktextract) (Tatu Ylönen). Wiktionary content is licensed under the [Creative Commons Attribution-ShareAlike 4.0 International License (CC BY-SA 4.0)](https://creativecommons.org/licenses/by-sa/4.0/).
- **Binary format & extraction:** Built with the companion **WikiExtract** tool; reader code in `r3.lexis.dictionary` uses only the Kotlin/Java standard library (`java.util.zip`).
- **Phonetic matching:** Incorporates Lawrence Philips' Double Metaphone algorithm alongside coarse IPA phoneme skeletons derived from Wiktionary pronunciations.
- **Scrabble word list (`words.txt`):** Used purely as a sorted uppercase lookup list for validity checks, Scrabble-only browsing, and tile scoring. *Note for forks/redistributors:* Verify the licensing status of any tournament word list you distribute for your region; you can drop any sorted uppercase A–Z word list into `app/src/main/assets/words.txt` without code changes.

## License

- **Application source code:** Licensed under the [MIT License](LICENSE).
- **Dictionary dataset (`dict.core`, `dict.extras`, `dict.search`):** Subject to [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) from Wiktionary / Kaikki.org (not covered by the MIT License).
