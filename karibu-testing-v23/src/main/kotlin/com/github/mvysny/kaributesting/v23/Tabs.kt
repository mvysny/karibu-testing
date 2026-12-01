package com.github.mvysny.kaributesting.v23

import com.github.mvysny.kaributesting.v10.MockVaadin
import com.github.mvysny.kaributesting.v10._expectEditableByUser
import com.github.mvysny.kaributools.v23.owner
import com.vaadin.flow.component.tabs.Tab

/**
 * Selects this tab, but only if the tab can be selected by the user (it is visible and enabled).
 * Runs as a [com.github.mvysny.kaributesting.v10.ClientInvocation].
 */
public fun Tab._select() {
    _expectEditableByUser()
    MockVaadin.runAsClientInvocation(owner, "selected-changed") { owner.selectedTab = this }
}
