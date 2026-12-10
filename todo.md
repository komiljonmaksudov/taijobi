# To do

## Local model test on the Poco (when on Wi-Fi)

Needs ~4.5 GB of model downloads to the phone; delete them afterwards.

- Build llama.cpp (`llama-cli`, `llama-bench`) for Android arm64 with the NDK, push to
  `/data/local/tmp` and run over adb, so nothing gets installed as an app.
- Models (GGUF Q4_K_M): Gemma 4 E2B, Qwen3.5-2B, Qwen3.5-0.8B. Also E2B on the GPU
  backend in AI Edge Gallery, for comparison.
- The 4 questions from the 2026-12-07 test (了 vs 过, the Rindfleisch… compound,
  画蛇添足, Perfekt vs Präteritum), each prompt carrying the dictionary entry and
  "don't give pinyin, splits or examples; at most 3 sentences; answer in German".
  Output capped at ~120 tokens.
- Record per model: load time, prompt tokens and prefill tok/s, time to first token,
  output tokens and decode tok/s, total s, invented facts (yes/no), nuance right
  (yes/no), `dumpsys battery` temperature after 10 questions in a row, decode tok/s on
  question 10 vs question 1.
- Goal: under 5 s per answer, no invented facts.

## Our own small model (after the test; also a bachelor thesis, user 2026-12-11)

Build on an open model, never from scratch (a from-scratch model only as the
thesis's comparison). Budget up to €1,000 for rented GPUs.

1. **Small trial first:** 500 examples, LoRA on one model (on the Mac or a few
   euros of GPU time), to see within a week whether the method works.
2. **Data (most of the work):** input = word + dictionary entry + sentence, from
   the dictionaries and the saved words in five languages (zh, de, en, tr, uz).
   A big model writes 2,000–5,000 short grounded explanations; check part of
   them by hand, especially Chinese and Uzbek. Teaches length and format
   ("only what the entry says", "the entry doesn't say"), not facts.
3. **Training:** LoRA (Unsloth) on the 2–3 best models from the phone test;
   export GGUF or LiteRT.
4. **Measure:** before vs after on the same 4 questions + 20 new ones; invented
   facts counted, quality judged by hand and by a big model; speed, memory and
   battery on the Poco and a cheap phone; what it costs the other languages.
5. **Ship:** optional download in Settings and one more Ask line, "Explain
   offline". Never replaces ChatGPT/Claude; the dictionary entry stays next to
   every answer.
6. **Later, same method:** text to speech for Turkish and Uzbek (Qwen3-TTS
   0.6B, Apache 2.0; Kokoro-82M as fallback), the phone's own voice lacks them.

Check before spending: the big model's terms allow training on its output; the
base model's licence (Qwen Apache 2.0, Gemma its own terms); the dictionaries'
CC BY-SA carries over to the dataset; whether the university has GPUs.
Examples of people doing this: AnthonyFC/langlm-gguf (EuroLLM-1.7B, de/es),
shawnwen-er/english-reader-grammar-1.5b-gguf (Qwen2.5-1.5B LoRA).

## Models to watch (user, 2026-12-09: not now)

Nothing built or tested; looked at their pages only.

- **versorMT-EU10** (software-mansion, Hugging Face): 45M-parameter translation
  model, 10 European languages, German↔English yes, Chinese and Turkish no.
  86 MB int8 for ExecuTorch on CPU. Sentences only, never word meanings. Could be
  one more Ask line, "Translate the sentence (offline)", once Chinese and Turkish
  are covered or something lighter appears. Before that: read the "Software
  Mansion AI License" on the weights (code is Apache 2.0); F-Droid would likely
  flag it like Gemma.
- **Cohere Transcribe 2 Nano** (CohereLabs, 2026-12-07): 450M-parameter speech
  to text, Apache 2.0, 14 languages incl. German, English, Mandarin; no Turkish.
  Earshot (rjwittams) runs it in the browser at ~290 MB (4-bit). GGUF ports
  exist. Would fit an "audio" source kind later (a word heard in a podcast,
  with its sentence and timestamp). No native Android build yet.

## Dictionaries for the most-spoken languages (user, 2026-12-09: later)

kaikki.org has a Wiktionary extract per language (English glosses), so
`scripts/build-trdict.sh` generalises to one build per language. Start with the
most-spoken ones (Spanish, French, Russian, Arabic, Hindi, Portuguese, Japanese,
Korean, Italian, …). Needs first: a language code in the dictionary header (today
each language has its own magic), and Unicode-correct text handling (NFC, case
folding for every script, script detection), tested against Unicode's test files
and against the phone's Java (`lowercase()` over every code point). zg (Zig,
Unicode 18) is the candidate library; its build runs downloaded code, so read it
before running.
