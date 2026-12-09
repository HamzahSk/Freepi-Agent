package com.moviro.app.data.scrape

import okio.Buffer

internal fun mp4Fixture(
    fragmented: Boolean = false,
    initialization: Boolean = true,
    media: Boolean = true,
): Buffer = Buffer().apply {
    writeInt(20).writeUtf8(if (initialization) "ftyp" else "styp").writeUtf8("isom").writeInt(0).writeUtf8("isom")
    if (initialization) writeInt(16).writeUtf8("moov").writeInt(8).writeUtf8(if (fragmented) "mvex" else "free")
    if (media) {
        if (fragmented) writeInt(24).writeUtf8("moof").writeInt(16).writeUtf8("mfhd").writeInt(0).writeInt(1)
        writeInt(9).writeUtf8("mdat").writeByte(0)
    }
}
