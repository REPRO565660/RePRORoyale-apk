package tj.repro.schetchik

import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Встроенная модель должна находить груз на проверочных фото, которых не было в обучении. */
@RunWith(AndroidJUnit4::class)
class CargoTest {
    @Test fun findsCargo() {
        val tools = InstrumentationRegistry.getInstrumentation()
        val assets = tools.context.assets
        val photos = assets.list("cargo").orEmpty().filter { it.endsWith(".jpg") }
        assertTrue("Нет проверочных фото", photos.isNotEmpty())
        var good = 0
        CargoModel(tools.targetContext).use { m ->
            for (name in photos) {
                // Имя файла: box-3-xxx.jpg или sack-2-xxx.jpg, число показывает, сколько предметов на фото.
                val (kind, count) = name.split("-")
                val picture = assets.open("cargo/$name").use { BitmapFactory.decodeStream(it) }
                val t = SystemClock.elapsedRealtime()
                val found = m.find(picture, 0.5f).count { it.first == if (kind == "box") Kind.BOX else Kind.SACK }
                Log.i("RESULT", "cargo $name found=$found ms=${SystemClock.elapsedRealtime() - t}")
                if (found > 0 && kotlin.math.abs(found - count.toInt()) <= maxOf(1, count.toInt() / 4)) good++
            }
        }
        Log.i("RESULT", "cargo good=$good of ${photos.size}")
        assertTrue("Узнано $good из ${photos.size}", good >= photos.size * 0.7)
    }
}
