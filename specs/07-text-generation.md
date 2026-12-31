# 07 — Generated texts and progressive kanji

**Status:** sentences for words, and reading texts for lessons, built; their kanji shown as the learner reads them

## Intent

Reading texts that use only what the learner knows (plus what the lesson
introduces). They start almost entirely in hiragana and gain kanji as kanji are
learned, without anyone writing them by hand.

## Decided

- **Built first, for vocabulary** ([`08`](08-vocabulary-practice.md)): one
  sentence for one word (`SentenceWriter`). The tutor is given the word, in its
  dictionary form, and the words the learner has met; it writes one short
  polite sentence and its French translation (a very short sentence rather
  than an odd one). The analyser splits it, and the code checks every word
  (`SentenceCheck`): the word asked, a word met, or grammar (particles,
  auxiliaries, punctuation, affixes, numbers, and words that hold sentences
  together: する, いる, ある, なる, これ, この, ここ…). Refused, the tutor is
  asked again with the words it may not use, three times at most; otherwise no
  sentence. Checked, it is laid out for a learner who reads kana only: each word
  in kana, words spaced as in books for beginners, a word used as it stands in
  the dictionary read as JMdict reads it first. With 40 words met, 9 sentences
  in 10 were written and checked, in 1 to 3 s each.
- **Reading texts for lessons** (built, `TextWriter`): the tutor is given the
  lesson's point, the points up to it (pattern and title), the particles not
  learned yet, never to be used (those of the points to come, and が, と, て,
  ね…), and the words known: those of the lessons' examples and their words
  up to this one, and the words the learner has met. It writes 3 to 5 short
  sentences with their translation. The code checks each sentence
  (`SentenceGrammar`): a point after the lesson's, named by what is written
  (へ, not the point's id); a particle or auxiliary no point learned covers;
  a word neither known nor grammar (names of people and of cities, and
  numbers, allowed, those of countries being words to learn: 東京, not ドイツ; a
  word a learned point names, as the potential verbs; a piece of a word the
  analyser splits, known whole with its neighbour: 茶 of お茶, ずつ of
  少しずつ); and the lesson's point must be in two sentences. The tutor is told
  the lesson's own words to use, and the particles and forms not learned yet
  (ため, ように, のに, けど…), never to be used. Refused, the tutor is asked
  again with the problems, three times at most. On the 66 points, 62 had a
  text at the first request (about 5 s; up to 13 s with retries); the others
  usually at the next; ます never does, and has none.
- **Sentences for a lesson's exercises** (built, `TextWriter.forExercises`):
  a series of the same four examples, with a text that always told the same
  scene, was the same series again and again. The tutor writes nine separate
  sentences, each in another situation, each showing the lesson's point,
  given the same grammar and words as a reading text, with six of the
  learner's words drawn at random to use this time, and the sentences written
  for the lesson lately (twenty-seven, kept while the application runs), not to
  be written again. When the point is a verb's form (its examples show it on
  a verb), the tutor is also given the verbs to use, one per sentence: every
  verb the learner knows has its turn, those not in the sentences written
  lately first, so that 行く is not left for します. A point may say what its sentences are to vary
  (`practice` in `grammar.json`: for 〜くて, い and な adjectives mixed, two or
  three in a sentence). Each sentence is checked alone: one the code refuses
  (`SentenceGrammar`, the point not in it, written lately) is left out, the
  others read again by the tutor for their sense and their French, sentence by
  sentence (`ドアの中に姉がいます` left out, not the series). Three kept at
  least, or asked again with the problems, three times at most.
