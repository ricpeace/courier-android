package com.ricmakepeace.courier.data

private val SPACES = Regex("\\s+")

/**
 * Each run of whitespace (spaces, tabs, line breaks) as one space. Doesn't trim: some callers trim
 * quotes and spaces together, and trimming first would also drop characters such as a no-break
 * space that they keep.
 */
internal fun String.squashSpaces(): String = replace(SPACES, " ")
