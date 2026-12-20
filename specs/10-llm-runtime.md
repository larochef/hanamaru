# 10 — LLM runtime and the AI tutor

**Status:** runtime built; roles: judging meanings, writing sentences and lesson texts, correcting exercises

## Intent

A local model provides everything interactive: generated texts and exercises,
correction of free answers, explanations, mnemonics, diagnosis of mistakes, and
later conversation. The backend runs it and keeps it within the rules of
[`00`](00-overview.md#principles).

## Decided

- **Engine: upstream llama.cpp `llama-server`, Vulkan build.** On a Strix Halo
  it works better than the Strix-specific fork. If ROCm is ever needed, use the
  **system ROCm** (10.1 or later). No separate ROCm tree is downloaded.
- **The backend launches and supervises `llama-server`** (`LlamaServer`, built)
  as a long-lived process, and speaks to its OpenAI-compatible API:
  - **the build is kept up to date** (`LlamaBuilds`): llama.cpp publishes a
    build a commit, several a day, each a GitHub release `bNNNNN` (marked a
    prerelease: the "latest" release is a version tag with no build). As the
    backend starts, the newest listed whose Vulkan archive for Linux on x64
    (`llama-bNNNNN-bin-ubuntu-vulkan-x64.tar.gz`, about 36 MB) is uploaded
    with its SHA-256 is fetched when it is newer than those here, checked by
    that SHA-256 (against a broken download only: it comes from the same
    place), unpacked by the system's `tar` (its libraries are linked by
    symbolic links) and moved into place whole, under
    `~/.cache/hanamaru/runtimes/llama-cpp/bNNNNN-vulkan`. A build may take a
    minute to come (ten when none is here yet); past that the one here
    serves, and the next start uses the new one. The two newest are kept: a
    new build that cannot serve the model when the previous one then does is
    blamed (`failed`), never used or fetched again; when neither serves, as
    with a GPU taken, neither is. A model needing a newer llama.cpp than the
    build here (Qwen4, whose tokenizer b12420 does not know) is served once
    one that knows it is published;
  - the `llama.server` setting of this machine, in
    `~/.config/hanamaru/hanamaru.properties` (`HANAMARU_CONFIG` moves it),
    outside the repository, pins a build of one's own instead, kept as it is;
    `model.repository`, `model.file`, `model.draft` and `model.context` set
    the model, whatever the graphics card;
  - **the model is chosen by the graphics card's memory** (`TutorModels`), as
    the build sees it (`GpuMemory`, from `--list-devices`): a card with a
    memory of its own before the processor's GPU. Its whole memory counts, not
    what is free, so that the choice is the same at each start. Without a GPU,
    or with less than 8 GB, nothing is fetched and the page says why; memory
    unknown, the best model is taken;
  - **the model is fetched too** (`ModelFiles`), and its MTP head, from
    Hugging Face into the Hugging Face cache of this machine (`HF_HUB_CACHE`,
    else `HF_HOME/hub`, else `~/.cache/huggingface/hub`), kept there as its
    own tools keep it: a file this large (up to 17 GB) is on the machine once, for
    every application, and one already there is not fetched. It is checked by
    the SHA-256 Hugging Face gives, taken up where it stopped when the
    connection is lost or Hanamaru closed, its progress shown on the page.
    Nothing is ever read from another application's own cache;
  - it is launched as the backend starts, on a free port of `127.0.0.1` only,
    with every layer on the GPU, one request at a time, a 16k context (8k for 8 GB cards), no
    thinking before answers (`--reasoning off`) and no web page; it is watched
    until `/health` answers, launched again if it stops, given up after three
    failures in a row, and stopped with the backend;
  - what it writes goes to `~/.cache/hanamaru/logs/llama-server.log`; the
    backend logs one line when it is ready;
  - the page shows whether the tutor is ready, loading (its build fetched
    first, when needed), or off, and how much of its model is downloaded.
  On the Strix Halo, the model loads in about 7 s (2 s once in the system's
  cache) and writes about 47 tokens a second; a short answer constrained by a
  JSON schema takes under 3 s.
