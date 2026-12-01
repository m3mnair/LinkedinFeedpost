# LinkedinFeedpost

LinkedinFeedpost is a local desk for LinkedIn posts. It is a Java 21 / Maven application with a browser UI on port **8744**, a SQLite database, PDF import, headless Chrome snapshots through Playwright, a For you link grid, and a Chrome extension that saves a post you already have open.

LinkedinFeedpost does not store your LinkedIn password and does not publish, follow, or message anyone. You copy a finished draft and post it yourself.

## Run

Requires Java 21 and Maven.

```bash
mvn spring-boot:run
```

Open [http://localhost:8744](http://localhost:8744).

The first launch may take a moment while Playwright prepares its driver. Snapshots use the Chrome already installed on the machine. If that Chrome cannot start, LinkedinFeedpost tries Playwright's Chromium. The on-screen preview works either way.

## What you can do

- Write a draft with a hook, body, and hashtags. The counter tracks LinkedIn's 3,000-character limit.
- Mark a draft ready, archive it, duplicate it, or keep a schedule note. The schedule is stored only.
- Drop in a PDF export of a post. The text becomes a new draft.
- Snapshot the feed card with headless Chrome. The image is stored next to the draft.
- Download the current Chrome extension from the desk. The button shows only that version. Unzip the file, open `chrome://extensions` in the Chrome you are using, turn on Developer mode, and choose **Load unpacked**. That attaches the extension to that browser. Copy the local key from the desk into the extension options, open a LinkedIn post, and click **Save this post**. The extension reads the page only when you click.
- Open **Saved posts** and click **Start capture**. It opens your LinkedIn homepage, clicks **Saved items** on the left, then **Saved posts and articles**. For each item it clicks the three dots and copies the link into a separate grid. A separate **Saved articles** list is copied after the posts list ends.
- Open **For you** and click **Start capture**. It follows **Open Chrome in**. **This browser** captures in the Chrome you are using after you load the extension: it opens For you in a new tab, snapshots each post, and stores the link. **Server** captures in LinkedinFeedpost's own Chrome. The grid stores the URL, the date copied, and the snapshot. That add is automatic. The manual add happens only when you paste a copied link into the field. **Open** only chooses where a tab opens. If Chrome is already open, that action adds a tab instead of a window. Check one, several, or all rows, then delete them or copy them to Excel. Sign in yourself when Chrome asks. The drafting desk stays on the Drafts page.

## Database

Drafts and copied post links are stored in SQLite at `data/deskpost.sqlite`. Snapshots are files under `data/`. The local key for the API and the extension is created at `data/local-token` unless you set `DESKPOST_TOKEN`.

To use Postgres instead, set `DATABASE_URL` to a `postgres://` or `postgresql://` URL before starting. The value is not printed.

```bash
DATABASE_URL=postgresql://desk:secret@localhost:5432/deskpost mvn spring-boot:run
```

Tests ignore `DATABASE_URL` and use their own SQLite file.

## Versions

The desk shows one release, the `<version>` in `pom.xml`. The download button, the zip name, and the extension manifest use that number. For a new release, raise it in `pom.xml`, set the same number in `extension/manifest.json`, and replace the entry in `src/main/resources/releases.json`. The app refuses to start when those numbers disagree. This release is 1.21.0. The download is named LinkedinFeedpost-1.21.0.zip. Reload the extension after each new download. Chrome lists it as LinkedinFeedpost. The icon shows On when it can reach LinkedinFeedpost and Off when it cannot. Open the icon to read Connected or Not connected. Start capture writes each step to `data/capture.log` and to the Capture log on the For you page.

## Tests

```bash
mvn test
```
