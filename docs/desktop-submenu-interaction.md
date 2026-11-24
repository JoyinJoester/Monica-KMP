# Desktop submenu pointer intent

User requirement, 2026-11-18. Current KMP menus are single-level. Apply this contract when a real cascading submenu is introduced; it does not introduce a new menu hierarchy by itself.

Keep the current submenu open while the pointer moves toward it through the triangle between the pointer's departure point from the active parent row and the submenu's near top/bottom corners. Passing over a sibling row on that diagonal route must not immediately replace the open branch.

Inside that triangle, a pointer that stops over a different parent row must remain there for **more than 1.2 seconds** before that row becomes active. The timer measures stationary dwell, not time since entering the triangle. Continued movement toward the child keeps the current branch; entering the child cancels the pending sibling change. A different pending row or renewed meaningful movement restarts the dwell measurement. Outside the triangle, ordinary same-level row selection applies. Returning to the active row cancels the pending change.

If the submenu opens to the left because of the screen edge, mirror the direction and triangle. Use actual placed bounds and the current pointer path. Menu dismissal, layout changes, request replacement, disabled rows or invalid targets cancel the pending timer. Each open level owns its pending hover state; no timer may reopen a dismissed menu or invoke an action.

Mouse click and keyboard selection are explicit intent and are not delayed by pointer dwell. Right/Left open or close the appropriate child, arrow keys move within the current level, and Escape closes the deepest open branch first. Hover changes the active branch only; activating a command still requires an explicit click or keyboard action.

Acceptance for a future cascading menu must exercise a diagonal path across a sibling row, continuous rightward movement for longer than 1.2 seconds, stationary dwell at 1.2 seconds and beyond, leaving the triangle, entering the child, cancelling on close/replacement, left-opening menus, and keyboard/click override. A stopped pointer should switch a sibling after the dwell; a continuously moving pointer must not be switched merely because an entry timer expired.
