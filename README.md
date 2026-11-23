# Deskpost

Deskpost is a local desk for LinkedIn posts. It is a Java 21 / Maven application with a browser UI on port **8744**, a SQLite database, PDF import, headless Chrome snapshots through Playwright, a For you link grid, and a Chrome extension that saves a post you already have open.

Deskpost does not store your LinkedIn password and does not publish, follow, or message anyone. You copy a finished draft and post it yourself.

## Run

Requires Java 21 and Maven.

```bash
mvn spring-boot:run
```

Open [http://localhost:8744](http://localhost:8744).

The first launch may take a moment while Playwright prepares its driver. Snapshots use the Chrome already installed on the machine. If that Chrome cannot start, Deskpost tries Playwright's Chromium. The on-screen preview works either way.

## What you can do

- Write a draft with a hook, body, and hashtags. The counter tracks LinkedIn's 3,000-character limit.
- Mark a draft ready, archive it, duplicate it, or keep a schedule note. The schedule is stored only.
- Drop in a PDF export of a post. The text becomes a new draft.
- Snapshot the feed card with headless Chrome. The image is stored next to the draft.
- Download the Chrome extension from the desk. The header button is the current release, and the Drafts page lists every release with its own **Download extension** button and version number. Unzip the file, open `chrome://extensions` in the Chrome you are using, turn on Developer mode, and choose **Load unpacked**. That attaches the extension to that browser. Copy the local key from the desk into the extension options, open a LinkedIn post, and click **Save this post**. The extension reads the page only when you click. You can still load the `extension/` folder unpacked when you are working from a checkout of the current release.
- Open **For you**. The **Open Chrome in** menu chooses where the tab goes. If Chrome is already open, For you opens in a new tab. A new window starts only when Chrome is not running. **Server** uses the machine running Deskpost. When that Chrome was started by Deskpost, the new tab is collected: each post is snapshotted, the ••• menu is opened, and **Copy link to post** supplies the URL. When some other Chrome is already open, the tab is added there and a second window is not started. **This browser** opens the tab in the Chrome you are using. The extension has to be loaded in that Chrome; the page then says it is attached and the extension opens the tab in the current window. The grid stores the URL, the date copied, and the snapshot, up to 100 rows. Check one, several, or all, then delete those rows or copy them to Excel. You can also paste a link by hand. Sign in yourself when Chrome asks. The drafting desk stays on the Drafts page.

## Database

Drafts and copied post links are stored in SQLite at `data/deskpost.sqlite`. Snapshots are files under `data/`. The local key for the API and the extension is created at `data/local-token` unless you set `DESKPOST_TOKEN`.

To use Postgres instead, set `DATABASE_URL` to a `postgres://` or `postgresql://` URL before starting. The value is not printed.

```bash
DATABASE_URL=postgresql://desk:secret@localhost:5432/deskpost mvn spring-boot:run
```

Tests ignore `DATABASE_URL` and use their own SQLite file.

## Versions

The release number is the `<version>` in `pom.xml`. The desk, the download button, the zip name, and the extension manifest all use it. For each release:

1. Copy `extension/` to `src/main/resources/extension-releases/<current-version>/` before changing the extension files, if that snapshot is not already there.
2. Raise the version in `pom.xml` and set the same number in `extension/manifest.json`.
3. Add that release at the top of `src/main/resources/releases.json`.

The app refuses to start when those three numbers disagree. This release is 1.3.0. Earlier releases are 1.2.0, 1.1.0, and 1.0.0.

## Tests

```bash
mvn test
```
