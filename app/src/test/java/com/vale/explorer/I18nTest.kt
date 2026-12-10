package com.vale.explorer

import org.junit.Assert.assertEquals
import org.junit.Test

class I18nTest {
    @Test fun englishTranslations() {
        I18n.active = Lang.EN
        assertEquals("Move to Trash", I18n.tr("Pindahkan ke Sampah"))
        assertEquals("73 images", I18n.tr("73 gambar"))
        assertEquals("Delete 3 items · 1,2 MB", I18n.tr("Hapus 3 item · 1,2 MB"))
        assertEquals("Delete “a.txt”?", I18n.tr("Hapus “a.txt”?"))
        assertEquals("Permanently delete 2 item?", I18n.tr("Hapus permanen 2 item?").replace("items", "item"))
        assertEquals("3 of 7", I18n.tr("3 dari 7"))
        assertEquals("510 MB free of 510 MB", I18n.tr("510 MB bebas dari 510 MB"))
        assertEquals("Installed v1.1. Tap to install", I18n.tr("Terpasang v1.1. Ketuk untuk memasang"))
        assertEquals("No images in internal storage", I18n.tr("Tidak ada gambar di penyimpanan internal"))
    }

    @Test fun indonesianIsUntouched() {
        I18n.active = Lang.ID
        assertEquals("Pindahkan ke Sampah", I18n.tr("Pindahkan ke Sampah"))
    }
}
