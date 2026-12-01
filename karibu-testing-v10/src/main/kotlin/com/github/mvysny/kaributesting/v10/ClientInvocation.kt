package com.github.mvysny.kaributesting.v10

import com.vaadin.flow.component.Component
import com.vaadin.flow.component.ComponentEvent
import com.vaadin.flow.component.ComponentUtil
import com.vaadin.flow.component.DomEvent
import com.vaadin.flow.dom.Element
import com.vaadin.flow.server.ErrorHandler
import com.vaadin.flow.server.VaadinSession

/**
 * One simulated client-to-server invocation: what the browser would send as an RPC when the user
 * acts. A [ClientInvocationInterceptor] gets one per Karibu user action:
 *
 * ```
 * button._click()               // click on Button[text='Save']
 * nameField._value = "Martin"   // value-changed on TextField[label='Name']
 * routerLink._click()           // ui-navigate on RouterLink[text='Orders']
 * ```
 *
 * @property element the element the user acted on.
 * @property name the DOM event the browser would send, such as `click`, `keydown`, `value-changed`
 * or `ui-navigate`; for a component event with no `@DomEvent`, its class's simple name.
 */
public class ClientInvocation(public val element: Element, public val name: String) {
    /**
     * The component of [element], or of its nearest ancestor that has one.
     */
    public val component: Component?
        get() = ComponentUtil.findParentComponent(element).orElse(null)

    override fun toString(): String = "$name on ${component?.toPrettyString() ?: element.tag}"
}

/**
 * Runs around every simulated client-to-server invocation: [_click], [_setValue], a grid item
 * click, a router link click and so on. Set it once for the test suite, e.g. to run each action
 * as a UI fiber of vaadin-blocking-dialogs, as its listeners jar does in production:
 *
 * ```
 * KaribuConfig.clientInvocationInterceptor = ClientInvocationInterceptor { _, proceed -> UIFibers.runUntilPark(proceed) }
 * ```
 *
 * Karibu's own checks, such as a disabled button, fail before the interceptor runs. A
 * [com.vaadin.flow.component.page.Page.reload] or [VaadinSession.close] that the action calls
 * happens once the interceptor returns, as a browser reloads only once the response is out.
 * One user action is one invocation: Karibu helpers that the action calls run inline, unwrapped.
 * The test's own calls into the app, such as `UI.navigate()`, pass through no Karibu helper; run
 * them with [MockVaadin.runAsClientInvocation].
 *
 * Call the helpers on the test's thread, the one that ran [MockVaadin.setup], and let the
 * interceptor move the action elsewhere. A helper called on another thread, such as inside a
 * hand-made `UIFibers.runUntilPark { button._click() }`, is no invocation: it runs the action as
 * is, and a reload or session close that the action requests happens at once on that thread,
 * which Karibu doesn't support.
 *
 * Any interceptor but [DIRECT] also turns a failure that the action hands to the session's
 * [ErrorHandler] instead of throwing, as `runUntilPark` and [com.vaadin.flow.component.UI.access]
 * do, into an exception thrown from the Karibu helper. A listener that calls the `ErrorHandler`
 * on purpose then fails the test too.
 */
public fun interface ClientInvocationInterceptor {
    /**
     * Runs [proceed], the action itself, once. It may run it on another thread, provided that
     * thread holds the session lock with the UI current, and may return before it has finished,
     * as `runUntilPark` does when the action parks.
     */
    public fun intercept(invocation: ClientInvocation, proceed: Runnable)

    public companion object {
        /**
         * Runs the action as is; the default.
         */
        @JvmField
        public val DIRECT: ClientInvocationInterceptor = ClientInvocationInterceptor { _, proceed -> proceed.run() }
    }
}

/**
 * Runs [action] as one [ClientInvocation] on [element] through
 * [KaribuConfig.clientInvocationInterceptor]; call it after Karibu's own checks. [action] runs
 * inline inside another invocation, outside [MockVaadin], and on a thread other than the test's
 * while no response is in progress.
 */
internal fun clientInvocation(element: Element, name: String, action: () -> Unit) {
    val session: VaadinSession? = VaadinSession.getCurrent()
    // Only the test's thread opens a response: elsewhere, as in a UI fiber, the helper may park
    // mid-action and leave the response open while the test carries on (D_reload_after_response).
    if (session == null || !session.hasLock() || !MockVaadin.isResponding(session) && !MockVaadin.ownsSession(session)) {
        action()
        return
    }
    MockVaadin.respond(session) { response ->
        if (response.invoking) {
            action()
        } else {
            response.invoking = true
            try {
                intercept(session, ClientInvocation(element, name), action)
            } finally {
                response.invoking = false
            }
        }
    }
}

/**
 * The [ClientInvocation.name] of [event]: its `@DomEvent` name, if its class or a superclass has
 * one.
 */
internal val ComponentEvent<*>.invocationName: String
    get() {
        var clazz: Class<*>? = javaClass
        while (clazz != null && clazz != ComponentEvent::class.java) {
            val domEvent: DomEvent? = clazz.getAnnotation(DomEvent::class.java)
            if (domEvent != null) {
                return domEvent.value
            }
            clazz = clazz.superclass
        }
        return javaClass.simpleName
    }

private fun intercept(session: VaadinSession, invocation: ClientInvocation, action: () -> Unit) {
    val interceptor: ClientInvocationInterceptor = KaribuConfig.clientInvocationInterceptor
    if (interceptor === ClientInvocationInterceptor.DIRECT) {
        action()
        return
    }
    val errors: MutableList<Throwable> = mutableListOf()
    val oldErrorHandler: ErrorHandler? = session.errorHandler
    session.errorHandler = ErrorHandler { errors.add(it.throwable) }
    try {
        interceptor.intercept(invocation, Runnable(action))
    } catch (t: Throwable) {
        errors.filter { it !== t }.forEach { t.addSuppressed(it) }
        throw t
    } finally {
        session.errorHandler = oldErrorHandler
    }
    if (errors.isNotEmpty()) {
        errors.drop(1).forEach { errors[0].addSuppressed(it) }
        throw errors[0]
    }
}
