package org.anmican.overlay.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class LayoutResourcePathTest {
    @get:Rule
    val tempDir = TemporaryFolder()

    @Test fun normalizesValidRelativePathsAndRejectsTraversalOrAbsolutePaths() {
        assertEquals(listOf("icons", "jump.svg"), LayoutResourcePath.normalizeRelativePath("icons/jump.svg"))
        assertEquals(listOf("a", "b", "c.png"), LayoutResourcePath.normalizeRelativePath("a/b/c.png"))

        assertNull(LayoutResourcePath.normalizeRelativePath(""))
        assertNull(LayoutResourcePath.normalizeRelativePath("   "))
        assertNull(LayoutResourcePath.normalizeRelativePath("/abs.png"))
        assertNull(LayoutResourcePath.normalizeRelativePath("icons/"))
        assertNull(LayoutResourcePath.normalizeRelativePath("../escape.png"))
        assertNull(LayoutResourcePath.normalizeRelativePath("icons/../secret.png"))
        assertNull(LayoutResourcePath.normalizeRelativePath("icons/./jump.svg"))
        assertNull(LayoutResourcePath.normalizeRelativePath("icons//jump.svg"))
        assertNull(LayoutResourcePath.normalizeRelativePath("icons\\jump.svg"))
        assertNull(LayoutResourcePath.normalizeRelativePath("C:/jump.svg"))
    }

    @Test fun resolvesBoundedRegularFileAndRejectsOversizedOrMissingFiles() {
        val root = tempDir.newFolder()
        val iconsDir = File(root, "icons").apply { mkdirs() }
        val icon = File(iconsDir, "jump.svg").apply { writeText("<svg/>") }

        val resolved = LayoutResourcePath.resolveRegularFileNoFollow(root, "icons/jump.svg")
        assertNotNull(resolved)
        assertEquals(icon.toPath(), resolved)
        LayoutResourcePath.openNoFollow(resolved!!).use { input ->
            assertEquals("<svg/>", input.readBytes().decodeToString())
        }

        assertNull(LayoutResourcePath.resolveRegularFileNoFollow(root, "icons/missing.svg"))
        assertNull(LayoutResourcePath.resolveRegularFileNoFollow(root, "icons"))
        assertNull(LayoutResourcePath.resolveRegularFileNoFollow(root, "icons/jump.svg", maxBytes = 2L))
    }

    @Test fun rejectsSymbolicLinksAlongPath() {
        val root = tempDir.newFolder()
        val outside = tempDir.newFile("secret.svg").apply { writeText("<svg/>") }
        val iconsDir = File(root, "icons").apply { mkdirs() }
        val linkPath = File(iconsDir, "link.svg").toPath()

        val created = try {
            Files.createSymbolicLink(linkPath, outside.toPath())
            true
        } catch (_: UnsupportedOperationException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: java.nio.file.FileSystemException) {
            false
        }
        assumeTrue("Symlink creation requires elevated privilege on this host", created)

        assertNull(LayoutResourcePath.resolveRegularFileNoFollow(root, "icons/link.svg"))
    }
}
