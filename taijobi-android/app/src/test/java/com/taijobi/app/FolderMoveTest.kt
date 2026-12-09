package com.taijobi.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FolderMoveTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun movesTheOldFolderInOneRenameAndKeepsDates() {
        val root = tmp.newFolder("Eigenheim")
        val note = File(root, "Taijobi/words/de/Herz.md").apply { parentFile!!.mkdirs(); writeText("---\ntitle: Herz\n---\n") }
        File(root, "Taijobi/README.md").writeText("# Taijobi\n")
        note.setLastModified(1_765_100_000_000)

        assertEquals(Folder.Moved.MOVED, Folder.moveOld(root))
        assertFalse(File(root, "Taijobi").exists())
        val moved = File(root, "Apps/taijobi/words/de/Herz.md")
        assertTrue(moved.isFile)
        assertEquals(1_765_100_000_000, moved.lastModified())
        assertTrue(File(root, "Apps/taijobi/README.md").isFile)
        // Second start: nothing left to move.
        assertEquals(Folder.Moved.NOTHING, Folder.moveOld(root))
    }

    @Test fun leavesBothAloneWhenTheNewFolderIsAlreadyThere() {
        val root = tmp.newFolder("Eigenheim")
        File(root, "Taijobi/words").mkdirs()
        File(root, "Apps/taijobi/words").mkdirs()
        assertEquals(Folder.Moved.BOTH, Folder.moveOld(root))
        assertTrue(File(root, "Taijobi/words").isDirectory)
    }

    @Test fun nothingToMove() {
        assertEquals(Folder.Moved.NOTHING, Folder.moveOld(tmp.newFolder("Eigenheim")))
    }
}
