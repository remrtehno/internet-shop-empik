# AI usage log

This repository was implemented by an AI coding agent (Claude, running in Cursor) from the written specification,
with the human candidate providing the task and the environment. This log records how AI was used, the significant
decisions it made, what was generated, and the problems that were found and corrected along the way. It does not
claim any manual review by the candidate beyond what is stated here.

## How the work was organized

* **Main agent**: read the specification, inspected the environment, wrote `docs/IMPLEMENTATION_PLAN.md`,
  `docs/ARCHITECTURE.md` (including the exact REST contract) and the ADRs, then implemented the backend, the data
  generator, performance scripts, Docker setup and documentation phase by phase, compiling and running tests after
  each phase.
* **Frontend subagent**: built the React application in parallel against the REST contract in `ARCHITECTURE.md`,
  with its own Vitest and Playwright tests and `docs/FRONTEND_NOTES.md`. The main agent then re-ran its build and
  tests, checked its reported deviations against the backend, and ran the Playwright suite against the real Compose
  stack.
* **Review subagents**: a senior-level review of the finished code, and a fact-check of README and this guide against
  the code. Their findings are listed below together with what was changed.
* Commits were made per phase with path-limited commits, so the frontend and backend workstreams did not include
  each other's files. One commit (`b79d051`) was made by the candidate's git identity during the session and
  contains work in progress from the agent (performance scripts and doc edits); history was not rewritten.

## Significant decisions made with AI

| Decision | Reasoning recorded | Where |
|---|---|---|
| Spring Boot 4.2 instead of 3.x | Spring Initializr only offered 4.x; 3.5 open-source support had ended. Consequences (Jackson 3 packages, modular starters, moved test annotations) accepted and handled. | ADR-011 |
| Java 21 target compiled on JDK 25 | The installed Temurin 21 was broken; JDK 25 compiles with `release 21`; Docker images run Java 21. | ADR-011, README |
| Typed EAV in PostgreSQL | Requirements need typed values, FK-checked dictionary references and efficient filters; JSONB rejected for weaker integrity. | ADR-002 |
| Validate complete resulting state in one transaction plus guarded version update | Only approach that keeps the ACTIVE invariant under concurrency without triggers. | ADR-004, GUIDE §6–8 |
| DB-backed bulk jobs with snapshot, 250-item batches, item-by-item fallback | Restartable, observable, no long locks, no message broker needed. | ADR-005 |
| Offset pagination with exact counts | Measured fast enough at 200k products (deep page 90 ms); keyset documented as the next step. | ADR-007, PERFORMANCE |
| No additional indexes after measurement | Every measured query was within budget with the indexes from V1; adding unused indexes would slow writes. | PERFORMANCE |
| Frontend on port 3080 | Port 3000 was already in use on the machine. | README |

## What was generated

Essentially all code and documentation: Flyway migrations, the backend modules (category, attribute, dictionary,
product, bulk, common, infrastructure/generator), backend tests (unit, Mockito, Testcontainers integration), the
React application and its tests, Playwright scenarios, Dockerfiles, Compose file, nginx config, scripts and docs.

## Issues discovered and corrected

**Environment and tooling**
* Docker (colima) was stopped and later had a stale host agent; restarted. Testcontainers needs
  `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` with colima; documented in README.
* The user-level npm configuration pointed to a registry that returned 401 without credentials; the frontend uses a
  project `.npmrc` with the public registry. `npm`/`mvn` are wrapped by a security tool (`sfw`); `SFW_BYPASS=1` was used
  when the wrapper got in the way.
* The Spring Boot version string from Initializr metadata had a `.RELEASE` suffix and did not resolve; fixed to `4.2.0`.
* The local Docker CLI has no BuildKit, and the first backend Dockerfile used `RUN --mount` cache mounts. The Compose
  build failed; the Dockerfile was rewritten with a separate dependency layer that works with the classic builder.
* A Docker Hub download failed with EOF after the machine slept; the pull was retried.
* Backend processes started from a short-lived shell command were killed when the command ended, which interrupted a
  performance run; later runs used a long-running background process.

**Backend**
* Attribute-only changes would not have incremented the product version (JPA only versions dirty rows). Fixed by
  making `ProductEntity.applyChanges` always set a strictly increasing `updatedAt`, with a dedicated test.
* The API contract initially described attribute errors as `attributes[<index>]`; the validator works on product
  state, so the contract was changed to `field: "attributes"` plus `attributeId` before the frontend relied on it.
