package com.rn.library.data

/** Numeric runs compare by magnitude without overflowing Long. */
internal val naturalOrder = Comparator<String> { left, right ->
    var a = 0
    var b = 0
    var result = 0
    while (a < left.length && b < right.length && result == 0) {
        if (left[a] in '0'..'9' && right[b] in '0'..'9') {
            val startA = a
            val startB = b
            while (a < left.length && left[a] in '0'..'9') a++
            while (b < right.length && right[b] in '0'..'9') b++
            val x = left.substring(startA, a).trimStart('0').ifEmpty { "0" }
            val y = right.substring(startB, b).trimStart('0').ifEmpty { "0" }
            result = x.length.compareTo(y.length).takeIf { it != 0 } ?: x.compareTo(y)
        } else {
            result = left[a++].lowercaseChar().compareTo(right[b++].lowercaseChar())
        }
    }
    if (result != 0) result else (left.length - a).compareTo(right.length - b)
        .takeIf { it != 0 } ?: left.compareTo(right)
}

internal fun safeArchivePath(name: String): String {
    val path = name.replace('\\', '/')
    require(path.isNotBlank() && !path.startsWith('/') && ':' !in path && '\u0000' !in path &&
        path.split('/').none { it == ".." || it == "." }) { "Небезопасный путь в архиве: $name" }
    return path
}
