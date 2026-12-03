package com.vkturn.proxy.ui.util

/** Маскирует чувствительную строку (адреса, ключи) в privacy-режиме. */
fun String.redact(enabled: Boolean) = if (enabled) "••••••" else this
