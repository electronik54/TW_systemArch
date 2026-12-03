# Teaching protocol — how a change is delivered in EXR

> Added after the 5.5 session (2026-11-27): six files were changed in one turn, introducing
> Redis for the first time. The user could not follow it. That is a delivery failure, not a
> comprehension failure — and `index.md` §6 rule 1 already said not to do it.

## The five rules

1. **Topic gate.** Ask what the user already knows before teaching. Never assume.
2. **New technology gets a lesson first.** No code depends on a technology until the user has:
   seen it run, typed its commands by hand, and seen what it stores. For Redis that means
   `redis-cli` and `KEYS`/`GET`/`TTL` before any Java.
3. **One change per turn.** One file, or one behaviour across two files. Then stop. Wait for
   "next". A five-file change is five turns.
4. **Every change comes with a flow.** Two pictures: where the data goes, and what the code
   does, in order. Name the caller and the callee. If it cannot be drawn, it is not understood.
5. **Verify before moving on.** A run, a query or a test that shows the new behaviour. The
   user's own tool (Postman, DBeaver, `redis-cli`) where possible — not only my shell.

## The shape of one turn

```
1. WHAT we are changing and WHY (one sentence, plain words)
2. HOW it flows now  (picture)
3. HOW it flows after (picture)
4. THE CODE           (< 30 lines, one file)
5. HOW WE PROVE IT    (the exact command / request / query)
6. STOP  -> wait for the user's "next"
```

## Vocabulary rule

Any term used for the first time is explained in the same sentence, in brackets:
`denylist (a list of ids that are refused even though they are valid)`.
No term is introduced in a code block and explained three messages later.
