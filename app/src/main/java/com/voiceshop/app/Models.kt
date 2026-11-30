package com.voiceshop.app

data class ProductItem(
    val id: Long = System.nanoTime(),
    val name: String,
    val isBought: Boolean = false,
    val status: Int = 0 // 0 = купить, 1 = куплено, 2 = нету/нема
) {
    val currentStatus: Int
        get() = if (status != 0) status else if (isBought) 1 else 0
}

enum class ListenMode {
    IDLE,               // Выключено
    WAITING_COMMAND,    // Режим "Голосовая команда" (ждём "Запиши")
    RECORDING           // Режим "Запись" (диктовка продуктов)
}

enum class AppLanguage(val code: String, val label: String) {
    UK("uk-UA", "UA"),
    RU("ru-RU", "RU"),
    EN("en-US", "EN")
}