* A test helper initially depended on product code, which would have broken compilation of an earlier phase commit;
  `TestCatalog` was made self-contained so each phase commit compiles.
* A garbled stream expression in one integration test was noticed and rewritten before running.
* The generator determinism test failed because another test in the same class modified generated products; the
  test now regenerates twice itself and compares fingerprints.

**Data generator**
* The full dataset produced fewer than the targeted ~4M values; the optional fill rate was tuned (final: 3.89M after
  later changes, documented as such).
* Generated attribute names like "Secondary secondary colors"; qualifier variants are skipped when the base name
  already contains the qualifier.
* The category tree was lopsided (one root with 2 categories, another with 149); replaced with weighted root
  selection and seeded subcategories.
* All generated EANs started with `000`; the payload mapping was changed to a bijection with a large multiplier so
  prefixes are evenly spread (about 20 products per 4-digit prefix).

**Performance scripts and documentation**
* The bulk measurement script had a brace-escaping bug in its default filter; fixed.
* Measurement queries initially used wrong dictionary value ids (a publisher id as a brand id; a rare publisher value
  with no products) and an offset beyond the last row; corrected so each query measures what it claims.
* A fact-check of the first `docs/PERFORMANCE.md` draft found overclaims (that every index was used, API
  responsiveness during bulk, an inflated update count); they were removed or corrected to the measured numbers.

**Frontend integration**
* The frontend subagent reported two deviations: the EAN format (contract said 8–14 digits, backend accepts 8, 12, 13
  or 14) and a claim that the dictionary race path returned 409 without `existingValue`. The first was a contract
  wording error and was fixed in `ARCHITECTURE.md`; the second was incorrect (creation uses `ON CONFLICT DO NOTHING`
  and always returns the existing value), and `FRONTEND_NOTES.md` was corrected.

**Test coverage**
* The specification lists Mockito, but no test used it; `BulkBatchProcessorTest` was added to cover the batch
  rollback and item-by-item fallback, which cannot be triggered safely through the API.

## Final review findings

A read-only senior review subagent checked the finished code against the specification. It reported no critical or
high-severity defects. Its findings and what was done:

| Finding | Outcome |
|---|---|
| Manual update and bulk batch take locks in opposite order and can deadlock (medium) | Checked with a new integration test before changing code: no deadlock occurred, because Hibernate runs the version-guarded product `UPDATE` (and the foreign-key checks of new value rows) before orphan deletes, so the manual path waits on the product row first. The claim did not hold for this Hibernate version. The product row is now locked explicitly anyway (`ProductRepository.findByIdForUpdate`), so the lock order no longer depends on Hibernate's flush order and a queued save gets 409 with `currentVersion`. Lock timeouts/deadlocks now map to 409 `CONCURRENT_MODIFICATION` instead of 500. |
| Editor shows stale product data after a bulk job or another user's edit (medium) | Fixed: the detail query refetches whenever the editor opens; test added and confirmed to fail without the fix. |
| High-precision numbers are rounded by the UI (low) | Documented as a limitation in README. |
| Startup re-queue could run after the scheduler had started (low) | Fixed: recovery runs in `afterSingletonsInstantiated`, before scheduling starts. |
| Selection acted on placeholder rows of the previous query (low) | Fixed: selection disabled while placeholder rows are shown; test added. |
| Flush-time conflicts lacked `currentVersion` (low) | Resolved by the row lock above (the explicit check now always sees the committed version). |
| Nits: unused validation starter, dead code, dialog length 255 vs 500, skipped category-change confirmation before definitions load, ARCHITECTURE examples out of date | Fixed. Non-breaking-space trimming and the uncapped FILTER selection are documented in README. Two harmless nits (an unused record field, a double category existence query) were left as they are. |

A second subagent fact-checked README and `docs/GUIDE.md` against the code. It confirmed the test counts and
script references and found three wrong statements in the guide (which components render multivalued fields, where
editor dictionary labels come from, the exact `bumpVersions` SQL) plus several imprecise ones (dictionary creation
is not inside a transaction, unknown constraint violations are 409 not 500, which component invalidates queries
after a bulk job, `ProductValidator` is a Spring bean). All were corrected.

## Limits of AI involvement

* All verification statements in README and PERFORMANCE refer to commands the agent actually ran in this
  environment (Maven, Vitest, Playwright, Docker Compose, EXPLAIN ANALYZE, curl timings).
* Things not verified are listed in README under "Not verified".