- **Free sentences** (built, `TextWriter.onTarget`), for free
  practice ([`09`](09-sessions.md)): the code gives each exercise its
  target, points, words and kanji, rather than a list to choose from (where
  the tutor keeps to the same few); always one sentence (short texts of two
  or three, every third exercise, came out unrelated and too long). The
  tutor is asked for sentences that make sense in everyday life, a word that does not fit
  left out rather than forced in, each of six words at least: besides who
  and what, a time, a place, a person or a kind; every word in its usual
  kanji, never in kana for the learner's sake (the page shows each word as
  the learner knows its kanji, and a word in kana is split badly by the
  analyser: ほんや as ほん and や); its French saying exactly what the
  Japanese says. What it writes is checked
  by the code against its target: every point shown, at least half its
  words used (those drawn for its kanji aside, which the kanji demand
  already: counted with the others, they made a third of the refusals), a
  word written with one of the kanji it was drawn among (a chosen kanji,
  any of them; a sentence to read, once ten are learned, three different
  ones), a single sentence (the tutor sometimes wrote
  two in it), no sentence of six words or fewer, none
  written before (spaces and punctuation aside) nor close to one: three
  quarters of its words said in one of the same exercise (the tutor wrote
  お父さんは…行きます。お母さんも…行きます。), or, the target's words
  left out, which come back by design, in one written before; split at
  each 。, the tutor writing two where one is asked; and, sentence by
  sentence, nothing not learned yet
  (`SentenceGrammar`); then read again by the tutor for its sense, which
  the code cannot tell (it refused 大学生はレストランで友達を食べます), and
  for its French, which must translate it (a 図書館 given as « librairie »
  had the judging tutor correct a right answer towards ほんや).
  Refused, it is asked again, the problems named, three times at most.
  Asked one exercise at a time, two ahead of the one answered, with the
  twelve latest sentences already written, from one practice to the next,
  and the words three of them said, not to be used, save those of the
  target and those written with its kanji (the tutor otherwise came back to
  田中さん, 明日, 図書館 in every sentence, sentences shown or not); the
  word written with a kanji named apart from the others, to be used
  whatever the others left out (mixed with them, it was left out: 20
  refusals in 15 exercises). What is the same from one request to the next first, so that the
  tutor reads it once. Without the sense check
  and the length, a third of the sentences were odd (父は車をたべます) or
  bare (ともだちも行きます). With them, on unit 15, 12 exercises on 4
  points, 5 words and 4 kanji chosen: the first in 3.7 s, the others ready
  before an answer of 8 s, about two refusals per exercise (大きな, a word
  not met, the tutor's favourite), a few odd ones left
  (わたしのかぞくも大学生です); nothing chosen, more varied still. Early
  in the curriculum, sentences are short and sometimes odd. With the
  closeness checks, the words worn and a failure counted as held, the same
  choice, 18 exercises: none failed (four of 15 before a failure counted),
  one wait of 4 s, no sentence repeated, about three refusals per exercise
  (大きな a quarter of them, too close a fifth).
- **What the code refuses is kept** (`refused_sentence`, `Refusals`): a
  word's sentence, a lesson's text, a free sentence, with what it was written
  for and on, the problems named and the model, to be gone over for
  instructions that would avoid them. A first look found the free practice
  asking for verbs before ます was learned: verbs and adjectives are drawn
  only once the point that says them is (ます, the い adjectives). On 30 free
  sentences then, 5 were refused, rightly: a point left out, これ or いちばん
  not learned yet (a word a later point names is still drawn as a word met).
- **Kanji as they are learned** (built): each word laid out keeps how it is
  written beside its kana (`SentencePart.written`), and as a sentence is
  served (`KanjiSight`, not as it is laid out and cached: the learner's kanji
  change between two requests) the server says how to show it: in kanji when
  its kanji are all read (their reading past its first steps), in kanji with
  its reading above (furigana, over the kanji alone: い over 行, not いき
  over 行き) when they are all met, being learned, in kana
  otherwise. Only the units' kanji (the first two grades) are taught, so a
  word with any other kanji stays in kana. Applied to the lessons' examples,
  reading texts, exercises and the series' sentences. The kana stay what exercises are judged on.
- **Pipeline**:
  1. The backend asks the model for a text built on a grammar point and a set
     of words, with constraints: length, level, the vocabulary allowed, the
     words that should appear.
  2. The text is analysed by the morphological analyser into words with their
     readings and dictionary forms.
  3. It is validated against the learner model: unknown words, grammar beyond
     the curriculum's current point, unknown kanji. Too many problems → it is
     regenerated with the problems named. Minor ones are fixed (an unknown word
     glossed).
  4. It is rendered word by word:
     - all the word's kanji known → written in kanji;
     - kanji seen but not yet stable → kanji with furigana;
     - kanji unknown → written in kana.
- **Hidden reviews**: the generator is asked to reuse words whose reviews are
  due, so reading also reviews them.
- **Tap a word** for its reading, meaning (from JMdict, not the model), and the
  kanji it contains.
- **Model output is structured** (JSON matching a schema), so the backend can
  read it without guessing.

## Open

- Variety: with few points and words, texts repeat the same person and
  sentences (たなかさんは…); hidden reviews of due words are not asked yet.
- Naturalness: the model's Japanese can be wrong in ways validation does not
  catch. Options: a second pass where the model reviews its own text; a button
  for the learner to flag a sentence (a question to the tutor on an
  exercise's sentence is kept with it, [`10`](10-llm-runtime.md): a first
  way to find them); keeping texts that read well.
- Words whose reading depends on context (and *jukujikun*, where the reading
  belongs to the whole word, not to each kanji): how furigana are placed on them.
- How a hidden review is graded: read without help, or looked up.
- Text types beyond prose: dialogues, short notices, messages.
- Free practice: the few odd sentences the sense check lets through; the
  same words coming back when few are chosen (大きい車, by design); 大きな,
  a word apart for the analyser, refused as not met though 大きい is.
