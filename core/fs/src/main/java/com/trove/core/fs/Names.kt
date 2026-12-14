package com.trove.core.fs

/**
 * A child name is exactly one path segment. Without this check, "../x" turns
 * every "inside this folder" operation into "anywhere on the device".
 */
fun isValidChildName(name: String): Boolean =
    name.isNotEmpty() && name != "." && name != ".." && '/' !in name && '\u0000' !in name
