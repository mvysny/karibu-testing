# Changelog

All notable changes to Karibu-Testing are documented here. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

Baseline: 2.7.0. Changes prior to 2.7.0 are not documented here.

## [Unreleased] (2.8.1)

### Fixed

- `Grid._getFormattedRow()`, `_dump()` and the other `LitRenderer` helpers no longer fail with
  `ClassNotFoundException: com.vaadin.flow.js.JsDefinitionProxy` on Vaadin 25.4.0-rc, which moved
  that class to `com.vaadin.flow.js.internal` (#219).

### Dependencies

- Vaadin 25.3.10, Kotlin 2.5.0, Gradle 9.9.4.
- `karibu-testing-v10-spring`: matching Vaadin Spring 25.3.11.

## [2.8.0] - 2026-12-01

### Added

- `KaribuConfig.clientInvocationInterceptor` runs around every simulated client-to-server
  invocation: `_click()`, `_value = ...`, a grid row or menu item click, a router link click, each
  new UI's first navigation (#217). Set it to run each action the way a library that hooks
  `ServerRpcHandler` does in production, e.g. as a UI fiber of vaadin-blocking-dialogs.
  `MockVaadin.runAsClientInvocation {}` runs the test's own calls into the app the same way.
  **Migrating** tests that wrap helpers by hand, such as
  `UIFibers.runUntilPark(() -> _click(button))`: install the interceptor and remove the wraps in
  the same change. A helper called on a thread other than the test's is no invocation: it runs
  its action as is, without the interceptor, and a reload or session close that the action
  requests happens at once on that thread, which Karibu doesn't support.

### Changed

- A `Page.reload()` or `VaadinSession.close()` that a listener calls during a Karibu user action
  now happens once the action is over, as a browser reloads only once the response is out. After
  `_click()` the test sees the new UI as before, but code after `reload()` in the same listener
  now sees the old UI, as in production.

### Removed

- The Groovy modules, `karibu-testing-v10-groovy` and `karibu-testing-v10-pro-groovy`. 2.7.3 is
  the last release that ships them. Their code lives on, unmaintained, in
  [karibu-testing-groovy](https://github.com/mvysny/karibu-testing-groovy), under new coordinates.

### Fixed

- `Page.reload()` and `VaadinSession.close()` called from a `UI.access` task, such as a background
  job's reload or a logout pushed from one, no longer fail inside `MockVaadin.clientRoundtrip()`.
  They now happen once the access queue is drained, as a browser reloads only once the response is
  out, so code after `reload()` in the same task still sees the old UI.
- `Upload._upload()` with a `Receiver`, `_uploadFail()` and an `UploadHandler` upload that fails now
  fire `AllFinishedEvent` too, as the browser's `upload-success` or `upload-error` does.
- `fireShortcut()` and `_fireShortcut()` work on Vaadin 25.4, which dropped
  `ShortcutRegistration.generateEventKeyFilter()` and filters keydown through a declared DOM event
  filter instead.
- `LitRenderer` helpers such as `_getPresentationHtml()` no longer render empty cells for
  `TreeGrid`'s hierarchy column and `VirtualList.setRenderer(ValueProvider)` on Vaadin 25.4, which
  builds those renderers from a `CompiledLitTemplate`.
- `toPrettyString()` output stays the same on Vaadin 25.4: a component whose `innerHTML` is dumped
  no longer repeats its text as `text=`, and `ListDataProvider` / `TreeDataProvider` keep their
  repeatable formatting instead of Flow's new `toString()` with the identity hash code.

### Dependencies

- Vaadin 25.3.7, Kotlin 2.4.21, Gradle 9.9.3.
- `karibu-testing-v10-spring`: Spring Boot 4.2.0, Spring Security 7.2.0, matching Vaadin Spring 25.3.9.

## [2.7.3] - 2026-09-16

### Added

- Java-callable shapes for the `TreeGrid` row walk (#214): `TreeGrid._rowStream()` returns a
  `java.util.stream.Stream` instead of a `kotlin.sequences.Sequence`, and `_rowSequence()` gained
  `@JvmOverloads` so Java callers no longer have to pass the `null` filter explicitly. For all
  visible rows as a list, `Grid._findAll()` already covers `TreeGrid`.
- `Grid._dump(int from, int toInclusive)` overload, so Java callers can dump a row range without
  constructing a `kotlin.ranges.IntRange` (#214).

### Fixed

- Fire session-init and service-destroy listeners on Vaadin 25.3, which replaced `VaadinService`'s
  private `sessionInitListeners`/`serviceDestroyListeners` fields with a `VaadinServiceEventBus`.
  Vaadin 25.2 keeps working. See `D_service_event_bus_compat`.
- Discover `Dialog` header/footer children on Vaadin 25.3.
- Load `LitTemplate` sources from `META-INF/frontend/` on the classpath - the location Vaadin 25
  tells jar add-ons to use (#213). The Vaadin 24 location, `META-INF/resources/frontend/`, keeps
  working.
- `MockNpmTemplateParser` now lists every location it searched when it fails to load a template,
  instead of blaming `node_modules/` (which is only consulted for bare npm specifiers).
- `toPrettyString()` sorts the tokens of `theme` attribute values, so tree dumps stay stable on
  Vaadin 25.3, which now keeps theme variants in insertion order. Add more set-like attributes to
  `unorderedAttributes`.

### Dependencies

- Vaadin 25.2.8, Kotlin 2.4.20, Gradle 9.7.1.
- `karibu-testing-v10-spring`: Spring Boot 4.1.1, Spring Security 7.1.1, matching Vaadin Spring 25.2.9.

## [2.7.2] - 2026-07-21

### Added

- Open/click a `ContextMenu` via its target component (#20).
- `Grid._doubleClickItem()` column overloads.
- Spring Security support via `MockSpringSecurity.mock()` (#94).
- Browser-free login helper `MockVaadin.login()`/`logout()` (#143).
- Assert on `LitRenderer` HTML via JSoup (#175).

### Fixed

- Route `GridContextMenu.setOpened()` through the real DOM event (#20).
- Follow the Grid item-details `DataGenerator` move in Vaadin 25.3.
- Route unload-beacon simulation through the real `ServerRpcHandler` (#210).

### Dependencies

- Vaadin 25.2.3, Kotlin 2.4.10.

## [2.7.1] - 2026-07-06

### Added

- `MockBrowser` — multiple browser tabs per `VaadinSession`.
- `MockVaadin.reapInactiveUIs()` to reap lost-beacon UIs on F5.
- Configurable unload-beacon timing on F5 reload (non-`@PreserveOnRefresh`).
- Higher-fidelity F5 / `@PreserveOnRefresh` lifecycle in `MockPage.reload()` (#207).
- `@JvmOverloads` on `clientRoundtrip()` for Java backward compatibility (#206).

### Dependencies

- Vaadin 25.2.1, Kotlin 2.4.0, karibu-dsl 2.6.0, JUnit 6.0.3, Gradle 9.5.1.
