package com.monicapass.kmp.platform

import java.awt.Dimension
import java.awt.Point
import java.awt.Rectangle
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopPopupPlacementTest {
    private val screen = DesktopPopupDisplay(Rectangle(0, 0, 1920, 1080), Rectangle(0, 0, 1920, 1040))
    private val menuSize = Dimension(208, 176)

    @Test fun windowsTrayPhysicalPixelsConvertBeforePopupPlacementAt150Percent() {
        val scaled = DesktopPopupDisplay(Rectangle(0, 0, 1707, 1067), Rectangle(0, 0, 1707, 1019),
            Rectangle(0, 0, 2560, 1600), 1.5, 1.5)
        val physical = Point(1952, 1353)
        val anchor = desktopTrayPointInAwtCoordinates(physical, listOf(scaled))
        assertEquals(Point(1301, 902), anchor)
        assertEquals(Rectangle(1197, 718, 208, 176), place(anchor, displays = listOf(scaled)))
        assertEquals(Point(1952, 1353), physical)
    }

    @Test fun mixedDpiConversionUsesPhysicalMonitorOriginsForNegativeAndPositiveScreens() {
        val left = DesktopPopupDisplay(Rectangle(-2560, -200, 1707, 1067), Rectangle(-2560, -200, 1707, 1019),
            Rectangle(-2560, -200, 2560, 1600), 1.5, 1.5)
        val right = DesktopPopupDisplay(Rectangle(1920, 0, 1280, 720), Rectangle(1920, 0, 1280, 696),
            Rectangle(1920, 0, 2560, 1440), 2.0, 2.0)
        val screens = listOf(screen, left, right)
        assertEquals(Point(-2260, 400), desktopTrayPointInAwtCoordinates(Point(-2110, 700), screens))
        assertEquals(Point(2120, 300), desktopTrayPointInAwtCoordinates(Point(2320, 600), screens))
        assertEquals(Point(1000, 600), desktopTrayPointInAwtCoordinates(Point(1000, 600), screens))
    }

    @Test fun unavailableOrInvalidDpiMappingPreservesTheEventPoint() {
        val point = Point(300, 200)
        val invalid = DesktopPopupDisplay(screen.bounds, screen.workArea, screen.bounds, Double.NaN, 0.0)
        assertEquals(point, desktopTrayPointInAwtCoordinates(point, listOf(invalid)))
        assertEquals(point, desktopTrayPointInAwtCoordinates(point, emptyList()))
    }

    @Test fun dpiRoundingAtPhysicalEdgesCannotSelectTheOwnerMonitorInstead() {
        val right = DesktopPopupDisplay(Rectangle(1920, 0, 1280, 720), Rectangle(1920, 0, 1280, 696),
            Rectangle(1920, 0, 2560, 1440), 2.0, 2.0)
        val screens = listOf(screen, right)
        for (point in listOf(Point(1920, 0), Point(4479, 0), Point(1920, 1439), Point(4479, 1439))) {
            val anchor = desktopTrayPointInAwtCoordinates(point, screens)
            assertTrue(right.bounds.contains(anchor), "$point -> $anchor")
            val menu = place(anchor, displays = screens, fallback = Rectangle(100, 100, 800, 600))
            assertTrue(right.workArea.contains(menu), "$point -> $menu")
        }
        assertEquals(Point(3199, 719), desktopTrayPointInAwtCoordinates(Point(4479, 1439), screens))
    }

    @Test fun menuFollowsTheClickedIconInTheOverflowPanel() {
        val first = place(Point(1400, 900))
        val second = place(Point(1550, 900))
        assertEquals(Rectangle(1296, 716, 208, 176), first)
        assertEquals(150, second.x - first.x)
        assertEquals(first.y, second.y)
    }

    @Test fun taskbarAnchorSelectsItsMonitorEvenOutsideTheWorkArea() {
        val second = DesktopPopupDisplay(Rectangle(1920, 0, 1920, 1080), Rectangle(1920, 0, 1920, 1040))
        val result = place(Point(3400, 1060), displays = listOf(screen, second), fallback = Rectangle(100, 100, 800, 600))
        assertEquals(Rectangle(3296, 856, 208, 176), result)
        assertTrue(second.workArea.contains(result))
    }

    @Test fun topTaskbarOpensBelowTheAnchor() {
        val top = DesktopPopupDisplay(Rectangle(0, 0, 1920, 1080), Rectangle(0, 40, 1920, 1040))
        assertEquals(Rectangle(896, 48, 208, 176), place(Point(1000, 20), displays = listOf(top)))
    }

    @Test fun sideTaskbarsKeepMenusInsideTheWorkArea() {
        val left = DesktopPopupDisplay(Rectangle(0, 0, 1920, 1080), Rectangle(48, 0, 1872, 1080))
        val right = DesktopPopupDisplay(Rectangle(0, 0, 1920, 1080), Rectangle(0, 0, 1872, 1080))
        assertEquals(Rectangle(56, 316, 208, 176), place(Point(24, 500), displays = listOf(left)))
        assertEquals(Rectangle(1656, 316, 208, 176), place(Point(1896, 500), displays = listOf(right)))
    }

    @Test fun monitorsWithNegativeCoordinatesRemainIndependent() {
        val left = DesktopPopupDisplay(Rectangle(-1920, 0, 1920, 1080), Rectangle(-1920, 0, 1920, 1040))
        val top = DesktopPopupDisplay(Rectangle(0, -1080, 1920, 1080), Rectangle(0, -1080, 1920, 1040))
        assertEquals(Rectangle(-704, 716, 208, 176), place(Point(-600, 900), displays = listOf(screen, left)))
        assertEquals(Rectangle(896, -384, 208, 176), place(Point(1000, -200), displays = listOf(screen, top)))
    }

    @Test fun scaledPickersAndMenusFitEveryEdgeOfSmallWorkAreas() {
        val small = DesktopPopupDisplay(Rectangle(-640, -480, 640, 480), Rectangle(-600, -440, 600, 400))
        for (size in listOf(menuSize, Dimension(416, 352), Dimension(440, 720), Dimension(880, 1440))) {
            for (anchor in listOf(Point(-640, -480), Point(-1, -480), Point(-640, -1), Point(-1, -1), Point(-320, -240))) {
                val result = place(anchor, size, listOf(small))
                assertTrue(Rectangle(-592, -432, 584, 384).contains(result), "$anchor / $size -> $result")
                assertTrue(result.width > 0 && result.height > 0)
            }
        }
    }

    @Test fun absentPointerUsesTheOwnerWindowOnItsMonitor() {
        val left = DesktopPopupDisplay(Rectangle(-1920, 0, 1920, 1080), Rectangle(-1920, 0, 1920, 1040))
        assertEquals(Rectangle(-1304, 316, 208, 176), place(null, displays = listOf(screen, left),
            fallback = Rectangle(-1600, 200, 800, 600)))
    }

    @Test fun unavailableOrInvalidDisplaysHaveABoundedFallback() {
        val invalid = DesktopPopupDisplay(Rectangle(0, 0, 100, 100), Rectangle(200, 200, 10, 10))
        assertEquals(Rectangle(296, 116, 208, 176), place(null, displays = listOf(invalid)))
        assertEquals(Rectangle(8, 8, 784, 584), place(Point(5000, 5000), Dimension(2000, 2000), emptyList()))
    }

    @Test fun tinyAndPartiallyIntersectingWorkAreasDoNotCreateInvalidBounds() {
        val tiny = DesktopPopupDisplay(Rectangle(0, 0, 10, 10), Rectangle(9, 9, 100, 100))
        assertEquals(Rectangle(9, 9, 1, 1), place(Point(0, 0), displays = listOf(tiny)))
        assertEquals(Rectangle(400, 291, 1, 1), place(null, Dimension(0, -1), emptyList()))
    }

    @Test fun placementDoesNotMutateCallerOwnedGeometry() {
        val point = Point(1400, 900)
        val size = Dimension(menuSize)
        val fallback = Rectangle(100, 100, 800, 600)
        val bounds = Rectangle(screen.bounds)
        val area = Rectangle(screen.workArea)
        place(point, size, fallback = fallback)
        assertEquals(Point(1400, 900), point)
        assertEquals(menuSize, size)
        assertEquals(Rectangle(100, 100, 800, 600), fallback)
        assertEquals(bounds, screen.bounds)
        assertEquals(area, screen.workArea)
    }

    @Test fun fixedFillStaysInTheBottomRightOfTheInvokingMonitor() {
        val size = Dimension(440, 720)
        assertEquals(Rectangle(1472, 312, 440, 720), desktopFillPickerBounds(DesktopFillPlacement.FIXED,
            Point(500, 200), size, listOf(screen), Point(10, 10)))
        val left = DesktopPopupDisplay(Rectangle(-1920, 0, 1920, 1080), Rectangle(-1920, 40, 1920, 1040))
        assertEquals(Rectangle(-448, 352, 440, 720), desktopFillPickerBounds(DesktopFillPlacement.FIXED,
            Point(-500, 200), size, listOf(screen, left)))
    }

    @Test fun floatingFillRestoresItsMonitorAndClampsPositionAndOversizedContent() {
        val left = DesktopPopupDisplay(Rectangle(-1920, 0, 1920, 1080), Rectangle(-1920, 0, 1920, 1040))
        assertEquals(Rectangle(-1700, 100, 440, 720), desktopFillPickerBounds(DesktopFillPlacement.FLOATING,
            Point(500, 200), Dimension(440, 720), listOf(screen, left), Point(-1700, 100)))
        assertEquals(Rectangle(8, 8, 1904, 1024), desktopFillPickerBounds(DesktopFillPlacement.FLOATING,
            Point(500, 200), Dimension(5000, 5000), listOf(screen), Point(99999, -99999)))
    }

    private fun place(anchor: Point?, size: Dimension = menuSize,
                      displays: List<DesktopPopupDisplay> = listOf(screen), fallback: Rectangle? = null): Rectangle =
        desktopAnchoredPopupBounds(anchor, size, displays, fallback)
}
