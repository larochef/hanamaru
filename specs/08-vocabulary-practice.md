# 08 — Vocabulary practice

**Status:** rapid series built, with typed production and meaning recall, fed by the curriculum's units

## Intent

Vocabulary is what the learner finds hardest to retain, so it gets the most
varied practice, and whole sessions can be devoted to it ([`09`](09-sessions.md)).

## Decided

- **Both directions**: recognition (Japanese → French) and, above all,
  production (French → Japanese, typed). Production is graded on the typed
  answer, accepting any form JMdict gives (kanji or kana).
- **Rapid series**: the words of a set in **random order, one after the
  other**, each to be translated, mixing both directions. This format was asked
  for explicitly.
- **Words in fresh sentences**: at each review, the word can appear in a new
  sentence generated with known words only ([`07`](07-text-generation.md)). The
  learner learns the word, not one sentence.
- **Hidden reviews in reading texts** ([`07`](07-text-generation.md)).
- **Mnemonics on demand**: the tutor proposes one when a word will not stick.
- **Thematic sets** tied to the lessons.
- **Audio** with each word once speech synthesis exists ([`11`](11-speech.md)).
- **Typing Japanese**: a romaji → kana converter built into the answer field,
  so the system's input method is not needed.

## Chosen first

- **Typed production**, **rapid series** and **meaning recall** (formats 1 to
  3 below), built first; the others later.
- Words are learned in **frequency order**, mixed, not by theme: no
  interference between related words, and the most useful first. Scenes come
  with the grammar lessons.

## Built

- **Typing Japanese**: an answer field turns romaji into hiragana as it is
  typed (`Romaji`, in `shared`), as input methods do: Hepburn and its usual
  variants, a doubled consonant (or `tch`) for っ, `nn` or `n'` for ん, `x` or
  `l` before a small kana, `-` for ー. Only the romaji at the field's end is
  converted, so a kana is made once its letters are all there (`konnichiha`
  gives こんにちは). The field wraps and grows with its text (a sentence
  translated takes more than a line); Enter answers.
- **A word has two cards**: *production* (its meaning given, the word typed)
  and *meaning* (the word given, its meaning typed), each reviewed by FSRS.
