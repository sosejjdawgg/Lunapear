package com.lunapear.app

/** IDs the Luna controller reports, as listed in SDL's usb_ids.h. */
object LunaIds {
    private const val BLUETOOTH_VENDOR = 0x0171
    private const val USB_VENDOR = 0x1949
    private const val PRODUCT = 0x0419

    fun isBluetooth(vendorId: Int, productId: Int) =
        vendorId == BLUETOOTH_VENDOR && productId == PRODUCT

    fun isLuna(vendorId: Int, productId: Int) =
        isBluetooth(vendorId, productId) || (vendorId == USB_VENDOR && productId == PRODUCT)
}
