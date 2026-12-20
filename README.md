# Hanamaru

A local application to learn Japanese at your own pace: kana, kanji written with
a stylus, vocabulary and grammar, with an AI tutor that runs on your computer.
The tutor writes sentences and texts with the words you know, corrects your
answers and answers your questions. Explanations are in French.

## What you need

- **Linux on x64**, with `curl` and `tar`.
- **A graphics card with 8 GB of memory or more**, and its Vulkan driver, for
  the tutor. A computer whose memory is shared with its GPU works too.
- **Disk space**: 10 to 20 GB, mostly the tutor's model.
- A stylus or a touchscreen to write kanji is best.

Java, Node.js, the dictionaries, llama.cpp and the tutor's model are downloaded
by the build and the application.

The tutor's model is chosen by the memory of the graphics card:

| Graphics card | Model | Download |
|---|---|---|
| 20 GB and more | Gemma 4 26B, `UD-Q4_K_XL` | 17.5 GB |
| 16 GB | Gemma 4 26B, `UD-IQ4_XS` | 14 GB |
| 8 GB | Gemma 4 12B, `UD-IQ3_XXS` | 5 GB |

The 12B is wrong a little more often, and explains less well. Without a card
large enough, the application runs without its tutor: kana, kanji, vocabulary
and the written lessons still work, but free answers are not corrected and no
text is generated.

## Starting it

```sh
./mill backend.run
```

Then open <http://localhost:4323>. The first start takes a while: the page shows
how much of the model is downloaded, and a download interrupted goes on at the
next start. Everything but the tutor can be used meanwhile.

## Where things are

| What | Where |
|---|---|
| Your progress | `~/.local/share/hanamaru` (**back it up**) |
| Dictionaries, llama.cpp, logs | `~/.cache/hanamaru` |
| The tutor's model | the Hugging Face cache, `~/.cache/huggingface/hub` |
| Settings | `~/.config/hanamaru/hanamaru.properties` |

The settings file is optional. All its keys are too:

```properties
# another model, as a GGUF file of a Hugging Face repository
model.repository = unsloth/gemma-4-26b-a4b-it-GGUF
model.file = gemma-4-26B-A4B-it-UD-IQ4_XS.gguf
# the tokens of context it is given
model.context = 8192
# a llama-server of your own, instead of the one kept up to date
llama.server = /path/to/llama-server
```

`HANAMARU_PORT` changes the port.

## When the tutor does not start

The settings page says why, and `~/.cache/hanamaru/logs/llama-server.log` has
the details. The usual reasons are a missing Vulkan driver, or a graphics card
whose memory is taken by something else, such as a game.

## Working on it

The design is in [`specs/`](specs/README.md), the conventions in `.llm/`. Run the
tests with `./mill __.test`.

## License

Hanamaru is under the [Apache License 2.0](LICENSE). What it downloads is not
part of it and keeps its own license:

- KanjiVG: CC BY-SA 3.0
- JMdict and KANJIDIC2 (EDRDG): CC BY-SA 4.0
- the JLPT word lists of Jonathan Waller: CC BY, tied to JMdict by
  yomitan-jlpt-vocab: CC BY-SA 4.0
- the Klee One font: SIL Open Font License 1.1
- Sudachi's dictionary, llama.cpp and the tutor's model: under their authors'
  terms
