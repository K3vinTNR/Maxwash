package org.umn.maxwash.data

import java.time.Instant
import java.time.LocalTime
import kotlin.math.roundToInt

enum class CollectionMethod(val label: String) { PICKUP("Jemput ke Lokasi"), DROP_OFF("Antar Mandiri") }
enum class PaymentMethod(val label: String) {
    QRIS("QRIS Universal"), VIRTUAL_ACCOUNT("Transfer Virtual Account"),
    /** No longer offered. Kept so receipts from earlier orders can still be read. */
    AT_OUTLET("Bayar di Outlet");

    companion object { val available = listOf(QRIS, VIRTUAL_ACCOUNT) }
}

/** Checkout choices; an order is saved only after the prototype payment is submitted. */
data class CheckoutDraft(
    val address: String = "",
    val addressNotes: String = "",
    val outletId: String = "",
    val collection: CollectionMethod = CollectionMethod.PICKUP,
    val pickupDay: Int = 1,
    val pickupSlot: String = "09:00–11:00",
    val serviceId: String = "",
    val weightInput: String = "",
    val fragrance: String = "",
    val hypoallergenic: Boolean = false,
    val clothingNotes: String = "",
    val promoCode: String = "",
    val payment: PaymentMethod = PaymentMethod.QRIS,
    val pickupPoint: MapPoint? = null,
    val pickupFromDevice: Boolean = false
) {
    val weightKg: Double? get() = weightInput.replace(',', '.').toDoubleOrNull()
        ?.takeIf { it.isFinite() && it > 0 && it <= 100 }
    val locationReady get() = collection == CollectionMethod.PICKUP && outletId.isNotBlank() && address.isNotBlank()

    fun pickupWindow(now: Long): PickupWindow = pickupWindowFor(pickupDay, pickupSlot, now)

    /** Refresh profile defaults while keeping a location edited for this pickup. */
    fun syncProfileLocation(previousAddress: String, previousNotes: String,
        profileAddress: String, profileNotes: String): CheckoutDraft {
        val nextAddress = if (address.isBlank() || address == previousAddress) profileAddress else address
        return copy(address = nextAddress,
            addressNotes = if (addressNotes == previousNotes) profileNotes else addressNotes,
            pickupPoint = pickupPoint.takeIf { nextAddress == address },
            pickupFromDevice = pickupFromDevice && nextAddress == address)
    }

    fun quote(service: LaundryService?): CheckoutQuote {
        val subtotal = if (service != null) ((weightKg ?: 0.0) * service.pricePerKg).roundToInt() else 0
        val detergent = if (hypoallergenic && subtotal > 0) 2000 else 0
        val discount = if (promoCode.trim().equals("NEWCLEAN5K", true)) minOf(5000, subtotal + detergent) else 0
        return CheckoutQuote(subtotal, detergent, discount)
    }
}

val PICKUP_SLOTS = listOf("09:00–11:00", "13:00–14:00", "16:00–18:00")
data class PickupWindow(val startsAt: Long, val endsAt: Long)

internal fun pickupWindowFor(day: Int, slot: String, now: Long): PickupWindow {
    require(day in 1..2 && slot in PICKUP_SLOTS) { "Jadwal penjemputan tidak tersedia." }
    val zone = LocalTimeFormat.zone
    val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(day.toLong())
    val (start, end) = slot.split("–").map(LocalTime::parse)
    return PickupWindow(date.atTime(start).atZone(zone).toInstant().toEpochMilli(),
        date.atTime(end).atZone(zone).toInstant().toEpochMilli())
}

data class CheckoutQuote(val subtotal: Int, val detergent: Int, val discount: Int) {
    val total get() = subtotal + detergent - discount
}

/** Customer-facing name. Only the original English catalog names are translated, so later renames still show. */
internal fun serviceLabel(name: String): String = when (name) {
    "Wash & Fold" -> "Cuci Kering Lipat"
    "Wash & Iron" -> "Cuci Komplit Reguler"
    "Express Laundry" -> "Cuci Kilat Express"
    "Iron Only" -> "Setrika Uap Premium"
    else -> name
}

val LaundryService.checkoutName: String get() = serviceLabel(name)
