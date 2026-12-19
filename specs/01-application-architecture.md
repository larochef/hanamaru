# 01 — Application architecture and stack

**Status:** built

## Intent

A local web application: a backend on the learner's machine serves a page
opened in the browser. The browser is the best host for stylus input (Pointer
Events, pressure, telling the pen from a finger or a palm) and for Japanese
typography (`<ruby>` furigana, vertical text if ever wanted).

## Decided

- **Stack and layout**:
  - Scala 3, built with **Mill**, JDK 25 (Ox runs on virtual threads)
  - `backend`: **Tapir** on Netty (sync server), **Ox** for concurrency
  - `frontend`: **Scala.js** with **Laminar**, bundled by **Vite** in a
    cached Mill task: again only when the Scala.js code, the page's files, the
    npm packages or `vite.config.js` changed. Mill brings its own Node.js and
    npm (`node.mill`), unpacked in `~/.cache/mill/nodejs`: none has to be
    installed. The packages are those of `package-lock.json`, installed under
    `out/`; after a change to `package.json`,
    `./mill frontend.npm install --package-lock-only` updates it. The assets are
    also written gzipped, and served so to a browser that accepts it
  - `shared`: compiled for both; the Tapir endpoints and the types exchanged,
    with **jsoniter-scala** codecs, plus logic that must run in the browser
    (stroke matching, romaji → kana conversion)
- **SQLite** for the learner's data, through plain JDBC with small helpers
  (`Database` in the backend): one connection, one caller at a time. Its schema
  is moved on by **Flyway** migrations, in the backend's resources under
  `db/migration`, applied as the server starts. Flyway logs only its warnings;
  one line says the schema's version and the migrations applied.
- **Port**: the backend listens on `localhost:4323` (`HANAMARU_PORT`),
  away from the usual defaults so that other local applications can run beside
  it. Only `localhost`: nothing else on the network
  reaches the learner's data.
- **All the Japanese tooling stays on the JVM**: a morphological analyser
  with a Java implementation, **Sudachi** with its core dictionary ([`02`](02-reference-data.md)),
  XML reference data parsed in Scala, FSRS implemented in Scala. No Python
  service. Sudachi was chosen over Kuromoji, unchanged since 2016 with data
  from 2007: on beginner sentences, its words in their dictionary form were all
  found in JMdict, and its readings were right but for context (私 read
  わたくし, 明日 あす), which the layout corrects with JMdict's usual reading.
- Models run as **separate server processes** (llama-server, speech servers),
  launched and supervised by the backend and spoken to over HTTP
  ([`10`](10-llm-runtime.md), [`11`](11-speech.md)). No model runs on the GPU
  through a stock framework (PyTorch and the like): one long GPU launch can hang
  the desktop.
- **Fonts are bundled** with the page. A textbook-style (*kyōkasho-tai*) font
  is needed to show characters as they are handwritten. A Gothic or Mincho font
  can mislead on stroke shapes. **Klee One** (OFL) is bundled, with its
  Japanese subsets, from the `@fontsource/klee-one` npm package.
- **The logo** is a red *hanamaru* as a teacher draws it with a pen, in fine
  strokes (`frontend/public/assets/hanamaru.svg`), beside the page's name:
  a spiral of about two and a third turns, begun a little off the centre and
  slightly uneven, widening into a circle through the bases of six petals a
  little uneven in width and length; the circle stops past the last base and
  slides back onto the spiral, ending up and to the left. The page's icon
  (`favicon.svg`) is the same flower simplified for 16 pixels: a red disc and
  thick petals.
- **No CSS framework**: the page's own stylesheet (`frontend/app.css`). The
  screens are few, mostly a large writing canvas and cards.
- **Nothing personal in the repository**: no paths to the learner's home, no
  biography. Local paths (model files, binaries) come from a configuration file
  outside the repository.

## Name

The application is **Hanamaru** (花丸: the flower-shaped circle Japanese
teachers draw on good work). Scala package `hanamaru`, environment variables
prefixed `HANAMARU_`, data under `~/.local/share/hanamaru` (learner data),
`~/.cache/hanamaru` (what can be rebuilt: imported reference data, generated
audio, logs) and `~/.config/hanamaru` (the settings of this machine).

## Open

- Whether generated content (texts, exercises, audio) is kept and reused across
  repetitions of a lesson, and for how long.
- Whether the backend should listen beyond `localhost`, once a flat tablet
  joins.
