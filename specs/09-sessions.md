# 09 — Sessions

**Status:** Express built for kana, with a free review; My lesson built (grammar, vocabulary and kanji by unit)

## Intent

The available time and conditions change from day to day. Each session is
planned from what the learner declares at its start, so a short quiet evening
and a free afternoon are both useful.

## Decided

- **Today** (built, the home page, `/`): what to do now, as the learner
  stands, so that nothing has to be looked for in the menus. The server
  decides it all (`Today`, one request); the page shows it as it is.
  - **The kana**, besides My lesson, which teaches and reviews them: the
    placement test while no kana is met, and to resume it until it is over
    (My lesson teaches them from nothing otherwise); an Express session when more kana are due than My lesson
    takes (ten).
  - **My lesson**: the unit under way, where it stands (its words, its
    lesson, its symbols, and what it waits for), what today's session holds
    (grammar reviews, a series, the lesson, kana and kanji), and, until the
    unit is acquired, the way to declare it known already
    ([`06`](06-curriculum-and-lessons.md)).
    From it, **the unit's page** (`/unit/<point>`, any unit so far): its
    lesson read again with its exercises; its words, each new, being learned
    or acquired, and a series on them alone (due first, a few new, then the
    others in turn); its symbols: for the first two units the chart of their
    kana and an Express session, else its kanji, each where it stands (not
    met, being read, read, read and written) with the words the learner has
    met written with it, of every unit (more as the vocabulary grows),
    written freely, and a series
    on those met (each read, and written once read, kept as reviews). Each
    practice opens in the page; the kanji chart, by school grade, is not the
    units' order.
  - Then, smaller, what can be practised or looked up freely: a series of
    words, **free practice** (below), the grammar's lessons, the vocabulary,
    the kanji, the kana chart.
- **Free practice** (built, `/practice`): apart from the lessons, the
  learner chooses how sentences are asked, in turn: translated from French,
  their meaning given in French, or read (the words whose kanji are met in
  kanji, without their reading, the reading typed or written in kana and
  judged by the code, either kana, は read わ forgiven and said; offered
  once a kanji met is written in a word met). If they wish, they also choose
  grammar points, words and kanji among those the server lists
  (`FreePractices.choices`: the points learned, the words met a sentence can
  say, verbs and adjectives once the point that says them is learned, the
  kanji met written in them, by unit, chosen as in "Those I know",
  `ChoosableGroup`); nothing chosen of a kind, all of it, evenly. The tutor
  then writes, as long as the learner goes on, one sentence, a little richer
  than the lessons' (short texts of two or three came out as unrelated
  sentences, too long) ([`07`](07-text-generation.md)). The code draws what each is on
  (`FreePractice.target`): one point, two words, of
  those chosen, else one that says what is done or how and another, and a
  kanji in a word met written with it, when kanji are chosen or the
  sentence is to be read; a sentence to read, once ten kanji are learned
  (or chosen), shows three different ones at least, each drawn in a word. Those held least so far come first, one the tutor
  could not write on counted as held (else, among few chosen, the same
  target failed again and again); once written, everything the sentences hold
  counts, asked or not (`FreePractice.held`), so that what no sentence has
  held yet comes next, then each in turn. Every learned point in a sentence
  is marked, so a slip is forgiven only in its nouns. Each exercise is
  written while the learner answers those before, two ahead, told the latest
  sentences so as not to repeat them; a target the tutor writes nothing for
  counts as failed and another is drawn, four at most. Only the latest
  practice is written. The learner stops when they wish ("M'arrêter là",
  beside Continue), shown how many were right; recorded as nothing: it
  changes no review. Nothing remembers what earlier practices were on, nor
  the choices.

  The menu: Today and My lesson, where the learner goes on; then, quieter,
  "Look up": the kana (until they are settled: 90% known, their memory
  holding three weeks; the server says), vocabulary, grammar, kanji. The page
  shown is marked. The credits have a page of their own, linked from the foot
  of every page.