- **A settings page** (built, `SettingsPage`, linked at the foot of every
  page) shows the tutor's model (its repository and file, its MTP head, its
  state) and the llama.cpp build serving it, kept up to date or pinned (and
  where). It looks, when asked, for the newest build published on GitHub,
  and fetches it: the tutor is launched again on it at once, without
  restarting Hanamaru. A pinned build is never replaced. GitHub answers 60
  requests an hour without an account: past that, the page says to try again
  later. **Later**: choosing the model, smaller ones for more modest GPUs
  included, and pinning a build, instead of editing the settings file.
- **Multi-token prediction** (built): the model's MTP head (`model.draft`, a
  file of the model's repository; by default Gemma's,
  `MTP/mtp-gemma-4-26B-A4B-it-Q8_0.gguf`) guesses the next token and the
  model checks it (`--spec-type draft-mtp`, one token guessed at a time:
  three were taken half as often, for no gain). Measured on the Strix Halo,
  Gemma writes 58 to 65 tokens a second instead of 46 to 48, 75% of the
  guesses taken; through the application, a question is answered in 2.1 s
  instead of 2.6 s, an exercise judged in 1.3 s instead of 1.5 s, the
  longest lesson text written in 8 s instead of 12 s. Without the head in
  the cache, the model serves without it.
- **Model: Gemma 4 26B A4B instruct**, from the Hugging Face repository
  `unsloth/gemma-4-26b-a4b-it-GGUF`, fetched as above:
  - `gemma-4-26B-A4B-it-UD-Q4_K_XL.gguf`: the model (about 17 GB);
  - `MTP/mtp-gemma-4-26B-A4B-it-Q8_0.gguf`: its multi-token prediction head,
    for faster generation (below).

  It is a mixture-of-experts model with few active parameters per token, so it
  is fast on a Strix Halo. The model stays swappable through the configuration.
- **Smaller graphics cards** are given what judges best among what fits whole
  in them (a model partly in the computer's memory is slower). Measured on
  2026-12-20 on the Strix Halo, through the application, on the same 41
  exercises to correct, 20 meanings and 38 questions:

  | Model | Card | On the card | Exercises | Median exercise, question |
  |---|---|---|---|---|
  | 26B `UD-Q4_K_XL` | 20 GB and more | about 17 GiB | 39/41 | 1.4 s, 2.3 s |
  | 26B `UD-IQ4_XS` | 16 GB | 14.3 GiB | 39/41 | 1.4 s, 2.4 s |
  | 12B `UD-IQ3_XXS` | 8 GB | 5.8 GiB | 37/41 | 2.6 s, 5.1 s |
  | 12B `UD-Q3_K_XL` | not kept | 7.3 GiB | 36/41 | 3.0 s, 5.3 s |
  | 12B `UD-Q4_K_XL` | not kept | over 8 GiB | 35/41 | 2.8 s, 4.8 s |
  | E4B `UD-Q4_K_XL` | not kept | under 6 GiB | 30/41 | 1.1 s, 7.9 s |

  The E4B would fit any card, but took 8 wrong sentences for right ones: worse than no tutor. The 12B explains less well than the 26B, at times
  in Japanese. Models made only to translate cannot be the tutor.
- **Structured output**: every request whose answer the backend reads uses a
  JSON schema (llama-server's grammar-constrained output), not free text to
  parse.
- **Asking the model** (`LlamaClient`): a system and a user message, the
  answer constrained by a JSON schema, temperature 0, read as a typed value; a
  30 s timeout; no answer when the tutor is not ready, and the caller does
  without it.
- **First role built: judging a meaning** typed for a word (`MeaningJudge`):
  given the word, its glosses numbered and the learner's answer, the tutor says
  whether it means the same as one of them, and which by number; the code
  checks the number, so the tutor only recognises right answers.
- **Second role built: writing a sentence** for a word with only the words
  the learner knows (`SentenceWriter`, [`07`](07-text-generation.md)), at
  temperature 0.7 so that a sentence refused is not written again the same.
- **Third role built: writing a lesson's reading text** (`TextWriter`,
  [`07`](07-text-generation.md)), told the grammar and words allowed and the
  particles forbidden, checked sentence by sentence by the code.
- **Fourth role built: correcting an exercise** (`ExerciseJudge`,
  [`06`](06-curriculum-and-lessons.md)), asked only when the code cannot tell:
  whether a particle or a sentence is right all the same, the learner's
  sentence corrected, and why, in French, Japanese in kana.
- **Fifth role built: answering the learner's questions**
  (`TutorQuestions`), in a chat a button away at the bottom right of every
  page (`TutorChat`), over the pop-ins, and on the questions page. Each screen
  tells the chat what the learner has before them as it changes
  (`TutorContext`): a lesson's exercise (what it asks, in words, with the
  answer expected), then the learner's answer and the verdict shown, the
  correction and explanation included; a word of a series, shown, asked one
  way (in its sentence, if any), then answered; a kanji read or written in its
  word. Without one, the page's lesson (a lesson's or a unit's page), else a
  question of the learner's own. The chat says what it is about above the
  questions, and starts a new conversation when the learner moves on to
  another sentence, word or lesson; while an exercise is being answered, the
  tutor is told not to give its answer away. The tutor is given that context
  and, from the server: the point's lesson, its examples and its unit (theme,
  words, kanji), the sentence's words as the analyser and the dictionary read
  them, the word's readings and senses, and every kanji in all of it with its
  meanings and readings from KANJIDIC (those the unit teaches marked), not as
  the tutor remembers them: without the kanji, asked how to say the sun, it
  answered たいよう and never linked it to the 日 of にほん before it. Told to be honest rather than agreeable: a
  learner doubting a right sentence is told it is right. Told to write
  Japanese in kana or in kanji, never in romaji: the server gives the kanji
  of its answer their reading, shown small above them (`Readings`, the
  analyser reading each run of Japanese as a sentence is laid out), rather
  than trusting the tutor's. A question is asked with Ctrl+Enter, Enter alone
  going to the next line. The words of the question, typed in romaji (made
  kana) or in Japanese, are given with what the dictionary says of them, and
  the words of the learner's programme one kana off them: asked the
  difference between yuugaku (a slip for yuugata) and ban, the tutor had
  made ゆうがく a rare, literary word for the evening; given 遊学 and 夕方, it
  asks « Voulais-tu dire ゆうがた ? » and answers about it. Told to answer in
  French always: given words in Japanese, it answered a whole question in
  Japanese. Every question is
  kept (`tutor_question`) before it is answered, with its context, its answer
  and the model that gave it, so that
  none is lost when the tutor is away; the questions page shows them all. On
  a first trial, three questions on words (はは and おかあさん, あと and
  うしろ, はやし and もり) were answered right in about 3 s, and three right
  sentences said to be wrong were held right.
- **The tutor's roles**, each a prompt of its own with what it may use (known
  words, current grammar point):
  - generate texts and exercises ([`07`](07-text-generation.md));
  - judge a free answer: verdict, corrected version, explanation in French;
  - answer questions on a text or a grammar point;
  - propose mnemonics;
  - **diagnose a mistake**: name the curriculum points involved, so a missing
    prerequisite can be reopened ([`03`](03-learner-model.md)). The tutor then
    goes back over it, with a short review inside the session.
- **What the tutor never decides**: stroke order, kanji readings, grades, the
  curriculum order, whether a word is in the dictionary.

## Open

- **NPU** (XDNA 2): a later optimisation, for example to run speech
  recognition continuously during conversation without loading the GPU. Linux
  tooling for it is still young.
- Context size, sampling settings per role, and how much of the learner model
  goes into a prompt.
- Whether the model takes audio input directly, which would bear on
  [`11`](11-speech.md).
- Caching generated content, and generating ahead of time (the next lesson's
  text prepared while the learner works).
- A larger remote model (an API's) for the questions, and for writing more
  varied exercises: what it would leave the machine, where its key is kept,
  and whether the kept questions show the local tutor falls short. A sentence
  the learner finds wrong is not replaced yet: the tutor only says so.
