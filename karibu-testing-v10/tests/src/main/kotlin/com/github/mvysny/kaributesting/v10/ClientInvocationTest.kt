package com.github.mvysny.kaributesting.v10

import com.github.mvysny.karibudsl.v10.contextMenu
import com.github.mvysny.karibudsl.v10.div
import com.github.mvysny.karibudsl.v10.item
import com.vaadin.flow.component.ComponentEvent
import com.vaadin.flow.component.DomEvent
import com.vaadin.flow.component.UI
import com.vaadin.flow.component.button.Button
import com.vaadin.flow.component.grid.Grid
import com.vaadin.flow.component.html.Div
import com.vaadin.flow.component.textfield.TextField
import com.vaadin.flow.component.upload.Upload
import com.vaadin.flow.component.upload.receivers.MemoryBuffer
import com.vaadin.flow.internal.CurrentInstance
import com.vaadin.flow.router.RouterLink
import com.vaadin.flow.server.ErrorEvent
import com.vaadin.flow.server.ErrorHandler
import com.vaadin.flow.server.VaadinSession
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.test.expect

@DomEvent("my-event")
class MyDomEvent(source: Div, fromClient: Boolean) : ComponentEvent<Div>(source, fromClient)

class MyPlainEvent(source: Div, fromClient: Boolean) : ComponentEvent<Div>(source, fromClient)

/**
 * Runs the action on another thread holding the session lock, with the test thread's current
 * instances, and hands a failure to the session's [ErrorHandler]: what a UI fiber's
 * `runUntilPark` does.
 */
val offThreadInterceptor: ClientInvocationInterceptor = ClientInvocationInterceptor { _, proceed ->
    val session: VaadinSession = VaadinSession.getCurrent()
    val lock = session.lockInstance as ReentrantLock
    val holds: Int = lock.holdCount
    val instances = CurrentInstance.getInstances()
    repeat(holds) { lock.unlock() }
    try {
        thread {
            lock.lock()
            try {
                CurrentInstance.restoreInstances(instances)
                proceed.run()
            } catch (t: Throwable) {
                session.errorHandler.error(ErrorEvent(t))
            } finally {
                CurrentInstance.clearAll()
                lock.unlock()
            }
        }.join()
    } finally {
        repeat(holds) { lock.lock() }
    }
}

/**
 * Runs [block] on another thread holding the session lock with the current UI, and waits for it.
 */
fun onAnotherThreadHoldingTheLock(session: VaadinSession = VaadinSession.getCurrent(), block: () -> Unit) {
    val lock = session.lockInstance as ReentrantLock
    val holds: Int = lock.holdCount
    val ui: UI = UI.getCurrent()
    val failure = AtomicReference<Throwable>()
    repeat(holds) { lock.unlock() }
    try {
        thread {
            lock.lock()
            try {
                CurrentInstance.setCurrent(ui)
                block()
            } catch (t: Throwable) {
                failure.set(t)
            } finally {
                CurrentInstance.clearAll()
                lock.unlock()
            }
        }.join()
    } finally {
        repeat(holds) { lock.lock() }
    }
    failure.get()?.let { throw it }
}

abstract class AbstractClientInvocationTests {
    companion object {
        lateinit var routes: Routes
        @BeforeAll @JvmStatic fun discoverRoutes() { routes = Routes().autoDiscoverViews("com.github") }
    }

    private val invocations: MutableList<String> = mutableListOf()

    @BeforeEach fun fakeVaadin() { MockVaadin.setup(routes) }
    @AfterEach fun tearDownVaadin() { MockVaadin.tearDown() }
    @AfterEach fun resetInterceptor() { KaribuConfig.clientInvocationInterceptor = ClientInvocationInterceptor.DIRECT }

    private fun recordInvocations(next: ClientInvocationInterceptor = ClientInvocationInterceptor.DIRECT) {
        KaribuConfig.clientInvocationInterceptor = ClientInvocationInterceptor { invocation, proceed ->
            invocations.add("${invocation.name} ${invocation.component?.javaClass?.simpleName}")
            next.intercept(invocation, proceed)
        }
    }