- **Free review** (built, the chart's "Review" button): kana after kana, each
  shown, written guided, then from memory, as long as the learner wishes; the
  learner moves to the next one when ready. The next kana is picked among those
  already met: first those due, those being learned first; then those the
  placement test found probably known, to confirm them, at random; then,
  nothing left to review, any kana met, at random, those not reviewed in the
  last day first, as Express does: taking those being learned, the soonest
  due first, went round the ten or so that a slip had kept learning (ち written
  nine times, り once). Never the same twice in a row. Writing from
  memory there is a review like anywhere else. Kana never met are not offered:
  new content belongs to the planned sessions below.

- **At the start of a session** the learner gives:
  - the **time available** (for example 10, 20, 45, 60+ minutes);
  - the **context**:
    - *can speak aloud*: off on quiet evenings;
    - *sound available*: headphones are usually fine, even on quiet evenings;
    - *stylus available*.
  - optionally a **focus**: vocabulary, lesson, writing, free choice.
- **Formats**:

  | Format | Time | Content |
  |---|---|---|
  | Express | 10–15 min | Due reviews, then a few new words. Nothing spoken |
  | Vocabulary | 20–30 min | New words and deeper vocabulary practice ([`08`](08-vocabulary-practice.md)) |
  | Lesson | 45–60 min | Grammar, text, exercises, writing, reading aloud if allowed |
  | Conversation | later | Spoken dialogue with the tutor ([`11`](11-speech.md)) |

- **The planner**:
  - excludes exercises the context rules out;
  - puts due reviews first, capped so that a busy day does not build a backlog
    the next session cannot clear;
  - fills the rest with new content according to the format.
- A session can be **stopped at any time**: every answer is saved as it is
  given.
- **Express, as built for kana** (the chart's "Express session" button):
  - the learner picks 10, 15 or 20 minutes, **the kana to work on (hiragana,
    katakana, or both)**, and says whether the stylus is at hand (speaking and
    sound do not matter to kana yet, so they are not asked); a session on one
    script asks only its kana, due or new, and keeps its choice
    (`study_session.kana_script`);
  - the server plans each exercise as the previous one is answered
    (`SessionPlanner`), from the cards as they stand: the cards due, those being
    learned or relearned first (a card missed comes back a few minutes later,
    within the session), then the most overdue; then the first reading of kana
    met but never read; then **new kana**, in the chart's order, one per three
    minutes of the session, and **only once nothing is due**; then, rather
    than ending early, **any card of the session's kana, at random**, those
    it has not asked yet first (taking the soonest due went round the few
    kana being learned, whose next steps are minutes away);
  - exercises: a kana **read** (typed in romaji), a kana **written** from memory
    from its reading, and a **new kana**: shown stroke by stroke, written over
    its model, then from memory (its writing's first review), or, without the
    stylus, shown then read (its reading's first review);
  - each answer's result shown as in every series, the next exercise once
    the learner goes on (a series as every other, `ExerciseSeries`, open,
    the server giving the next exercise with each answer);
  - the same card never twice in a row when there is another; the session ends
    when its time is up, the exercise under way finished, or when the learner
    leaves it, and shows what it did, as every series: how many right, nearly
    and missed, the kana missed with what was answered, then the kana read
    and written, and the new ones;
  - each session is kept (`study_session`) with the exercise it asks, so that
    an answer to another one is refused, and each review keeps its session, so
    that the time exercises take can be measured later.

- **My lesson** (built, first in the menu): the one place to go on with the
  curriculum, one unit ([`06`](06-curriculum-and-lessons.md)) after the other,
  grammar and vocabulary together. Kana stay apart for now, in their Express
  sessions. Its page shows the unit under way at a glance: where it stands
  (its words, its lesson, its symbols, each criterion marked met as the
  server judges it) and what it waits for; its grammar,
  the start of its lesson, read again whole or practised; its symbols, the
  kana chart or its kanji, each where it stands, written freely; its words,
  two columns of them, each with a short meaning (the first glosses of its
  first sense that fit a short line, their asides in parentheses left out),
  its senses unfolded on demand, the server deciding both. Each section has
  its own practice (a series on the unit's words or kanji, its exercises), and
  a Review button the session: each opens in a pop-in over the whole page,
  the frame of every exercise, left by its Leave alone (a stroke slipping
  off a pad must not close it), the unit asked again once it is. The units before are a click away: the one before by an arrow, any of
  them in a menu on the unit's name, on one line however many there are. A session is planned
  from where the learner stands, each time it opens:
  1. the grammar points due for review, two at most, in the curriculum's
     order, each practised in its exercises (or skipped);
  2. a **vocabulary series** ([`08`](08-vocabulary-practice.md)): the words
     due, then the new words of the unit under way, or those of its words not
     stable yet, in the room the words due leave; then the known words to be
     written in kanji, due or new (the new ones named above the series, "Mots
     à écrire en kanji"); none when there is nothing to practise;
  3. the **lesson of the unit under way**, when its point was never practised
     nor placed: its explanation, examples, reading text and exercises, after
     its first words, so that its text can use them. Its exercises done are its
     first review; missed, it comes back as a review the next time. Past the
     last unit, the first point never practised;
  4. the **kana and kanji**, the units' symbols
     ([`06`](06-curriculum-and-lessons.md)): first the kana due, read or
     written, the most overdue first, ten at most, never before they are due
     (what is left waits, or goes to an Express session); while the first two
     units are under way, their new kana, two a session in the chart's order,
     each learned in a **focus** (below); a kana met but never read is read, and one never written (the
     placement test reads more than it writes) is written as a new one is. A katakana due for its
     reading is read in a loanword written with it (テ in テレビ), one the
     learner has met if any, else one of the core vocabulary's most basic, its
     reading typed in romaji, left as typed (shown in katakana, or written
     with the stylus, the word would only be copied; long vowels lengthened or
     not), and its meaning shown after: katakana live in words, which lessons in hiragana seldom give.
     ヌ, ヲ, ヂ and ヅ, in no such word, are read alone. Then the kanji, each in a word of
     the units the learner knows: those due, read or written, the most overdue
     first (six at most); then the writing of those read well enough (their
     reading past its first steps, or read four times: a kanji written is
     recognised more easily; two at most), over the model first, then
     from memory (kanji read before focuses were); then new ones (two at
     most, and none while four kanji are in their first steps, read or
     written: new ones wait for those to settle), only once a word written with them is stable, or met two days
     ago, each learned in a focus, in the units' order: those of the units
     left to catch up ([`06`](06-curriculum-and-lessons.md)) first. Read, a kanji's word's reading is typed in
     kana, by keyboard or stylus, its meaning shown only once answered
     (given, it gives the word away), the kanji asked in its colour and the
     reading of each other kanji the learner does not read yet (no reading
     card) given above it (元 of 元気 for 気), so that only that kanji is to
     be read (`KanjiReadings.withReadings`). A reading, kana or
     kanji, or a word of a series, answered wrong is shown as the learner
     typed or wrote it, beside the answer expected. Reading comes
     before writing, and a word before its kanji. The word a kanji is asked
     in has the fewest other kanji not taught so far, then not met yet (学 in
     学生, not in 大学生, whose 大 comes later); its kanji no unit teaches are
     shown in kana, as Japanese schoolbooks do (友だち, 子ども: 達 and 供 are
     of grades 4 and 6), those of units to come in kanji.

  A **focus** (`CharacterFocus`) is how a new character, kana or kanji, is
  learned, before any review: about ten cards in one sitting, read and
  written in turn four times, the first of each new (shown: meanings,
  readings, the words it will be read in with their readings and meanings,
  then every other word met written with it, asked with it from then on,
  strokes with the Traits / Guidé / De mémoire tabs; written over its model,
  then from memory); a kanji read in up to three words of the
  units written with it, whose other kanji are taught so far, a katakana in
  a loanword every other time. A card missed comes back once the others are
  done, the one asked longest ago first, three times at most: a focus always
  ends. Its answers are judged but not kept as reviews (its writing kept for
  the matcher); once over, the character's reading and writing are reviewed
  once each, as their last card went, and due from the next day, still in
  their first steps: focuses alone acquire no unit. A unit's page offers a
  focus on each of its kanji not met yet, ahead of My lesson.

  Nothing waits for ever (`Waiting`): an item held back, by reviews taking
  all the room or by a gate not passed yet, gets in once it has waited past a
  patience, two days with no backlog, longer as the backlog grows (twice as
  long with a full series due) so that the reviews still come on time: a new
  word once none has come for that long, though the words due fill the
  series; a kanji once a word written with it was met that long ago, though
  the word is not stable yet. Express still brings new kana only once nothing
  is due: My lesson brings them anyway.

  Each part is a selection with its fallback: what it selects (the grammar
  due, the words due or new, the kana and kanji due or new), else, nothing
  being, the unit under way gone over at random: its point's exercises (once
  its lesson is done), a series on its words, one on its kanji. Asked for, a
  session always has something to practise; Today names only what is due.

  It ends with where the unit stands (its words stable, its point practised,
  its symbols learned) and what opens the next one, with another session to go on. A unit is
  acquired once its point is practised, most of its words stable and its
  kanji learned; it then says so, at the session's end, on Today and on My
  lesson's page, and
  offers to move on to the next unit or to go on with this one (another
  session on it). The next
  unit's words and lesson come only once the learner moves on, so a unit takes a few sessions:
  words first, the lesson as soon as some are met, then series until the
  words hold. It does not keep to a time yet, and asks nothing of the
  context: nothing in it is spoken; the stylus is a choice within the series
  and exercises, and needed for the kanji. The vocabulary and grammar pages keep their own
  series and lessons, for practice out of turn.
- **One frame for every exercise** (built): the learner writes with the
  stylus on a screen laid flat, in portrait, so every exercise, wherever it
  is, is the same column: a thin bar (where, how far, leave), the question,
  the answer ([`05`](05-writing.md)) and the box under it, and the actions
  in a bar fixed at the bottom ("I don't know", the answer, then
  "Continue"), Enter answering then going on (the bar's main button takes
  the focus, unless a field written in has it). Each is taken once:
  Continue is greyed once clicked, an answer to write (a sentence, a word,
  a reading, a meaning in French) is greyed while nothing is written (a
  click too quick, while the exercise came, sent an empty answer), and
  every answer, typed, drawn or "I don't know", is sent once, the question
  left shown, dimmed, while it is judged; the judging failed, it is asked
  again, the reason said. "I don't know" stays the way to give none. Every
  series is one component (`ExerciseSeries`: its tasks loaded, asked one
  after the other, a task missed put back a few exercises later, open ones
  written as the learner goes on, then its summary), each kind saying only
  how its tasks are loaded, asked and judged, and what follows them; every
  question is one (`ExerciseQuestion`: asked, its answer taken once,
  judged, its result), and every answer typed one form (`AnswerForm`, a
  field: kana with the stylus or the keyboard, or letters for a meaning or
  a romaji reading, `AnswerField`). The outermost screen holds
  the frame (`ExerciseFrame`); what it holds is a step (`ExerciseStep`: a
  body and the actions it wants) or a run of them (`ExerciseRun`: also how
  far, and whether it is over), the frame drawing the one bar, so that bars
  never nest; a step shown alone, on a kana or kanji page, draws its
  actions on a line under it (`ActionBar`). Run from a page (a lesson's
  exercises, My lesson's session, a unit's practices, the known words
  chosen), the frame opens in a pop-in over the whole screen
  (`ExercisePopin`), leaving it returning to the page as it was; dedicated
  pages (rapid series, Express session, review, the kana placement test, free
  practice) hold it in the page, the page's menus put away while it runs.
  My lesson's session is a run of its steps, its bar saying which ("step 2
  of 4: the words"), each step's own progress shown; a new lesson is read,
  then practised in the same pop-in. Once answered, the same result
  everywhere: the verdict, in three (right, nearly, wrong) decided by the
  server, large, and the whole bottom bar in its colour and sign (buttons
  and progress are in ink, colours are the verdict's alone); then what was
  asked, what was sent and what was expected, aligned character by
  character (word by word in French) by the server, by edit distance (an
  index comparison marks all after a missing character), kana sent set
  against the readings (a short form in kanji would be closer to a wrong
  answer), each difference marked; for a sentence the tutor judged,
  expected is its correction of the learner's own sentence, not the
  reference, so that another right wording shows nothing wrong; written
  with the stylus, each place compared as its strokes were judged (a wrong
  place shown as what it looks like), the ink of each character under what
  was sent, each opening its stroke correction; the differences listed;
  the tutor's comment apart; and a field to ask the tutor about this
  answer, which it knows. The server says its summary and differences in
  both languages (`Said`), the page picks. A kana detail alone (tenten,
  small or large kana, a long vowel) is nearly: the word counts as known,
  and comes back sooner; a lesson exercise wrong for details alone is
  right, nearly. At the end of a run, its summary in the same frame, the
  same for every series: how many right, nearly (when any) and missed,
  each miss to go over with what was answered (the words'), what comes
  next.

## Open

- Time estimates per card and exercise type, measured from the reviews kept
  with their session. Express keeps to the time by the clock for now, and
  counts two minutes for a new kana.
- How a backlog after days away is spread out. Express only caps it by time:
  no new kana while reviews are due, the rest left for the next session.
- Whether the planner proposes a format from the time given, or the learner
  always picks it.
- Mixing within a session (a few kana or kanji reviews inside a vocabulary
  session).
- My lesson's next steps: the kana reviews due once the kana are settled, and
  a time given at the start.
- Kana and kanji alone, again: "Another session" plans a whole session
  (grammar, words, kana and kanji); nothing runs the kana and kanji due on
  their own. Leaning: a second action at the session's end, "More kana and
  kanji" (those due, else the unit's kanji), and the kana and kanji step no
  longer offering "Another series" within My lesson. The same for the words,
  maybe.
