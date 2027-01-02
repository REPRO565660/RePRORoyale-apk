package tj.repro.schetchik

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Полная проверка: приложение подключается к тестовой камере и считает прохожих на записи. */
@RunWith(AndroidJUnit4::class)
class LiveTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(tools)
    private val core = Core.get(tools.targetContext)

    private fun shot(name: String) { device.waitForIdle(); Thread.sleep(700); device.executeShellCommand("screencap -p /sdcard/Pictures/$name.png") }
    private fun tap(text: String) {
        // Экран перерисовывается несколько раз в секунду, поэтому нажатие может попасть на старый элемент.
        for (i in 1..5) {
            val b = device.wait(Until.findObject(By.text(text)), 8000)
            if (b != null && runCatching { b.click() }.isSuccess) { Thread.sleep(800); return }
        }
        throw AssertionError("Не нажалось: $text")
    }
    private fun set(edit: (Options) -> Options) = tools.runOnMainSync { core.store.change(edit) }
    private fun people() = core.db.today(Kind.PERSON, true) + core.db.today(Kind.PERSON, false)

    /** Следит за памятью. Если она растёт, сохраняет снимок для разбора. */
    private fun watch(seconds: Int, name: String) {
        repeat(seconds / 10) {
            Thread.sleep(10_000)
            Runtime.getRuntime().gc(); Thread.sleep(300)
            val mb = Runtime.getRuntime().run { (totalMemory() - freeMemory()) shr 20 }
            android.util.Log.i("RESULT", "$name memory=$mb MB events=${people()}")
            if (mb > 90) {
                val f = java.io.File(tools.targetContext.getExternalFilesDir(null), "heap.hprof")
                if (!f.exists()) android.os.Debug.dumpHprofData(f.path)
            }
        }
        val mb = Runtime.getRuntime().run { (totalMemory() - freeMemory()) shr 20 }
        assertTrue("Память растёт: $mb МБ, $name", mb < 90)
    }

    @Test fun everything() {
        tools.uiAutomation.grantRuntimePermission(tools.targetContext.packageName, "android.permission.POST_NOTIFICATIONS")
        tools.runOnMainSync {
            core.store.saveCamera(CameraConfig("10.0.2.2", 8554, "admin", "Test#1234", customPath = "cam", name = "Дверь", line = GateLine(0.5f, 0.05f, 0.5f, 0.98f)))
            core.store.change { it.copy(theme = 1, countCargo = false, collect = true, clips = true, web = true, lastReport = LocalDate.now().minusDays(1).toString()) }
        }
        tools.targetContext.startActivity(Intent(tools.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

        var live = false
        for (i in 1..20) {
            live = device.wait(Until.hasObject(By.text("Видео идёт")), 8000) == true
            if (live) break
            device.findObject(By.text("Wait"))?.click() // Окно «Приложение не отвечает» самого эмулятора.
        }
        shot("0-start")
        assertTrue("Видео не пошло", live)
        Thread.sleep(15_000); shot("1-video-white"); repeat(3) { Thread.sleep(3000); shot("1-video-$it") }
        watch(150, "smart")
        val smart = people()
        println("RESULT smart in=${core.db.today(Kind.PERSON, false)} out=${core.db.today(Kind.PERSON, true)}")
        android.util.Log.i("RESULT", "smart in=${core.db.today(Kind.PERSON, false)} out=${core.db.today(Kind.PERSON, true)}")
        assertTrue("Люди не посчитаны", smart > 0)

        // Подсчёт должен идти и на другой вкладке, в режиме «Строго вниз».
        tools.runOnMainSync { core.store.saveCamera(core.store.camera.copy(overhead = true)) }
        set { it.copy(sensitivity = 1f) }
        tap("Груз")
        watch(150, "motion")
        android.util.Log.i("RESULT", "motion=${people() - smart} frames=${framesDir(core.context).list()?.size}")
        assertTrue("На другой вкладке счёт остановился", people() > smart)

        val id = core.db.addInvoice("Накладная 118", 1, 0)
        set { it.copy(activeInvoice = id) }
        val plus = device.wait(Until.findObjects(By.text("Вывоз +1")), 5000)
        plus[0].click(); Thread.sleep(600)
        device.findObjects(By.text("Вывоз +1"))[0].click(); Thread.sleep(1500)
        assertEquals(2, core.db.shipped(id, Kind.BOX))
        val cargo = core.db.events(LocalDate.now(), LocalDate.now(), Kind.BOX)
        assertTrue("Нет фото груза", cargo.all { it.photo != null && core.photoFile(it.photo!!).length() > 1000 })
        assertTrue("Людей фотографировать нельзя", core.db.events(LocalDate.now(), LocalDate.now(), Kind.PERSON).none { it.photo != null })
        shot("2-cargo-white")
        set { it.copy(theme = 2) }
        shot("3-cargo-black")
        tap("Отчёты"); shot("4-report-black")
        tap("Настройки"); shot("5-settings-black")
        repeat(2) { device.swipe(540, 1700, 540, 500, 20) }
        tap("Обучить на моих коробках"); tap("Снять фото с камеры"); shot("5-train-empty")
        val y = device.wait(Until.findObject(By.desc("Фото для разметки")), 8000).visibleBounds
        device.swipe(y.left + 200, y.top + 150, y.left + 500, y.top + 450, 20); shot("5-train-marked")
        tap("Видео"); shot("6-video-black")
        tap("Настроить линию"); shot("7-line-black")
        set { it.copy(theme = 1) }
        tap("Отчёты"); shot("8-report-white")

        assertTrue(Export.excel(core, LocalDate.now().minusDays(6), LocalDate.now()).length() > 1000)
        assertTrue(Export.pdf(core, LocalDate.now().minusDays(40), LocalDate.now()).length() > 1000)
        assertTrue(Export.frames(core.context).length() > 1000)
        // Снимки для инструкции в белой теме.
        tap("Видео"); shot("g-line"); tap("Отмена")
        val door = core.store.camera
        tools.runOnMainSync { core.store.addCamera(CameraConfig("192.168.1.64", user = "admin", password = "12345678", name = "Склад")) }
        tap("Настройки"); shot("g-camera")
        repeat(3) { device.swipe(540, 1700, 540, 500, 20); shot("g-settings-$it") }
        tools.runOnMainSync { core.store.removeCamera() }
        assertEquals(door, core.store.camera)
        tap("Видео"); tap("Груз"); shot("g-cargo")
        // Копия и восстановление.
        val before = people()
        val copy = Export.backup(core)
        core.db.add(Kind.PERSON, true, 50, false, null, 0)
        Export.restore(core, android.net.Uri.fromFile(copy))
        assertEquals(before.toFloat(), people().toFloat(), 3f)
        assertEquals(2, core.db.shipped(id, Kind.BOX))
        // Страница для другого телефона.
        val page = java.net.Socket("127.0.0.1", WebView.PORT).use { s -> s.getOutputStream().write("GET /?k=${core.store.options.webKey} HTTP/1.1\r\n\r\n".toByteArray()); s.getInputStream().bufferedReader().readText() }
        assertTrue(page, "Вошли" in page && "200 OK" in page)
        val denied = java.net.Socket("127.0.0.1", WebView.PORT).use { s -> s.getOutputStream().write("GET /?k=bad HTTP/1.1\r\n\r\n".toByteArray()); s.getInputStream().bufferedReader().readText() }
        assertTrue("403" in denied)
        // Файлы в общих папках: видео тревоги и отчёт за вчера.
        val files = device.executeShellCommand("ls -l /sdcard/Movies/SchetchikPro /sdcard/Download/SchetchikPro")
        android.util.Log.i("RESULT", files)
        assertTrue(files, ".mp4" in files && ".xlsx" in files)
        // Маленькое окно: счёт должен идти и поверх другого приложения.
        tap("Видео"); device.swipe(540, 1900, 540, 900, 20); tap("Видео на весь экран"); shot("10-full"); device.pressBack()
        val seen = people()
        device.pressHome(); Thread.sleep(3000); shot("11-small")
        Thread.sleep(100_000)
        android.util.Log.i("RESULT", "small window +${people() - seen}")
        assertTrue("В маленьком окне счёт остановился", people() > seen)
        device.openNotification(); Thread.sleep(1500); shot("9-alarm")
    }
}
