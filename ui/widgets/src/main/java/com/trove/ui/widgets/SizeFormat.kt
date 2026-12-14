package com.trove.ui.widgets

import java.util.Locale

/**
 * Human-readable byte count (binary units). Pure so it can be unit tested.
 *
 * Remote servers report whatever they like, so negative and absurdly large values must not
 * crash a row draw: the unit index is clamped and the result is computed by integer shifts
 * (no floating-point log10 rounding at 1024^n boundaries).
 */
internal fun formatByteSize(size: Long): String {
    if (size <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB", "EB")
    val group = ((63 - java.lang.Long.numberOfLeadingZeros(size)) / 10).coerceAtMost(units.size - 1)
    val value = size.toDouble() / (1L shl (group * 10))
    return String.format(Locale.US, "%.1f %s", value, units[group])
}
