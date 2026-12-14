# MyLib

<img src="app/src/main/ic_launcher-playstore.png" alt="" width="110" align="right">

[![Platform](https://img.shields.io/badge/platform-Android%207.0%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Latest release](https://img.shields.io/github/v/release/RealNeal/MyLib?label=release)](https://github.com/RealNeal/MyLib/releases/latest)

**English** · [Русский](README.ru.md)

MyLib keeps track of everything I read and watch — books, manga, anime and TV series — in one place, on the phone, without an account. The library lives in a local SQLite database, and when you want a backup you get a folder of plain Markdown files you can open in any text editor.

It started as a replacement for the mess of half-filled lists I had spread across Shikimori, Kinopoisk, Goodreads and a notes app. Most trackers assume you live on a single site; my reading doesn't. So the app lets you pull metadata from whichever site has the best entry, keeps everything local, and stays out of the way afterwards.

<!-- Screenshots go here. Drop a few PNGs in .github/screenshots and add them:
![Library](.github/screenshots/library.png)
-->

## Features

### Library

- Four shelves — Books, Anime, Manga, TV Series. Unused ones can be hidden in Settings.
- List or grid layout, remembered between launches.
- Search across titles, alternative titles, authors, genres and tags (`#tag` works too).
- Sort by recent, year, title A–Z / Z–A, author, genre or tag; filter by status with a row of chips.
- Bottom navigation in portrait, a navigation rail in landscape.

### Progress

- Chapters, episodes, volumes and seasons, with a configurable increment step for the +/- buttons.
- "Track by unit" mode for works where numbering restarts every volume or season — each volume keeps its own counter, the work's progress is the sum.
- Re-read/re-watch dates, and "abandoned at" progress for dropped works.
- Every progress change is written to an activity log that feeds the statistics.

### Covers

- Up to 10 covers per work. The detail screen shows them as a carousel; long-press a thumbnail to reorder, tap to choose the main one.
- New covers are converted to WebP (max 1024 px from the picker, 1200×1800 for downloads), and Settings has a bulk "optimize covers" action.
- Each work shows a random cover per app session, so a series with several volumes doesn't always look the same.

### Statistics

- Totals by type and by status, as donuts with legends.
- Counters for chapters read and episodes watched.
- A year heatmap, GitHub-style: weeks as columns, one cell per day, tap a cell for the numbers.
- Activity bars for the days of the current week, the last eight weeks, or the months of the current year.
- If a single save adds more than 50 units, the app asks whether it should count as activity. Marking a whole series as watched shouldn't repaint the heatmap green.
- Statistics can be exported as a readable text table.

### Metadata from the web

- 20 catalog sources (see the table below). Search by title, or paste a link — the source is detected from the URL.
- Optional enrichment: "Search extra info in other sources" fills in gaps (alternative titles, author, year, genres, tags, extra covers) from other sources in the same category. Off by default; it is noticeably slower and occasionally picks the wrong match.
- Cloudflare and DDoS-Guard protected sites fall back to an in-app WebView, so you can solve the captcha once and keep the cookies.
- Sites that move between mirrors are handled: the app remembers the last working domain for each source and rotates when one stops responding.

### Books

- Import `.fb2`, `.epub`, `.pdf` and packed `.zip` — title, description and author are read from the file itself.
- The file is copied into the app's private storage, and the "Read" button hands it to your reader app through a FileProvider.

### Backup and restore

- Export writes `Downloads/MyLibrary` with a folder per type, cover subfolders, one Markdown file per work, an `activity_statistics.txt` and a `.nomedia` file so gallery apps stay quiet.
- Import works from a folder (via the system folder picker), or from a single `.md` file.
- Works are matched by their `id`, so restoring the same backup twice updates entries instead of duplicating them.

### Look and feel

- Dynamic color (Material You) where the system supports it, plus custom colors for icons, text, stats and buttons with an HSV picker.
- Light/dark toggle in the toolbar; the app follows the system theme on launch.
- Nine interface languages: English, Russian, German, French, Spanish, Portuguese, Chinese, Japanese and Korean.
- A genre/tag manager: add, delete (optionally removing the tag from all works), merge duplicates, and translate imported genre names between English and Russian.

### Updates

- MyLib checks its own GitHub releases at launch, at most once every three days. When a new version exists you get a notification and a dialog with a download link.

## Supported sources

| Source | Category | Language |
| --- | --- | --- |
| Shikimori | anime, manga | RU |
| MangaLib | manga | RU |
| RanobeLib | ranobe | RU |
| AnimeLib | anime | RU |
| Anixart | anime | RU |
| AniLiberty | anime | RU |
| AniMetka | anime | RU |
| Remanga | manga | RU |
| RanobeHub | ranobe | RU |
| Rulate | ranobe | RU |
| MangaBuff | manga | RU |
| Kinopoisk | films, series | RU |
| Royal Road | ranobe | EN |
| Ranobes | ranobe | EN |
| ScribbleHub | ranobe | EN |
| WTR-LAB | ranobe | EN |
| MangaDex | manga | EN |
| AniList | anime, manga | EN |
| MyAnimeList | anime, manga | EN |
| IMDb | films, series | EN |

Kinopoisk uses its own API and needs a key, see below. The rest are parsed from public pages and APIs without authentication.

## Installation

Download `app-release.apk` from the [latest release](https://github.com/RealNeal/MyLib/releases/latest) and install it. Android will ask you to allow installation from unknown sources — the APK is signed with a local release key, not distributed through Google Play.

The app runs on Android 7.0 (API 24) and newer; the APK is about 14 MB.

If an install fails with a signature error, uninstall the old copy first — but export a backup before you do, since uninstalling wipes the library.

## Building from source

Requirements: Android Studio with a JDK 17, and Android SDK platform 37.

```bash
git clone https://github.com/RealNeal/MyLib.git
cd MyLib
./gradlew assembleDebug
```

The release build isn't minified, and the repo carries no signing config, so `assembleRelease` produces an unsigned APK. Sign it yourself before installing it anywhere.

Kinopoisk's API key is read from `local.properties` and injected as a `BuildConfig` field:

```properties
kinopoisk.api.key=your-key-here
```

Without it the Kinopoisk source won't return anything; every other feature works as usual. The file is gitignored, which is why the repo has none.

## Where your data lives

Nothing leaves the device unless you ask it to. Inside the app's private storage you'll find `library.db` (works and the activity log), `covers/` and `imported_books/`; preferences are in the `app_prefs` SharedPreferences. Uninstalling the app deletes all of it, so export a backup first.

An exported work looks like this — YAML-ish front matter, then the description as Markdown:

```markdown
---
id: 3f8c1d2e-...
title: The Left Hand of Darkness
type: BOOK
status: READ
author: Ursula K. Le Guin
year: 1969
chapters: 24
dateRead: 2026-02-11
genres: Science fiction, Adventure
tags: favourites
updatedAt: 1770000000000
---

A lone human envoy on a planet of ambisexual beings...
```

The folder layout is deliberately boring:

```
Downloads/MyLibrary/
├── Книги/
│   └── The Left Hand of Darkness.md
├── Аниме/
├── Манга/
├── Сериалы/
├── Обложки книг/
│   └── The Left Hand of Darkness.jpg
├── Обложки аниме/
├── Обложки манги/
├── Обложки сериалов/
├── activity_statistics.txt
└── .nomedia
```

Folder names are Russian because that's what the app has always written. On import, cover folders are matched under both their Russian and English names, so renaming them doesn't break anything.

## How it's put together

A single Gradle module, Jetpack Compose (Material 3) for everything, no XML layouts except the manifest and theme.

```
app/src/main/java/com/rn/library/
├── data/     SQLite storage, repository, import/export, genre and activity logic
├── parser/   one client per online source, a registry, URL and captcha helpers
├── ui/       screens, components, theming, localization
├── update/   self-update through GitHub Releases
└── util/     opening links in other apps, window size helpers
```

Some deliberate choices, and their costs:

- **No Room, no Retrofit.** Storage is a hand-written `SQLiteOpenHelper` with list fields stored as JSON in text columns; networking is `HttpURLConnection` and `org.json`. It keeps the dependency list short and the APK small, at the price of a lot of manual mapping code.
- **No ViewModel, no Navigation-Compose.** Screens hold their state with `remember` and switch by state; details, add/edit and settings are full-screen layers over the library. Simple to follow, but the composables are large.
- **No web scraping framework.** Each source is a separate `ICatalogSource` implementation with its own URL matching, search and parsing, registered in `CatalogSourceRegistry`. Adding a site means one new file plus a line in the registry.

## Known limitations

- No cloud sync, no accounts, no sharing between devices. Backup and restore is the way to move a library.
- No star ratings or favourites, and no counting of what you've re-read beyond the dates you enter.
- No built-in reader: book files are opened in whatever reader app you have installed.
- Sources change their markup all the time, so a parser can break without notice. If a source stops working, open an issue with the URL that failed.
- Genre translation only covers English and Russian; other languages get the names exactly as the source returned them.
- Statistics for imported history are kept under a synthetic `imported_stats` id, so they appear in charts but not in the per-work totals.

## Contributing

Bug reports and fixes are welcome. For parser issues please include the site, a link to a work that fails, and what you expected to see — that's usually enough to reproduce it. For code, keep pull requests small and in the existing style (Russian comments are fine, they're all over the place already).

## License

There is no license file yet, which means the code is technically all rights reserved. If you want to reuse something from it, open an issue and ask — I'm not likely to say no.

## Thanks

Jetpack Compose, Material 3, [Coil](https://github.com/coil-kt/coil) for cover loading, [compose-markdown](https://github.com/jeziellago/compose-markdown) for descriptions, and the public APIs behind Shikimori, MyAnimeList/Jikan, MangaDex, AniList, Anixart, Kinopoisk and IMDb.
