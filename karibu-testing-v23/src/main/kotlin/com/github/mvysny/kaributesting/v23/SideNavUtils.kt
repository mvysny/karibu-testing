package com.github.mvysny.kaributesting.v23

import com.github.mvysny.kaributesting.v10.MockVaadin
import com.github.mvysny.kaributesting.v10._expectEditableByUser
import com.vaadin.flow.component.UI
import com.github.mvysny.kaributools.navigateTo
import com.vaadin.flow.component.sidenav.SideNavItem
import com.vaadin.flow.router.NavigationTrigger

/**
 * Clicks this item, but only if it's enabled. The effect is that it navigates to the underlying
 * view or [SideNavItem.getPath], as a [com.github.mvysny.kaributesting.v10.ClientInvocation].
 */
public fun SideNavItem._click(trigger: NavigationTrigger = NavigationTrigger.CLIENT_SIDE) {
    _expectEditableByUser()
    MockVaadin.runAsClientInvocation(this, UI.BrowserNavigateEvent.EVENT_NAME) { navigateTo(path, trigger) }
}