- **Production is graded by code**: right when the answer is any reading or
  written form of the word, hiragana and katakana alike; *nearly* (graded
  *hard*) when only a long vowel, a small っ, ー, ず/づ or じ/ぢ tell it
  apart, or kana details alone (tenten or maru, a small or large kana);
  *another word* when it is a word sharing a meaning with the one asked
  (よる for ばん, both « nuit, soir »), otherwise missed. いい and よい (or
  良い) are one word said two ways, two entries in JMdict (`SameWords`, the
  same list as the lessons' exercises): each right where the other is asked,
  nothing marked, said once. With the stylus the boxes are those of the word
  asked: those where the other way differs, recognised as its kana, are
  judged again against them, strokes and all. Another word is not
  graded the first time: it is said to mean it too, and the tutor writes a
  sentence where only the word asked fits, with words the learner knows and
  a French translation telling them apart (`SentenceWriter`, given the other
  word); the word is asked again in it, the stylus as the keyboard. Given
  again (`VocabularyAnswer.apartFrom`), it is graded *hard*. The prompt shows
  the first French sense (up to three glosses) and, small, the first English
  one, which makes up for JMdict's French senses in a doubtful order; and,
  for words JMdict gives nearly the same meanings, a clue written by hand
  (`vocabulary/clues.json`, `SeriesWord.clue`): the こ/そ/あ/ど series by
  where things are (これ « la chose près de moi », それ « près de toi », あれ
  « loin de nous deux »), 夕方, 晩 and 夜, そして and それから.
- **Production with the stylus** (stylus or keyboard chosen beside the
  answer, the stylus first): the word written from memory with the kanji the learner writes
  (`KanjiHand`: those whose writing card they have, met in a focus or since),
  the others in kana (会しゃいん while 社 is not learned yet), as the server
  sends it (`SeriesWord.inKanji`): all its kanji written, the word as it is
  written, however it reads. Otherwise each kanji's kana are found by laying its
  readings along the word's (`KanjiReadings.laidOut`), voiced or half voiced
  at their start (散歩, さんぽ); a kanji read otherwise (日 of 日本, 父 of
  お父さん) takes what the others leave it, when only one way is left; a word
  read as a whole (今日, 大人) is asked in kanji once all its kanji are
  written, in kana till then (of the units' 741 words written with kanji, 34
  could not be laid out and were asked in kana only, 日本語 among them; 11 are
  now read as a whole); or, as the learner chooses あ or ア, in
  kana, as its first reading: the script is theirs to know, the word written
  in the other wrong. One character after the other in one box, a kana taken once
  the pen rests, a kanji once the pen rests with all its strokes drawn; the learner says
  when the word is written; corrected at the end as writing from memory is
  ([`05`](05-writing.md)): right when every character is right and the word
  is one of the ways it is written (each kanji as itself or in kana), nearly
  (graded *hard*) when only strokes' order or direction are wrong, otherwise
  missed. Answered in kana, right, the word as the learner writes it is
  recalled under the verdict (`VocabularyVerdict.inKanji`), to encourage the
  kanji without requiring them. A kanji written in a word is a review of its
  writing as a kana is: wrong, always kept; right, only when due. Typed, the
  same ways are right (kanji from an input method).
- **Written in kanji, once its kanji are** (built, `Direction.InKanji`): a
  stable word, usually written with kanji, whose kanji the units teach (one at
  least) are all written past their first steps, is asked to be written in
  kanji, its meaning and reading given, by hand only: those kanji as
  themselves, the others in kana (会社いん: 員 is not taught). A card of its
  own ([`03`](03-learner-model.md)): typed in kana, the word is right for
  its production, wrong for its kanji. Drawn, a kanji not recalled may be
  written in its kana instead (かな beside the box, on the kanji to write next:
  図書かん; a word read as a whole, 今日, all in kana): the word right, its strokes
  not wrong, it is nearly (`Verdict.KanjiInKana`), those kanji shown facing
  their kana, graded *again* for the kanji card, and asked again further on in
  the series, as a word missed is. The pieces each kanji may be swapped by
  come from the server (`SeriesWord.pieces`). My lesson's series and a free one ask
  those due, then five new a day at most (a kanji learned may open many words
  at once), five a series at most, after the words asked both ways; the new
  ones are named at the start of the series.
- **In a sentence, once stable**: a word whose production has passed its
  first steps is asked for itself in a sentence written by the tutor and
  checked by the code ([`07`](07-text-generation.md)), the word blanked, its
  meaning given, typed or written in its dictionary form and graded as any
  production. The series asks for the sentences when it starts, one after the
  other; a word whose sentence is not ready, or could not be written, is asked
  without one. Once answered, the sentence is shown whole, with its
  translation.
- **The script said**: typed production says whether the word is written in
  hiragana or katakana, and the kana field starts in that script (あ / ア
  under it).
- **Meaning recall** is graded by code first: right when the answer is one of
  the word's glosses, French or English, whatever the accents, case, leading
  article, "to", "to be" or words in brackets. Otherwise the **tutor** is asked
  whether the answer means the same as one of the numbered glosses; it answers
  with a number the code checks, so it can only recognise a right answer, never
  condemn one. Failing both, the **learner says** whether it meant the same
  (self-grading, the fallback for what cannot be checked). An empty answer
  ("I don't know") is missed at once.
- **After every answer the whole word is shown**: its reading, its written
  form, its meanings, and what the tutor recognised.
- **Rapid series** (the vocabulary page's button): up to 10 words, those due
  first (the most overdue first), then new ones, at most 5 and fewer when many
  are due: the words of the units left never met (added to them after the
  learner moved on), then those of the **unit under way**
  ([`06`](06-curriculum-and-lessons.md)), then, once they are all met, those
  of them not stable yet; an acquired unit gone on with, its words not met
  first, then the others in turn. Once most of a
  unit's words are stable, no new word comes until its lesson is practised;
  the vocabulary and series pages say where the unit stands and what opens
  the next one. Past the last unit, the core list in the order it is learned;
  the first unit's words wait until its hiragana are met. The server plans the
  series (`SeriesTask`), the page follows it: the new words are shown first;
  every word is asked for itself, then for its meaning, in a shuffled order;
  the new ones are asked for themselves once more at the end. A word missed
  comes back 4 questions later, twice at most, as each verdict says. A new word the learner says they already
  know is not shown, nor asked a second time; answered right, it is graded
  *easy* and *to confirm*, as in the placement test.
- **Those I know** (built, `KnownSection`, at the head of the vocabulary
  page, and of the kanji page for kanji): every word met, by unit, in the
  unit's order (a word in several, in the first; those met in no unit last,
  the first met first), each acquired (its production past its first steps)
  or still learning, shown dotted; the acquired alone on demand. The unit
  under way is open, the others folded; a unit to come whose words were met
  ahead (a free series, the placement) is said to come. A unit's are gone
  over in one touch; any of them, chosen with a touch each across units,
  together, the choice kept in sight. A series on words chosen
  (`SeriesOf.Chosen`) takes the 10 reviewed longest ago, none new, as a
  series of the unit's page does otherwise; each answer is a review, as
  anywhere; "Another series" takes the next ones, those just reviewed going
  last. Kanji alike (`CharactersOf.Chosen`): five at a time, each read and,
  once read enough, written. The kanji are listed with each unit's not met
  yet (of the units so far, and of a unit to come with some met), dashed
  beside the dotted ones being learned, neither gone over nor chosen. A kanji met is marked as far as its cards are
  (`KanjiStage`, `KanjiMark`), there and in the school years' grid: a dashed
  ring while both are in their first steps, half filled once its reading
  (left, blue) or its writing (right, brown) is past them, filled green once
  both are; the marks explained above the grid.

## Research (done)

What the evidence says about adult second-language vocabulary, checked at the
level of abstracts and reviews, the strength of each finding given:

- **Retrieval beats restudy** (strong: Rowland 2014, g = 0.50, 0.69 past a
  day). **Feedback after a miss is essential**: showing the correct form after
  an error multiplied retention in Pashler et al. 2005, a bare "wrong" did
  nothing. Every miss shows the full right answer.
- **Spacing** (strong: Kim & Webb 2022), but expanding or equal intervals
  hardly differ; FSRS covers it. Within a session, a new word's first
  retrievals are spread out, not in a row.
- **Several retrievals the first day**: five to seven within a session beat one
  or three, immediately and later (Nakata 2017).
- **Practice transfers to the direction practised** (Steinel et al. 2007;
  Webb 2009); the harder direction, French → Japanese, forgets less (Schneider,
  Healy & Bourne 2002); form recall is the hardest skill (Laufer & Goldstein
  2004). Production weighted most is right; meaning recall is still needed
  for reading.
- **Words related in meaning interfere** when learned together (Tinkham 1993;
  Nakata & Suzuki 2019); sets around one scene do better than categories.
- **Generating** an answer beats reading it (Bertsch et al. 2007, d = 0.40).
- **Mnemonics** (the keyword method) help at once but their edge fades within
  days unless retrieval follows (Wang & Thomas 1995): a rescue for words that
  keep failing, not a default.
- **Context**: early on, a word in a list or one short sentence does as well
  as or better than in a text, which can hide it (Laufer & Shmueli 1997);
  writing a sentence with a new word hurts learning its form (Barcroft 2004).
  Varied contexts help once the word is known.
- **Handwriting** helps learning characters (Wiley & Rapp 2021), not word
  meanings: the stylus is for kana and kanji forms.
- **Saying a word, or mouthing it**, helps memory (MacLeod et al. 2010), which
  fits quiet evenings. Pitch accent is rarely retained by learners; reading in
  kanji goes through sound, so reading is a card of its own.

## Formats proposed

Ranked by expected benefit; the learner chooses which are built first:

1. **Typed production** (French → Japanese): the French meaning, with a hint
   when it is ambiguous; the word typed in kana through the romaji converter;
   any JMdict form accepted, the intended one shown after.
2. **Rapid series**: a set of 8 to 12 words in random order, both directions
   mixed; a missed word comes back 3 to 5 items later, until each new word has
   been retrieved several times.
3. **Meaning recall** (Japanese → French): the word shown, its meaning typed;
   checked against the glosses, the tutor judging near matches only, its
   verdict checked by code.
4. **Kanji form written with the stylus**, for words whose kanji are learned:
   the existing stroke matcher. Built within production (the kanji the
   learner writes encouraged), then as a card of its own once they are all
   written (above).
5. **Cloze in a generated sentence** (made of known words, validated): the
   word blanked, its meaning given, typed; only once the word is stable.
6. **Reading in a sentence**: a fresh sentence, the word underlined, its
   reading typed.
7. **Dictation**, once speech synthesis exists: heard, typed.
8. **Rescue of words that keep failing**: after three misses, the tutor
   proposes a mnemonic, then retrieval at once.

Not worth much investment: mnemonics by default, kana words written with the
stylus, writing whole sentences early, sets by category, multiple choice as the
main review, pitch drills.

## Open

- The formats the research suggests, and which ones to build first.
- Whether rapid series are timed, and whether speed counts in the grade: no
  evidence either way; the time can be kept, and a right but slow answer
  graded *hard*.
- Near misses in typed answers (a wrong long vowel, a missing small つ, ず for
  づ): graded *hard* or as misses; the right form shown either way.
- Words with several right answers (synonyms, homophones in kana): any JMdict
  word accepted, the intended one named (one word said two ways, いい and
  よい, is decided above).
- French glosses: present for 98% of the JLPT N5 to N2 words, but their senses
  are sometimes not in the English order (足: "allure (de la marche)" before
  "pied"), with repeats, and some entries overlap (いい and 良い). Which gloss a
  production prompt shows, and whether the tutor reorders or translates them,
  checked and kept.
- Whether sets by theme or at random retain better, measured on this learner.
- Listening formats (audio → meaning, audio → written word).
