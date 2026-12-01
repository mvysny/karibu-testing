# Moving the Groovy modules out to their own repository

Status: **parked**, the owner leans towards doing it. Raised 2026-12-01, during a dependency bump
that had to skip Groovy 6.0.1.

## The problem

`karibu-testing-v10-groovy` (19 main sources, 20 tests) and `karibu-testing-v10-pro-groovy`
(1 + 1) ship with every Karibu release, but:

- **Nobody asked for them.** One Groovy-based project used them at one point; none is known now.
- **The owner neither knows nor uses Groovy**, so every change there is maintained blind.
- **They hold the dependency bumps back.** `groovy` is an `api` dependency, so a newer Groovy would
  be forced onto consumers and onto their Spock, which is built per Groovy version. Hence the
  "Stays on Groovy 4.x" note in `gradle/libs.versions.toml`. Groovy 5 and 6 are out, Groovy 4 is
  in maintenance only, and the gap keeps growing.
- They are the only users of the `groovy`, `jetbrains-annotations` and `spring-data-commons`
  catalog entries, and of the `groovy` Gradle plugin.

## Proposal

A separate GitHub project (say `mvysny/karibu-testing-groovy`) holding both modules, depending on
the **published** `karibu-testing-v10` instead of `project(":karibu-testing-v10")`. Its README states
that it is in maintenance mode: Karibu-Testing doesn't release it, and nobody is obliged to keep it
current with Karibu-Testing.

What leaves this repo:

- both modules, with their `META-INF/services/org.codehaus.groovy.runtime.ExtensionModule` files;
- their `include(...)` lines in `settings.gradle.kts`;
- the `groovy`, `jetbrains-annotations` and `spring-data-commons` catalog entries, and the
  "Stays on Groovy 4.x" note;
- the Groovy snippets in `karibu-testing-v10/README.md` (dependency lines, `LocatorG`, the
  Vaadin Groovy Builder example app). A single link to the new repo replaces them;
- the Groovy claims in the root `README.md` ("Kotlin, Java and Groovy support", "Fully Supports
  Java and Groovy");
- the Groovy lines in `AGENTS.md`'s module map and in `design/architecture.md`'s module graph.

## Alternatives

- **Drop Groovy support outright**: publish nothing new, and Groovy users stay on the last
  Karibu-Testing that shipped the modules. Cheapest; a separate repo only pays off if someone will
  actually release from it.
- **Keep them in-tree, frozen**: what happens today. It keeps costing a build and the Groovy 4 pin.

## Open questions

- `Q_coordinates`: keep `com.github.mvysny.kaributesting:karibu-testing-v10-groovy`, so that a
  consumer only bumps a version? The namespace is ours, so the new repo can publish under it.
- `Q_versioning`: does the new repo follow Karibu's version numbers (a release per Karibu release,
  which is exactly the chore we want rid of), or its own (it then has to document which
  Karibu-Testing each release works with)?
- `Q_breakage_detection`: today the Groovy tests run against the in-tree `karibu-testing-v10`, so
  a breaking change surfaces in this build. After the split it surfaces only when someone builds
  the Groovy repo against a newer release. Acceptable for maintenance mode?
- `Q_last_release`: which Karibu-Testing release is the last to ship the modules, and does its
  CHANGELOG entry announce the move?
- `Q_groovy_version`: the new repo could move to Groovy 5 straight away, since there it would only
  affect its own consumers. Or does it stay on 4.x for the existing users?
