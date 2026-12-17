package ru.home.skoda.scanner.j2534

object J2534Constants {
    const val ISO15765 = 6
    const val CAN_ID_BOTH = 0x00000800
    const val FLOW_CONTROL_FILTER = 0x00000003
    const val ISO15765_FRAME_PAD = 0x00000040

    const val STATUS_NOERROR = 0x00
    const val ERR_TIMEOUT = 0x09
    const val ERR_BUFFER_EMPTY = 0x10

    const val DEFAULT_SCANMATIK_DLL =
        """C:\Program Files (x86)\Scanmatik\smj2534.dll"""

    val ERROR_NAMES = mapOf(
        0x00 to "STATUS_NOERROR",
        0x01 to "ERR_NOT_SUPPORTED",
        0x07 to "ERR_FAILED",
        0x08 to "ERR_DEVICE_NOT_CONNECTED",
        0x09 to "ERR_TIMEOUT",
        0x0A to "ERR_INVALID_MSG",
        0x10 to "ERR_BUFFER_EMPTY",
    )
}
