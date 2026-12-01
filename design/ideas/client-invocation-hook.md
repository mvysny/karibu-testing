# A hook around each simulated client-to-server invocation

[#217](https://github.com/mvysny/karibu-testing/issues/217). Brainstormed 2026-12-01. Nothing below
is implemented.

## The problem

Some libraries change how Vaadin dispatches each client-to-server invocation by hooking
`ServerRpcHandler`. The case behind #217 is `vaadin-blocking-listeners` (vaadin-blocking-dialogs):
it runs every RPC invocation inside `UIFibers.runUntilPark(...)`, so a listener may block on a
dialog. Karibu fires listeners directly, never through `ServerRpcHandler`, so in a test the hook
never runs and a blocking listener fails with "runs no UI fiber". Today a project wraps each Karibu
call by hand (`UIFibers.runUntilPark(() -> _click(button))`) and misses `_setValue`, the grid, combo
box, menu and upload helpers.

vaadin-blocking-dialogs' own side of this is its `design/ideas/browserless-testing-of-blocking-code.md`.
Karibu stays unaware of blocking dialogs: whatever it gains must make sense without them.

## Why `TestingLifecycleHook` isn't enough

- `awaitBeforeLookup` / `awaitAfterLookup` bracket lookups, not actions: in `_get<Button>()._click()`
  the after-hook has run before the click starts.
- Before + after can't *move* the body. `runUntilPark` must run the action itself, as a `Runnable`,
  inside a fiber: with the Loom runner on a virtual thread, returning early at a park. Only an
  *around* hook can hand the body over.
- They can't see how the action ended: thrown, or parked.

## Why not drive the real RPC path

`D_unload_beacon_via_rpc_handler` did exactly that for the unload beacon, for this very class of
problem (an app's custom `ServerRpcHandler` invisible to its own tests), and the promise "where Flow
has a real code path, Karibu drives it" points the same way. It doesn't stretch to user actions:

- `_setValue` would need each field's client-side value form for the `mSync` (item keys for a
  ComboBox, ISO strings for a DatePicker, ...). Calling the field's own setter directly is the point.
- `_fireEvent(ComponentEvent)` takes an arbitrary Java event; reversing `@EventData` into JSON is
  fragile.
- A detached component has no state node, and Karibu tests click unattached buttons all the time.

Only DOM events on attached components would go that way, so a project would configure the hook for
the rest anyway. The hook is the mechanism; the `D_` must say why this case differs from the beacon.

## Proposal

```kotlin
public fun interface ClientInvocationInterceptor {
    public fun intercept(invocation: ClientInvocation, proceed: Runnable)
}

KaribuConfig.clientInvocationInterceptor = ClientInvocationInterceptor { _, proceed -> UIFibers.runUntilPark(proceed) }
```

- **`ClientInvocation` carries context**: the target component and what is simulated (DOM event
  name, event class, value change, navigation). Fibers don't need it; tracing ("click on
  Button[Save]"), one EntityManager or Spring `@RequestScope` per invocation, or counting queries per
  click do. A field is cheap to add later; widening a bare `(Runnable) -> Unit` breaks every caller.
- **One static field in `KaribuConfig`**, next to `testingLifecycleHook`; the default runs the action
  as is. Not a list: `tearDown()` resets nothing, so a list filled from `@BeforeEach` gains an
  interceptor per test and nests N `runUntilPark`s, where assigning a field is idempotent. Two
  libraries combine by wrapping the field's previous value, as `testingLifecycleHook` does. It is
  wiring, set once per suite: see its row in `karibuconfig-reset.md`.
- **`MockVaadin.runAsClientInvocation(Runnable)`**, public, for the test's own calls into the app
  (`UI.navigate()`, a view's method), which pass through no Karibu helper.

## Where to wrap

Each public helper wraps itself once: Karibu's own checks (`_expectEditableByUser`, a disabled menu
item, ...) first, at the test's line; then one invocation around an internal, unwrapped primitive.
Not at the four primitives (`Element._fireDomEvent`, `_fireEvent`, the field's `setValue`,
`navigateTo`): `_click()` goes `_fireDomClickEvent` → `Component._fireDomEvent` →
`Element._fireDomEvent`, and `_fireShortcut` similarly, so wrapping there wraps twice and puts the
checks inside.

- **The nesting guard can't be a ThreadLocal.** The body runs on the fiber's thread, which can't see a
  flag the test thread set. Keep it on the UI (`ComponentUtil.setData`): only the session-lock holder
  touches it. A nested invocation runs inline.
- **A multi-step helper is several invocations, as in production.** `GridContextMenu._clickItemMatching`
  is open, click, close; `_fireConfirm` is the confirm event, then `close()` outside it.
- **The public raw helpers wrap only what the browser would send**: `_fireEvent(event)` iff
  `event.isFromClient`, `_setValue(v, fromClient)` iff `fromClient`. Karibu's own helpers decide one
  by one, since `AllFinishedEvent` is built with `fromClient = false` yet production fires it from the
  `all-finished` DOM event (`UploadManager`, 25.4).

First pass at the audit, every caller of the four primitives:

| Wrap | Don't wrap |
|---|---|
| `_click()`, `_fireDomEvent()`, `_fireDomClickEvent()`, `_fireShortcut()` | Upload's `StartedEvent`, `SucceededEvent`, `FailedEvent`, `FinishedEvent`: fired from the upload request, not an RPC |
| `_setValue(fromClient = true)`, `_value =`, `_fireValueChange(fromClient = true)`, `selectByLabel` | `_setValue(fromClient = false)` |
| ConfirmDialog `_fireConfirm` / `_fireCancel` / `_fireReject` | |
| Grid `_clickItem`, `_doubleClickItem`, `_fireColumnResizedEvent`; GridPro `_fireCellEditStartedEvent` | |
| menus: `MenuItem._click`, `HasMenuItems._click*`, `GridMenuItem._click`, the before-open and `closed` events | |
| `_login`, `_forgotPassword`, `MessageInput._submit`, `_fireCustomValueSet` | |
| `RouterLink._click()` / `click()`, `Anchor._click()` / `click()`, `SideNavItem._click()` | |
| Upload's `AllFinishedEvent` | |

The new upload API's `UploadStartEvent` / `UploadCompleteEvent` still need checking (`Q_upload_events`).

## Exceptions

`runUntilPark` hands a failure to the session `ErrorHandler`, and Vaadin's default one only logs, so
the test would pass. Karibu swaps the handler around the interceptor, as `runUIQueue` does, and
rethrows at the test's line: the **original** throwable, so `assertThrows<X> { _click() }` keeps
working. A failure after the first park surfaces in a drain, where `runUIQueue` already fails the
roundtrip.

## Reload and session close inside a listener

The drain half shipped ahead of this idea (`D_reload_after_drain`): a `Page.reload()` or
`VaadinSession.close()` requested while `runUIQueue` drains is recorded on the session (`AfterDrain`
in `MockVaadin.kt`) and carried out on the test thread once the drain ends, which covers a UI fiber
resumed in a drain.

Left for this idea: a listener that reloads or closes the session *during* an invocation, before its
first park. In a fiber that breaks the same way (`createUI()` calls `clientRoundtrip()`, which a UI
fiber can't, and the new UI lands in the fiber thread's ThreadLocals). Once invocations exist,
`requestReload` and `afterSessionClose` defer to the invocation's end the same way: generalize
`AfterDrain` to "after the response", installed by both the drain and the invocation wrapper. It
also changes today's semantics, where code after `page.reload()` in a listener runs against the new
UI; production runs it against the old one. Changelog note.

## Navigation from `setup()` and `MockBrowser.reload()`

Leaning yes: the navigation counts as an invocation, provided production sends it as one
(`Q_first_navigation_rpc`). Only the navigate (`MockVaadin.createUI`, after the roundtrip) is wrapped:
creating the UI, the UI init listeners and the roundtrip that fetches the client details belong to
the initial request, and that roundtrip couldn't run inside a fiber anyway. If the first navigation
parks, `setup()` returns with the dialog open and the route not yet entered, which is what the user
would see. `KaribuConfig.initDefaultRoute = false` is the escape hatch for the first navigation
(it skips it altogether); a reload always navigates back.

## Testing it in the battery

A fake interceptor in `karibu-testing-v10:tests` that runs the body on another thread, handing it
the session lock through `lockInstance` (not `session.unlock()`, which drains) and setting its
`CurrentInstance`s, as a UI fiber does. Then the battery catches anything that silently relies on the
test thread, without depending on vaadin-blocking-dialogs. Tests that set the field put it back
(the `KaribuConfig` invariant).

## Open questions

- **`Q_first_navigation_rpc`**: is the first navigation a `ui-navigate` RPC in Flow 25, or done inside
  the init request? BlockingListeners special-cases `ui-navigate` (`isClientRouterNavigation`), so
  later router navigations are RPCs. If the first isn't, wrapping it lets a test pass where production
  fails. Answer goes to an `R_`.
- **`Q_upload_events`**: which of the new upload API's events are fired from an RPC, which from the
  upload request.
- **`Q_error_handler`**: always swap the `ErrorHandler`, or only when a non-default interceptor is
  set? Always is today's behaviour (a listener's exception escapes `_click()`), but an app listener
  that hands an error to its own handler on purpose would then fail the test.
- **`Q_invocation_context`**: what exactly `ClientInvocation` carries; whether it is a sealed type per
  kind (DOM event, component event, value change, navigation, explicit).
- **`Q_deferred_reload_point`**: does the deferred reload run after the interceptor returns (so at a
  park, with the fiber still parked on the old UI) or only after the listener truly ends? Production
  reloads after the response, i.e. at the park.

## Graduation

- why a hook and not the RPC path, why one field and not a list → `D_` entries; the deferral during
  an invocation → extend `D_reload_after_drain`
- the invocation flow (checks, wrap, guard, deferred reload) → `design/architecture.md`
- `Q_first_navigation_rpc`'s and `Q_upload_events`' answers → `R_` entries
- what the field does → KDoc on `KaribuConfig.clientInvocationInterceptor`
- how to install `runUntilPark` → README; vaadin-blocking-dialogs' README links to it