    @Nested inner class `which actions are invocations` {
        @Test fun `a click is one invocation`() {
            recordInvocations()
            val button = Button("Save").also { UI.getCurrent().add(it) }
            button._click()
            expect(listOf("click Button")) { invocations }
        }

        @Test fun `a value change is one when from the client`() {
            recordInvocations()
            val field = TextField()
            field._value = "foo"
            field._setValue("bar", fromClient = false)
            expect(listOf("value-changed TextField")) { invocations }
        }

        @Test fun `a component event is one when from the client, named by its @DomEvent`() {
            recordInvocations()
            val div = Div()
            div._fireEvent(MyDomEvent(div, true))
            div._fireEvent(MyDomEvent(div, false))
            div._fireEvent(MyPlainEvent(div, true))
            expect(listOf("my-event Div", "MyPlainEvent Div")) { invocations }
        }

        @Test fun `Karibu's own check fails before the interceptor runs`() {
            recordInvocations()
            val button = Button().apply { isEnabled = false }
            assertThrows<IllegalStateException> { button._click() }
            expect(listOf()) { invocations }
        }

        @Test fun `a context menu item click is open, click and close`() {
            var clicked = 0
            val div = UI.getCurrent().div {
                contextMenu {
                    item("click me", { clicked++ })
                }
            }
            recordInvocations()
            div._clickContextMenuItemWithCaption("click me")
            expect(1) { clicked }
            expect(listOf(
                "vaadin-context-menu-before-open Div",
                "opened-changed ContextMenu",
                "click MenuItem",
                "opened-changed ContextMenu",
                "closed ContextMenu",
            )) { invocations }
        }

        @Test fun `a grid row click is the selection and the item click`() {
            val grid = Grid<String>().apply { setItems("a", "b") }
            UI.getCurrent().add(grid)
            recordInvocations()
            grid._clickItem(0)
            expect(listOf("select Grid", "item-click Grid")) { invocations }
        }

        @Test fun `of an upload's events, only AllFinishedEvent`() {
            val upload = Upload().apply { receiver = MemoryBuffer() }
            var allFinished = 0
            upload.addAllFinishedListener { allFinished++ }
            recordInvocations()
            upload._upload("hello.txt", "text/plain", "Hello!".toByteArray())
            expect(1) { allFinished }
            expect(listOf("upload-success Upload")) { invocations }
        }

        @Test fun `a router link click is a ui-navigate`() {
            val link = RouterLink("Hello", HelloWorldView::class.java).also { UI.getCurrent().add(it) }
            recordInvocations()
            link._click()
            _get<HelloWorldView>()
            expect(listOf("ui-navigate RouterLink")) { invocations }
        }

        @Test fun `setup's first navigation is a ui-navigate`() {
            recordInvocations()
            MockVaadin.setup(routes)
            expect(listOf("ui-navigate MockedUI")) { invocations }
        }

        @Test fun `a page reload's navigation is a ui-navigate`() {
            recordInvocations()
            UI.getCurrent().page.reload()
            expect(listOf("ui-navigate MockedUI")) { invocations }
        }

        @Test fun `Karibu helpers inside runAsClientInvocation run inline`() {
            val button = Button().also { UI.getCurrent().add(it) }
            val field = TextField().also { UI.getCurrent().add(it) }
            recordInvocations()
            MockVaadin.runAsClientInvocation {
                button._click()
                field._value = "foo"
            }
            expect(listOf("runAsClientInvocation MockedUI")) { invocations }
        }

        @Test fun `outside MockVaadin an action runs directly`() {
            MockVaadin.tearDown()
            recordInvocations()
            var clicked = 0
            Button().apply { addClickListener { clicked++ } }._click()
            expect(1) { clicked }
            expect(listOf()) { invocations }
        }
    }

    @Nested inner class `the ErrorHandler` {
        private val handled: MutableList<String?> = mutableListOf()

        @BeforeEach fun recordHandledErrors() {
            VaadinSession.getCurrent().errorHandler = ErrorHandler { handled.add(it.throwable.message) }
        }

        private fun buttonHandingAnErrorToTheHandler(): Button = Button().apply {
            addClickListener { VaadinSession.getCurrent().errorHandler.error(ErrorEvent(RuntimeException("handled"))) }
        }

        @Test fun `with DIRECT, a listener's call reaches it`() {
            buttonHandingAnErrorToTheHandler()._click()
            expect(listOf<String?>("handled")) { handled }
        }

        @Test fun `with any other interceptor, a listener's call fails the test`() {
            recordInvocations()
            val ex = assertThrows<RuntimeException> { buttonHandingAnErrorToTheHandler()._click() }
            expect("handled") { ex.message }
            expect(listOf()) { handled }
        }
    }

