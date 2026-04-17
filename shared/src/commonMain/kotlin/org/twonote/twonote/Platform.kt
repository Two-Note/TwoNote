package org.twonote.twonote

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform