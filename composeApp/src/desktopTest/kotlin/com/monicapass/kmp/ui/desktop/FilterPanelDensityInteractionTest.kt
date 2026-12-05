package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.FilterMenuList
import com.monicapass.kmp.ui.components.FilterMenuPanel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalLayoutApi::class)
class FilterPanelDensityInteractionTest {
    @Test fun fractionalDesktopScaleDoesNotLeaveHalfTheFilterPanelEmpty() {
        for (density in listOf(1f, 1.25f, 1.5f, 1.75f)) {
            runDesktopComposeUiTest(width = 1200, height = 1000) {
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(density, 1f)) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) {
                            MonicaTheme(VaultThemeMode.LIGHT, reduceAnimations = true) {
                                FilterMenuPanel(300.dp, "density-panel", listOf("quick"), false,
                                    "density-section-", "density-close", {}) { _, _ ->
                                    FilterMenuList {
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            ExpressiveFilterChip(false, {}, { Text("Favorites") }, Modifier.testTag("density-first"))
                                            ExpressiveFilterChip(false, {}, { Text("Uncategorized") }, Modifier.testTag("density-second"))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                val panel = onNodeWithTag("density-panel").getUnclippedBoundsInRoot()
                val first = onNodeWithTag("density-first").getUnclippedBoundsInRoot()
                val second = onNodeWithTag("density-second").getUnclippedBoundsInRoot()
                assertEquals(first.top, second.top,
                    "At desktop scale $density, two short quick filters must share the available row")
                assertTrue(first.right <= second.left && second.right <= panel.right,
                    "At desktop scale $density, adjacent filters must not overlap or escape the panel")
            }
        }
    }
}
