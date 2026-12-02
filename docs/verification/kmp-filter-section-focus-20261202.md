# Filter menu section focus

The Passwords and Vault menus show hover and keyboard focus on the disclosure arrow. Clicking anywhere on a heading toggles the section.

All 23 desktop menu tests passed. The new dark-mode Chinese regression compares idle, hover and keyboard-focus pixels in the production menu. It checks that feedback stays beside the arrow, Tab reaches the folder header, Enter collapses it, and a click near the label expands it again. The hover and focus screenshots were reviewed.

Windows packaging and Android debug Kotlin compilation passed. The packaged desktop JAR matched the test build, and the Windows application opened successfully.
