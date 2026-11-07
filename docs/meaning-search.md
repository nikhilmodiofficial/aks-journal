# Meaning search in AKS

How "Ask your journal", related entries and the search check work, and why each choice was made.

## The model

- **potion-base-8M** (MinishLab, MIT), Hugging Face commit `bf8b0566`. It is a *static* embedding model: a table with one row of 256 numbers per word piece (29,528 rows). A passage's vector is the average of its word pieces' rows, scaled to length 1. There is no neural network to run, so it is fast and tiny, and it cannot generate text.
- At build time `bundleEmbeddingModel` (in `app/build.gradle.kts`) downloads `model.safetensors` and `tokenizer.json`, checks their SHA-256 / git blob hash, and converts the float32 table to int8 with one scale per row: about 7.7 MB in the APK (`assets/embed/potion-base-8m.aksv`), plus the vocabulary.
- The tokenizer is reimplemented in Kotlin (`WordPiece` in `Meaning.kt`). `MeaningTest.wordPieceMatchesHuggingFace` checks it against ids produced by Hugging Face `tokenizers` 0.23.3 for accents, Devanagari, CJK, emoji, control characters and long words.

## Indexing

- Each entry is split into passages: the title, then groups of up to three sentences (at most 320 characters). Long speech without full stops is cut at word boundaries.
- Each passage vector is stored, packed as int8 with a scale (260 bytes), in the `passages` table of the encrypted database, tagged with the model version. A different model version re-indexes the whole journal on the next launch.

## Answering a question

1. Date phrases ("last week", "pichhle hafte", "March") narrow the range.
2. **Words**: the existing full-text search (all words must appear, Hinglish spelling folded).
3. **Meaning**: the question without date phrases and question words is embedded and compared (cosine) with every passage. Matches below 0.22, or below 70% of the best match, are dropped.
4. The two rankings are combined with reciprocal rank fusion, so an entry found by both comes first.
5. Each card shows the date, why it matched ("Your words", "Close in meaning", or both) and an excerpt with the closest sentence marked.

## Thresholds, and how they were chosen

Measured on potion-base-8M with founder-style sample entries (November 2026):

| | related pair | unrelated pairs |
|---|---|---|
| short question → passage | 0.19 to 0.45 | up to about 0.20 |
| entry → entry | 0.39 to 0.52 | up to about 0.20 |

So `SEARCH_MIN = 0.22` and `RELATED_MIN = 0.33` (in `AksModel`). These are first estimates: run **Settings › Your writing › Search check** on your own journal and adjust if needed. `MeaningTest.realModelSeparatesMeaning` prints the scores on the real model in every CI run.

## Known limits

- potion-base-8M is an English model. Romanized Hinglish gets the word search (with spelling folding) at full strength, but meaning search is weaker for it. A small Hinglish model is the planned fix; it plugs into the same `Embedder` and the version tag triggers re-indexing.
- Meaning search on very short questions (one or two words) is noisy; that is why weak matches are dropped and every card says why it matched.
