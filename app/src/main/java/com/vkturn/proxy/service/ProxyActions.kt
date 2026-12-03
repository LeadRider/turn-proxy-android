package com.vkturn.proxy.service

/**
 * Команды [ProxyService]. Ими же приходят внешние входы (тайл, виджет, ярлык,
 * кнопка в шторке) через [ProxyReceiver].
 */
object ProxyActions {
    const val START = "com.vkturn.proxy.START_PROXY"
    const val STOP = "com.vkturn.proxy.STOP_PROXY"
}
