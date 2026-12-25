# AI evaluation

Measures how often a question gets the right answer, comparing **result rows** and not SQL text,
because many different queries are equally correct.

- `src/test/resources/ai-eval/questions.json`: 26 questions. 24 have expected rows, 2 must be refused.
- `src/test/resources/ai-eval/seed.sql` and `clicks.csv`: small fixed data set, plus a second user whose
  data must never appear in an answer.
- `EvalQuestionsTest` runs in CI without the model and proves that every expected answer matches a
  hand-written reference query.
- `AiEvaluation` asks the real model through the full path, including the guard.

## Run it

Needs part 9 finished, and an API key. It sends 26 requests, which are billed.

```bash
export ANTHROPIC_API_KEY=...
./mvnw test -Dtest=AiEvaluation -DexcludedGroups=
```

Results go to `target/ai-evaluation.md`. Copy the score into the README.

## Reading the score

Models do not answer identically every time, so a change of one question between two runs means
nothing. If a question fails, decide first whether the model, the guard or the question is at fault.
