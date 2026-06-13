package com.veryschool.shared.util

actual fun currentTimeMillis(): Long = System.currentTimeMillis()
actual fun generateUUID(): String = java.util.UUID.randomUUID().toString()
actual fun getPlatformName(): String = "Android"
