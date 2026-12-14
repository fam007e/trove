package com.trove.core.crypto.auth

import java.security.SecureRandom

object PasswordGenerator {
    // No 0/O or 1/l/I: the password is typed by hand into another device.
    const val ALPHABET = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun generate(length: Int = 12, random: SecureRandom = SecureRandom()): String =
        String(CharArray(length) { ALPHABET[random.nextInt(ALPHABET.length)] })
}
