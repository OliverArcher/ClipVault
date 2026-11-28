package com.oliverarcher.clipvault.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteDeletionLedgerTest {

    @Test
    fun encodeAndDecode_roundTripsEntries() {
        val ledger = RemoteDeletionLedger()
            .recordDeletion("0123456789ABCDEF", "20261128_100000_0123456789abcdef.jpg", 5000L)
            .recordDeletion(null, "legacy_photo.png", 6000L)

        val decoded = RemoteDeletionLedger.decode(RemoteDeletionLedger.encode(ledger))
        val entry1 = decoded.find("0123456789abcdef", "20261128_100000_0123456789abcdef.jpg")
        assertNotNull(entry1)
        assertEquals(5000L, entry1!!.deletedAt)

        val entry2 = decoded.find(null, "legacy_photo.png")
        assertNotNull(entry2)
        assertEquals(6000L, entry2!!.deletedAt)
    }

    @Test
    fun isDeletedAt_respectsTimestampForReimportedImages() {
        val ledger = RemoteDeletionLedger()
            .recordDeletion("abcdef0123456789", "20261128_100000_abcdef0123456789.jpg", 5000L)

        // 删除前收藏的旧副本应被清理
        assertTrue(ledger.isDeletedAt("abcdef0123456789", "20261128_100000_abcdef0123456789.jpg", collectedAt = 4000L))
        assertTrue(ledger.isDeletedAt("abcdef0123456789", "20261128_100000_abcdef0123456789.jpg", collectedAt = 5000L))

        // 删除后用户重新收藏的同一张图应保留
        assertFalse(ledger.isDeletedAt("abcdef0123456789", "20261128_100000_abcdef0123456789.jpg", collectedAt = 6000L))
    }

    @Test
    fun remove_clearsLedgerEntryOnReimport() {
        val ledger = RemoteDeletionLedger()
            .recordDeletion("abcdef0123456789", "20261128_100000_abcdef0123456789.jpg", 5000L)
        val entry = ledger.find("abcdef0123456789", "20261128_100000_abcdef0123456789.jpg")!!
        val cleared = ledger.remove(entry)
        assertNull(cleared.find("abcdef0123456789", "20261128_100000_abcdef0123456789.jpg"))
    }
}
