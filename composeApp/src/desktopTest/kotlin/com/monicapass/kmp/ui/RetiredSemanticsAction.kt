package com.monicapass.kmp.ui

/** New Foundation versions refuse detached nodes before dispatching their callbacks.
 * Accept that refusal only; callers still verify no exports, writes or owner changes.
 * Application callback authorization is covered separately by state/service tests.
 */
internal fun invokeRetiredSemanticsAction(action: () -> Boolean) {
    try {
        action()
    } catch (failure: IllegalStateException) {
        if (failure.message != "Cannot read CompositionLocal because the Modifier node is not currently attached.") {
            throw failure
        }
        check(failure.stackTrace.any { it.className.contains("AbstractClickableNode") && it.methodName == "playClickSound" })
    }
}
