# Teaching protocol — how a change is delivered in EXR

> Added after the 5.5 session (2026-11-27): six files were changed in one turn, introducing
> Redis for the first time. The user could not follow it. That is a delivery failure, not a
> comprehension failure — and `index.md` §6 rule 1 already said not to do it.

## The seven rules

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
6. **Name which file holds what, in one line, before any mechanism.** When the question is
   *"why does this class exist when that value is already in `application.yml`?"*, the first
   sentence states the division of labour — *"the YAML holds the values; the class holds the
   defaults and the rules"* — and only then the mechanism, the alternatives and the comparison.
   Added 2026-12-04, after `TokenProperties`: the answer contained that exact sentence, but as
   the **fourth of four points**, and the user replied *"I failed to notice that yaml already had
   the properties and TokenProperties just holds the default values… this simple explanation is
   what i was looking for."* The content was present; the order buried it. Whatever tells the
   reader where things live goes first, because that is the fact they are missing.
7. **A question may only use material that has already been taught.** Rule 24 in `plan.md` bans not-yet-taught *vocabulary*; this widens it to topics scheduled **later** in the curriculum. Three failures in one session forced it (2026-12-05): asking about `props.access()` before the wiring existed ("i am not sure where are we using 'props.access()'?"), asking a user with no cloud experience to choose *Cloud Run vs GKE Autopilot*, and asking them to tell a Terraform `variable` block from a `resource` block one day before Day 17 ("i have not learned terraform yet so i cannot answer that question yet"). Each time the content was right and the *question* was unanswerable — which teaches the user that their answers are wrong. When the material is not taught yet, say the answer yourself and **park the question** in `plan.md` next to the day that will make it fair.

## The shape of one turn

```
0. WHICH FILE HOLDS WHAT  (one line - "values in YAML, defaults and rules in the class")
1. WHAT we are changing and WHY (one sentence, plain words)
2. HOW it flows now  (picture)
3. HOW it flows after (picture)
4. THE CODE           (< 30 lines, one file)
5. HOW WE PROVE IT    (the exact command / request / query)
6. STOP  -> wait for the user's "next"
```

## Comment style — every file, code and YAML

1. **In front, never trailing.** The comment sits on the line(s) above the thing it explains:
   above the field, above the statement, above the YAML key.
2. **Specific beats correct-but-vague.** Name the real object: *"the revoked-session marker in
   Redis"*, not *"the marker"*; *"catalog refuses it"*, not *"it is refused"*. The test is a
   reader who has not opened the class: they must not have to ask *which* marker, *which* clock.
3. **One fact the code cannot state.** How long, in what unit, added to what, what it does
   **not** do. Never restate the method name in words.
4. **Short.** One or two lines in front of a field or a statement, four at most for a class. If
   it needs a paragraph, the paragraph belongs in `plan.md` or the lesson, not in the file.
5. **Say where the value really lives.** A commented property or constant states its source
   (YAML, DB, another service) when that is not obvious from the file.
6. **A stale comment is a bug.** If it no longer matches the line beneath it, fix it or delete
   it in the same change that made it stale.

Worked example, `exr.identity.tokens` (2026-12-05). **Before** — correct but vague, and the
name said nothing:

```yaml
      # clock-slack exists because the marker is written on this service's clock...
      clock-slack: 5m
```

**After** — specific about what it attaches to, and what it does not touch:

```yaml
      # Margin added only to the revoked-session marker in Redis, never to a token lifetime, so
      # the marker outlives the access token on a service whose clock is minutes off.
      # Marker TTL in Redis = access + clock-slack (15m + 5m = 20m here).
      clock-slack: 5m
```

## Vocabulary rule

Any term used for the first time is explained in the same sentence, in brackets:
`denylist (a list of ids that are refused even though they are valid)`.
No term is introduced in a code block and explained three messages later.
