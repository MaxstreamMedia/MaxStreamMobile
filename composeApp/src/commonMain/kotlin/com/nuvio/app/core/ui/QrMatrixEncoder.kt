package com.nuvio.app.core.ui

internal expect fun encodeQrMatrix(content: String): List<BooleanArray>