    @Nested inner class `reload during an invocation` {
        @Test fun `code after reload() in a listener still sees the old UI`() {
            val ui = UI.getCurrent()
            var uiAfterReload: UI? = null
            val button = Button().apply {
                addClickListener {
                    UI.getCurrent().page.reload()
                    uiAfterReload = UI.getCurrent()
                }
            }
            ui.add(button)
            button._click()
            expect(ui, "the browser reloads only once the response is out") { uiAfterReload }
            expect(false) { UI.getCurrent() === ui }
            _get<WelcomeView>()
        }

        @Test fun `logout from a listener opens a new session`() {
            val session = VaadinSession.getCurrent()
            val button = Button().apply {
                addClickListener {
                    session.close()
                    UI.getCurrent().page.reload()
                }
            }
            UI.getCurrent().add(button)
            button._click()
            expect(false) { VaadinSession.getCurrent() === session }
            expect(listOf(UI.getCurrent())) { VaadinSession.getCurrent().uIs.toList() }
            _get<WelcomeView>()
        }

        @Test fun `a reload from another thread that the listener waits for`() {
            val ui = UI.getCurrent()
            val button = Button().apply { addClickListener { onAnotherThreadHoldingTheLock { ui.page.reload() } } }
            ui.add(button)
            button._click()
            expect(false) { UI.getCurrent() === ui }
            _get<WelcomeView>()
        }
    }

    @Nested inner class `on another thread, as a UI fiber` {
        @BeforeEach fun runOffThread() { KaribuConfig.clientInvocationInterceptor = offThreadInterceptor }

        @Test fun `the listener runs on the interceptor's thread`() {
            var listenerThread: Thread? = null
            val button = Button().apply { addClickListener { listenerThread = Thread.currentThread() } }
            button._click()
            expect(true) { listenerThread != null && listenerThread !== Thread.currentThread() }
        }

        @Test fun `a failure handed to the ErrorHandler is rethrown from the helper`() {
            val button = Button().apply { addClickListener { throw IOException("boom") } }
            val ex = assertThrows<IOException> { button._click() }
            expect("boom") { ex.message }
        }

        @Test fun `a value change and a navigation`() {
            val field = TextField()
            var changedTo: String? = null
            field.addValueChangeListener { changedTo = it.value }
            field._value = "foo"
            expect("foo") { changedTo }

            val link = RouterLink("Hello", HelloWorldView::class.java).also { UI.getCurrent().add(it) }
            link._click()
            _get<HelloWorldView>()
        }

        @Test fun `a listener that reloads leaves the test on the new UI`() {
            val ui = UI.getCurrent()
            val button = Button().apply { addClickListener { UI.getCurrent().page.reload() } }
            ui.add(button)
            button._click()
            expect(false) { UI.getCurrent() === ui }
            expect(true) { ui.isClosing }
            _get<WelcomeView>()
        }

        @Test fun `a listener that logs out leaves the test in a new session`() {
            val session = VaadinSession.getCurrent()
            val button = Button().apply {
                addClickListener {
                    session.close()
                    UI.getCurrent().page.reload()
                }
            }
            UI.getCurrent().add(button)
            button._click()
            expect(false) { VaadinSession.getCurrent() === session }
            _get<WelcomeView>()
        }
    }

    /**
     * A helper called on a thread other than the test's, as inside a hand-made
     * `UIFibers.runUntilPark { button._click() }`.
     */
    @Nested inner class `a helper on another thread` {
        @Test fun `is no invocation`() {
            recordInvocations()
            var clicked = 0
            val button = Button().apply { addClickListener { clicked++ } }
            UI.getCurrent().add(button)
            onAnotherThreadHoldingTheLock { button._click() }
            expect(1) { clicked }
            expect(listOf()) { invocations }
        }

        @Test fun `the test's F5 while its listener is parked reloads at once`() {
            val ui = UI.getCurrent()
            val lock = VaadinSession.getCurrent().lockInstance as ReentrantLock
            val parked = CountDownLatch(1)
            val resume = CountDownLatch(1)
            // parks as a UI fiber does: hands the lock back to the test thread until resumed
            val button = Button().apply {
                addClickListener {
                    lock.unlock()
                    parked.countDown()
                    resume.await()
                    lock.lock()
                }
            }
            ui.add(button)
            val holds: Int = lock.holdCount
            val failure = AtomicReference<Throwable>()
            repeat(holds) { lock.unlock() }
            val clicker = thread {
                lock.lock()
                try {
                    CurrentInstance.setCurrent(ui)
                    button._click()
                } catch (t: Throwable) {
                    failure.set(t)
                } finally {
                    CurrentInstance.clearAll()
                    lock.unlock()
                }
            }
            parked.await()
            repeat(holds) { lock.lock() }
            try {
                ui.page.reload()
                expect(false, "F5 is a new user action") { UI.getCurrent() === ui }
            } finally {
                repeat(holds) { lock.unlock() }
                resume.countDown()
                clicker.join()
                repeat(holds) { lock.lock() }
            }
            failure.get()?.let { throw it }
            expect(false) { UI.getCurrent() === ui }
            _get<WelcomeView>()
        }
    }
}
