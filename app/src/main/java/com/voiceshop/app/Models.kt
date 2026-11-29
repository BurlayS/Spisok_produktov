package com.voiceshop.app

data class ProductItem(
    val id: Long = System.nanoTime(),
    val name: String,
    val isBought: Boolean = false
)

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
