# Deskpost

Deskpost is a local drafting desk for LinkedIn posts. It is a Java 21 / Maven application with a browser UI on port **8744**, a database, PDF import, headless Chrome snapshots through Playwright, and a Chrome extension that saves a post you already have open.

Deskpost does not sign in to LinkedIn and does not publish for you. You copy the finished text and post it yourself.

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
- Load `extension/` in Chrome as an unpacked extension (`chrome://extensions`). Copy the local key from the desk into the extension options, open a LinkedIn post, and click **Save this post**. The extension reads the page only when you click.

## Database

Drafts are stored in an H2 file database at `data/deskpost`. The local key for the API and the extension is created at `data/local-token` unless you set `DESKPOST_TOKEN`.

To use Postgres instead, set `DATABASE_URL` to a `postgres://` or `postgresql://` URL before starting. The value is not printed.

```bash
DATABASE_URL=postgresql://desk:secret@localhost:5432/deskpost mvn spring-boot:run
```

Tests ignore `DATABASE_URL` so they stay on an in-memory database.

## Tests

```bash
mvn test
```
