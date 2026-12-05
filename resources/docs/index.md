# EXR — Documentation Index

> **START HERE.** This is the entry point for any developer or AI coding agent joining the
> project. It takes about 60 seconds to read. Everything deeper is one link away.

---

## 1. What this project is

**EXR (Event eXploreR)** tracks release dates for **games, movies, web series, anime and live
local events**, and notifies subscribers before they miss them — by email and calendar reminder.

It is *also* deliberately a **learning vehicle**: the product is the excuse, production-grade
system design is the point. Java 21 + Spring Boot 3 microservices on GCP.

## 2. Read these in this order

| # | File | What it holds | Read it when |
|---|---|---|---|
| 1 | **[`plan.md`](plan.md)** | **The operating manual.** Working rules, architecture, decisions (D-001…), the day-by-day curriculum, hardening backlog, progress log, resume point | **Always first** — especially §0 and §1 |
| 2 | [`projectDetails.md`](projectDetails.md) | Product spec: roles & quotas, event model, data sources, notifications, payments, admin/dev capabilities | Before any feature work |
| 3 | [`need.txt`](need.txt) | Learning coverage map — what we build hands-on vs what is deliberately out of scope, plus answered design questions | When asking "do we cover X?" |
| 4 | **[`git-workflow.md`](git-workflow.md)** | **Git & branching strategy as architecture**: trunk-based model, branch types and lifetimes, PR/merge rules, branch protection, release tagging, Conventional Commits, what was rejected and why, and how CI maps to it | Before your first commit — and whenever you are unsure whether something belongs on a branch |
| 5 | [`git_recap.md`](git_recap.md) | **Git learned by doing** — the planned sandbox session: two clones as two engineers, four plain text files, five stages from "first commit" to "the secret was committed", a tree diagram and 2–3 questions at every step | When you want to practise git rather than look up a rule |

## 3. Current status

| | |
|---|---|
| **Phase** | Phase 0 (foundations) complete · Day 1 complete · Day 2 complete as far as **2.6** (2.7 steps 1–3 ✅, step 4 parked until Day 8) · Day 4 complete for **4.1–4.3** (4.4 parked until Day 7) · **Day 5 three-quarters done** — 5.1 ✅ 5.3 ✅ 5.4 ✅, **5.2 access half**, **7.6 built both ways**; open: 5.2 refresh, 5.3 JWKS, 5.4 hierarchy, 5.5 revocation |
| **Code** | `libs/exr-common` (correlation-id filter, RFC 7807 error model, auto-configuration) + `services/catalog-service` (`Source`/`Event` entities, `EventRepository`, `EventSearchRepository`, bearer-token `SecurityConfig`, `@PreAuthorize`, Flyway `V1`–`V3`) + `services/identity-service` (`User` + lockout, register/login/service-token endpoints, `TokenService`, `SecurityConfig`, Flyway `V1`–`V2`) — **33 tests green** (11 + 16 + 6) |
| **Services** | `catalog-service` on **8081** (database `catalog`) and `identity-service` on **8082** (database `identity`) — both boot; the persistence tests start their own `postgres:16` via Testcontainers |
| **CI** | `.github/workflows/ci.yml` green on `master`; no database service container (the tests bring their own). Since 2026-11-13 `master` is **protected by a ruleset** that requires the check **`Build and test (Java 21)`**, blocks force pushes and deletions, and has an empty bypass list |
| **Repo** | `https://github.com/electronik54/TW_systemArch` — **trunk-based**, `master` is the only long-lived branch (`git-workflow.md`) |

**Authoritative resume point:** [`plan.md` §0 (RESUME HERE)](plan.md) and §11 (progress log).
This table is a convenience copy — if the two ever disagree, `plan.md` wins.

## 4. Architecture in one line

Microservices from a monorepo: `api-gateway`, `identity`, `catalog`, `notification`, `payment`
(+ an optional thin `graphql-bff`). Database per service, Kafka for domain events via a
**transactional outbox**, Pub/Sub for fan-out and delayed reminders, Redis for cache +
rate limiting + idempotency. Rationale and guardrails: `plan.md` §3, §3.1, §3.4.

## 5. Repository layout

```
pom.xml                  Maven aggregator + parent (single source of version governance)
mvnw / mvnw.cmd          Maven wrapper (Maven pinned to 3.9.15)
.github/workflows/       ci.yml — checkout -> JDK 21 -> ./mvnw verify
libs/exr-common/         shared plumbing (request ids, error shape) — NEVER domain code
services/catalog-service/ catalog domain: entities, repositories (JPA + a JDBC search), Flyway V1–V3, a bearer-token resource server, Testcontainers base class
services/identity-service/ users + lockout, register/login/service-token endpoints, TokenService, SecurityConfig, Flyway V1–V2
infra/                   docker-compose for local dev, Terraform for GCP (not yet created)
ui/web/                  React + TypeScript SPA (not yet created)
resources/docs/          index.md · plan.md · projectDetails.md · need.txt · git-workflow.md · git_recap.md · catalog/schema.md
```

