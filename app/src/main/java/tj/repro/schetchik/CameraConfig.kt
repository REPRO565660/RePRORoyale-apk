package tj.repro.schetchik

/** Настройки камеры и сборка RTSP-адреса. Без Android-классов, поэтому проверяется тестами. */
data class CameraConfig(
    val host: String = "",
    val port: Int = 554,
    val user: String = "admin",
    val password: String = "",
    val channel: Int = 1,
    val lightStream: Boolean = true,
    /** Свой путь для камер других марок. Пусто: путь Hikvision. */
    val customPath: String = "",
    val name: String = "Камера 1",
    /** Запись для проверки вместо камеры. */
    val file: String = "",
    val line: GateLine = GateLine(),
    val overhead: Boolean = false,
) {
    val path: String
        get() = customPath.trim().trimStart('/').ifEmpty {
            "Streaming/Channels/${channel}0${if (lightStream) 2 else 1}"
        }

    fun rtspUrl(): String {
        val login = if (user.isBlank()) "" else "${encode(user.trim())}:${encode(password)}@"
        return "rtsp://$login${host.trim()}:$port/$path"
    }

    /** Адрес для показа на экране: пароля в нём нет. */
    fun safeUrl(): String = if (file.isNotEmpty()) "Записанное видео" else "rtsp://${host.trim()}:$port/$path"

    /** Текст ошибки или null, если всё заполнено верно. */
    fun problem(): String? = when {
        file.isNotEmpty() -> null
        host.isBlank() -> "Введите IP-адрес камеры"
        !HOST.matches(host.trim()) -> "В поле IP нужен только адрес, например 192.168.1.64"
        port !in 1..65535 -> "Порт должен быть от 1 до 65535"
        channel !in 1..64 -> "Номер канала должен быть от 1 до 64"
        else -> null
    }

    private companion object {
        val HOST = Regex("[A-Za-z0-9][A-Za-z0-9.-]*")

        fun encode(text: String): String = buildString {
            for (b in text.toByteArray(Charsets.UTF_8)) {
                val c = (b.toInt() and 0xFF).toChar()
                if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~") append(c)
                else append('%').append("%02X".format(b.toInt() and 0xFF))
            }
        }
    }
}

/** Камера отказала из-за логина или пароля. */
fun isLoginError(details: String): Boolean =
    "401" in details || "unauthorized" in details.lowercase()

/** Понятное объяснение, почему нет видео. */
fun explainError(details: String, password: String): String {
    val d = details.lowercase()
    return when {
        isLoginError(details) ->
            "Камера не приняла логин или пароль. Исправьте их на вкладке «Камера». После нескольких ошибок Hikvision временно блокирует вход."
        "404" in d || "not found" in d ->
            "Камера ответила, но такого видео нет. Проверьте номер канала или путь."
        '@' in password ->
            "Нет видео. В пароле есть знак @, он может мешать подключению. Попробуйте пароль без него."
        "refused" in d ->
            "Камера отклонила подключение. Проверьте порт и включён ли RTSP."
        "timeout" in d || "timed out" in d || "unreachable" in d || "failed to connect" in d || "no route" in d ->
            "Камера не отвечает. Проверьте IP-адрес, питание камеры и что телефон в том же Wi-Fi."
        "decod" in d || "unsupported" in d ->
            "Телефон не смог показать это видео. Включите на камере H.264 для этого потока."
        else -> "Нет видео с камеры. Проверьте IP-адрес, Wi-Fi и включён ли RTSP."
    }
}
