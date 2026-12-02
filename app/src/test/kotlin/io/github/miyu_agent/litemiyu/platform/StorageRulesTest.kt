package io.github.miyu_agent.litemiyu.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StorageRulesTest {
    @Test
    fun whichPermissionEachVersionNeeds() {
        assertEquals(StorageGrant.RUNTIME, StorageGrant.forSdk(24))
        assertEquals(StorageGrant.RUNTIME, StorageGrant.forSdk(29))
        assertEquals(StorageGrant.ALL_FILES, StorageGrant.forSdk(30))
        assertEquals(StorageGrant.ALL_FILES, StorageGrant.forSdk(37))
    }

    @Test
    fun sharedRootFromTheAppDirOnSharedStorage() {
        assertEquals(
            "/storage/emulated/0",
            StorageRules.rootFromAppDir(File("/storage/emulated/0/Android/data/io.github.x/files"))!!.path,
        )
        assertNull(StorageRules.rootFromAppDir(File("/data/data/io.github.x/files")))
    }
}