## 6. Rules an agent must not break

The full list is `plan.md` §1. The six that cause real damage if forgotten:

1. **One step at a time.** Explain before writing, explain after, then stop and wait. One
   concept or one file per turn — never a five-file dump.
2. **Gate every topic.** Ask whether the user already knows it before teaching it.
3. **The user runs git.** Never `git add/commit/push/amend/reset` unasked; propose the exact
   command and say *why*.
4. **Never put domain code in `libs/exr-common`.** Request ids and error shapes only. If it
   ever imports a JPA entity, the service boundaries have collapsed.
5. **Plain words first, the term in brackets** (`plan.md` rules 14, 20, 22). The first attempt
   is written in the short form — numbered steps, one idea per sentence, no tables, a term
   bracketed at first use so it can be recognised in an interview. Never repair a sentence
   inside the reply (*"ignore the wording"*, *"what I meant was"*): delete it and send the
   clean one, because a reply that argues with itself is what makes the user ask for a re-tell.
6. **GitHub explanations come with a diagram** (`plan.md` rule 23). Branches, pushes, pull requests,
   merges, conflicts, checks, tags — draw it first: ASCII in a plain fence, commits as short labels,
   branch names on the left, `master` on the right, the reader's own hashes. Before and after are two
   pictures, never one. Since rev 34 this is unconditional — **even a step where nothing moved gets a
   picture**, because "nothing moved" is half the lesson — and `git_recap.md` is where the whole flow
   is practised on a disposable sandbox.

7. **New technology is taught before it is used** (`teaching-protocol.md`). If a change
   introduces a technology the user has never run (Redis, Kafka, Docker, Terraform…), stop:
   explain what it is, how to poke at it by hand, and what it looks like from the inside, and
   let the user *see it running* before any code depends on it. One file per turn, with a
   data-and-control flow diagram, then wait. Code that arrives before the concept is a code
   dump with a smile.

8. **Say which file holds what before explaining any mechanism** (`teaching-protocol.md`
   rule 6). Questions of the shape *"why do we have class X when the value is already in
   `application.yml`?"* get one sentence of division of labour first — *"the YAML holds the
   values; the class holds the defaults and the rules"* — and the mechanism second. Added
   after `TokenProperties`, where that sentence arrived as the fourth of four points and the
   user answered *"this simple explanation is what i was looking for"*: the content was right,
   the order was wrong, and order is what a reader needs when they are already lost.

9. **Comments are short, specific and in front of the thing** (`teaching-protocol.md`,
   "Comment style"). Specific means naming the real object — *the revoked-session marker in
   Redis*, not *the marker*. Short means one or two lines for a field or a statement, four at
   most for a class; anything longer is a paragraph and belongs in `plan.md`. In front means
   above the YAML key or the line of code, never trailing. Added 2026-12-05, on the user's
   instruction to restyle every comment in the project after `clock-slack` was described only
   as "the marker" and the user had to ask *which* marker.

10. **A question may use only material already taught** (`teaching-protocol.md` rule 7). No
    question may lean on a topic scheduled for a **later day** — not just on an untaught word.
    Added 2026-12-05 after three unanswerable questions in one session: `props.access()` before
    the wiring existed, *Cloud Run vs GKE* to someone with no cloud experience, and Terraform
    block types one day before Day 17 (*"i have not learned terraform yet so i cannot answer that
    question yet"*). The right move is to answer it yourself and **park the question** in
    `plan.md` beside the day that makes it fair.

Also: `plan.md` §1.1 records that threading, third-party API access and circuit breakers are
**three separate topics** — do not re-bundle them.

## 7. How to resume work

1. Read `plan.md` §0 (RESUME HERE) — it lists the pending decisions.
2. Read `plan.md` §11 (progress) — what is done, what is not.
3. Run the topic gate, then continue from the next unticked item in §9.

> **Last updated:** rev 48 (Day 5 — a read-through audit corrected this table; PR #6 merged as `8a1f420`; user tokens minted and validated locally, service tokens minted from a shared key, `@PreAuthorize` answering 403; open: 5.2 refresh, 5.3 JWKS, 5.4 hierarchy, 5.5 revocation). Keep this file's status table in sync whenever `plan.md` advances a
> phase — and read `git-workflow.md` before committing anything.
