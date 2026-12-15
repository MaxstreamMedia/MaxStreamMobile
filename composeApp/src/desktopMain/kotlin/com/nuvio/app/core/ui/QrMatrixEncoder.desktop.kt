package com.nuvio.app.core.ui

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

internal actual fun encodeQrMatrix(content: String): List<BooleanArray> = runCatching {
    val matrix = QRCodeWriter().encode(
        content,
        BarcodeFormat.QR_CODE,
        0,
        0,
        mapOf(
            EncodeHintType.MARGIN to 0,
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.H,
        ),
    )
    List(matrix.height) { y ->
        BooleanArray(matrix.width) { x -> matrix.get(x, y) }
    }
}.getOrDefault(emptyList())
